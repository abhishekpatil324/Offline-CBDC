package dev.offlinecbdc;

import dev.offlinecbdc.protocol.PeerProof;
import static dev.offlinecbdc.protocol.PeerProof.*;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.net.URI;
import java.net.http.*;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessException;

@SpringBootTest(properties="relay.mode=SIMULATION",webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class PeerTransfersTest {
    @TestConfiguration static class Fixture {
        @Bean @Primary LabIssuer labRoot() throws Exception { return new LabIssuer(pair()); }
    }
    @Autowired LabIssuer issuer;
    @Autowired Accounts accounts;
    @Autowired PeerTransfers service;
    @Autowired Simulation simulation;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @org.springframework.boot.test.web.server.LocalServerPort int port;
    final Map<UUID,String> sessions=new HashMap<>();
    static KeyPair pair() throws Exception {
        var generator=KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }
    static String signed(KeyPair key,String body) throws Exception {
        Signature signer=Signature.getInstance(ALGORITHM);
        signer.initSign(key.getPrivate());
        return sign(body,signer);
    }
    static long time(){return Instant.now().getEpochSecond();}
    record Phone(UUID user,UUID device,KeyPair keys,String certificate) {}
    Phone newPhone() throws Exception {
        String alias=UUID.randomUUID().toString().replace("-","");
        var token=accounts.register(new Api.Credentials(alias,UUID.randomUUID().toString())).get("token");
        var user=db.queryForObject("select id from users where username=? and mode='SIMULATION'",UUID.class,alias);
        var device=UUID.randomUUID();
        sessions.put(user,token);
        var keys=pair();
        String proof=signed(keys,enrollment(device,alias,encode(keys.getPublic().getEncoded()),issuer.encoded()));
        String cert=service.enroll(user,proof).get("certificate");
        assertEquals(cert,service.enroll(user,proof).get("certificate"));
        return new Phone(user,device,keys,cert);
    }
    Phone payer,receiver;
    String grant;
    PeerApi.Hold hold;
    @BeforeEach void start() throws Exception {
        payer=newPhone(); receiver=newPhone();
        UUID id=UUID.randomUUID();
        hold=new PeerApi.Hold(id,payer.device,20000,signed(payer.keys,reserveBody(id,payer.device,20000)));
        grant=service.hold(payer.user,hold).get("grant");
        assertEquals(grant,service.hold(payer.user,hold).get("grant"));
    }
    PeerApi.Bundle exchange(Phone to,long amount) throws Exception {
        UUID purchase=UUID.randomUUID();
        String r=signed(to.keys,requestBody(purchase,amount,time(),to.certificate));
        String p=signed(payer.keys,paymentBody(r,time(),payer.certificate,grant));
        String a=signed(to.keys,receiptBody(p,time()));
        return new PeerApi.Bundle(purchase,r,p,a);
    }
    long balance(Phone phone,String bucket) {
        return db.queryForObject("select coalesce(sum(delta),0) from ledger_entries where owner=? and bucket=?",
            Long.class,phone.user,bucket);
    }
    @Test void receiverFirstRecoversMissingAck() throws Exception {
        var b=exchange(receiver,12345);
        assertEquals(480000,balance(payer,"AVAILABLE"));
        assertEquals(20000,balance(payer,"RESERVED"));
        assertThrows(IllegalArgumentException.class,()->service.status(payer.user,b.purchase()));
        assertThrows(IllegalArgumentException.class,()->service.settle(UUID.randomUUID(),b));
        var posting=service.settle(receiver.user,b);
        assertEquals(posting,service.status(payer.user,b.purchase()));
        assertEquals(posting,service.settle(payer.user,b));
        assertEquals(487655,balance(payer,"AVAILABLE"));
        assertEquals(0,balance(payer,"RESERVED"));
        assertEquals(512345,balance(receiver,"AVAILABLE"));
        assertTrue(simulation.state(receiver.user).get("journals").toString().contains("PEER_RECEIVE"));
        assertTrue(simulation.state(payer.user).get("journals").toString().contains("PEER_SEND"));
        assertEquals(2,db.queryForObject("select count(*) from ledger_entries where journal=?",Integer.class,posting.id()));
        assertEquals(0L,db.queryForObject("select sum(delta) from ledger_entries where journal=?",Long.class,posting.id()));
        assertThrows(DataAccessException.class,()->db.update("update peer_postings set paise=1 where id=?",posting.id()));
        assertThrows(DataAccessException.class,()->db.update("delete from peer_grants where id=?",hold.id()));
        assertThrows(IllegalArgumentException.class,()->service.settle(payer.user,
            new PeerApi.Bundle(b.purchase(),b.request(),b.payment(),b.receipt()+"A")));
    }
    @Test void rejectsTamperingWrongRootExpiredAndRevokedDevices() throws Exception {
        var b=exchange(receiver,15000);
        var tooLarge=exchange(receiver,20001);
        assertThrows(IllegalArgumentException.class,()->service.settle(receiver.user,tooLarge));
        assertThrows(IllegalArgumentException.class,()->request(b.request(),pair().getPublic(),time()));
        assertThrows(IllegalArgumentException.class,()->request(b.request().replace(".15000.",".16000."),issuer.key(),time()));
        assertThrows(IllegalArgumentException.class,()->request(b.request(),issuer.key(),time()+601));
        assertThrows(IllegalArgumentException.class,()->PeerProof.grant(grant,issuer.key(),time()+DAY));
        var second=exchange(receiver,10000);
        assertThrows(IllegalArgumentException.class,()->receipt(b.request(),b.payment(),second.receipt(),issuer.key(),time()));
        assertThrows(IllegalArgumentException.class,()->service.revoke(payer.user,receiver.device));
        service.revoke(receiver.user,receiver.device);
        assertThrows(IllegalArgumentException.class,()->service.settle(payer.user,b));
        assertEquals(20000,balance(payer,"RESERVED"));
        assertEquals(500000,balance(receiver,"AVAILABLE"));
        assertEquals(0,db.queryForObject("select count(*) from sessions where owner=?",Integer.class,receiver.user));
    }
    private HttpResponse<String> send(String route,UUID account,Object body) throws Exception {
        try (var client=HttpClient.newHttpClient()) {
            var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/peer/"+route));
            if (account!=null) builder.header("Authorization","Bearer "+sessions.get(account));
            if (body!=null) builder.header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body)));
            return client.send(builder.build(),HttpResponse.BodyHandlers.ofString());
        }
    }
    @Test void peerRoutesVerifyProofAndReturnSignedSettlement() throws Exception {
        var b=exchange(receiver,20000);
        assertEquals(401,send("sync",null,b).statusCode());
        assertEquals(413,send("sync",payer.user,"x".repeat(4200)).statusCode());
        assertEquals(409,send("sync",payer.user,new PeerApi.Bundle(b.purchase(),
            b.request(),b.payment(),b.receipt()+"a")).statusCode());
        assertEquals(20000,balance(payer,"RESERVED"));
        var response=send("sync",receiver.user,b);
        assertEquals(200,response.statusCode());
        var status=send("purchases/"+b.purchase(),payer.user,null);
        assertEquals(200,status.statusCode());
        var evidence=json.readTree(status.body());
        assertEquals(json.readTree(response.body()).get("id"),evidence.get("id"));
        UUID journal=UUID.fromString(evidence.get("id").asText());
        confirmPosted(evidence.get("proof").asText(),postedBody(journal,b.purchase(),20000,PeerProof.hash(b.payment()),b.receipt()),issuer.key());
        assertEquals(409,send("purchases/"+b.purchase(),newPhone().user,null).statusCode());
    }
    @Test void clonedGrantRaceAcrossTwoRecipients() throws Exception {
        Phone other=newPhone();
        var left=exchange(receiver,20000);
        var right=exchange(other,20000);
        assertNotEquals(left.purchase(),right.purchase());
        try (var pool=Executors.newFixedThreadPool(6)) {
            var gate=new CyclicBarrier(6);
            var jobs=new ArrayList<Future<UUID>>();
            for(int i=0;i<6;i++){
                var b=i%2==0?left:right;
                var caller=i<2?payer.user:(i%2==0?receiver.user:other.user);
                jobs.add(pool.submit(()->{
                    gate.await(10,TimeUnit.SECONDS);
                    try { return service.settle(caller,b).id(); }
                    catch (IllegalArgumentException conflict) {
                        assertEquals("GRANT_ALREADY_SPENT",conflict.getMessage());
                        return null;
                    }
                }));
            }
            Set<UUID> posted=new HashSet<>();
            int conflicts=0;
            for(var job:jobs) {
                var id=job.get(20,TimeUnit.SECONDS);
                if(id==null) conflicts++; else posted.add(id);
            }
            assertEquals(3,conflicts);
            assertEquals(1,posted.size());
        }
        assertEquals(480000,balance(payer,"AVAILABLE"));
        assertEquals(0,balance(payer,"RESERVED"));
        assertEquals(1020000,balance(receiver,"AVAILABLE")+balance(other,"AVAILABLE"));
    }
}
