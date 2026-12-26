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
import tools.jackson.databind.*;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessException;

@SpringBootTest(properties={"relay.mode=SIMULATION","relay.metrics=true","relay.outbox.delay=3600000"},
    webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class PeerTransfersTest {
    @TestConfiguration static class Fixture {
        @Bean @Primary LabIssuer labRoot() throws Exception { return new LabIssuer(pair()); }
    }
    @Autowired PeerControl control;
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
        return exchange(to,amount,UUID.randomUUID());
    }
    PeerApi.Bundle exchange(Phone to,long amount,UUID purchase) throws Exception {
        String r=signed(to.keys,requestBody(purchase,amount,time(),to.certificate));
        String p=signed(payer.keys,paymentBody(r,time(),payer.certificate,grant));
        String a=signed(to.keys,receiptBody(p,time()));
        return new PeerApi.Bundle(purchase,r,p,a);
    }
    long balance(Phone phone,String bucket) {
        return db.queryForObject("select coalesce(sum(delta),0) from ledger_entries where owner=? and bucket=?",
            Long.class,phone.user,bucket);
    }
    @Autowired MobileWallet mobileWallet;
    @Test void mobileFundsBecomeASingleSignedOfflineAllowance() throws Exception {
        String mobile="7"+ThreadLocalRandom.current().nextInt(100000000,1000000000);
        var login=mobileWallet.register(new MobileApi.Registration(mobile,"Maya Das","Lab"+UUID.randomUUID()));
        String alias=login.get("alias");
        UUID user=db.queryForObject("select owner from mobile_profiles where mobile=?",UUID.class,mobile);
        var keys=pair();
        var device=UUID.randomUUID();
        var cert=service.enroll(user,signed(keys,enrollment(device,alias,encode(keys.getPublic().getEncoded()),issuer.encoded())));
        assertFalse(cert.get("certificate").contains(mobile));
        payer=new Phone(user,device,keys,cert.get("certificate"));
        var ref=UUID.randomUUID();
        var requested=new PeerApi.Hold(ref,device,25000,signed(keys,reserveBody(ref,device,25000)));
        assertEquals(0,control.policy(user).limit());
        assertThrows(IllegalArgumentException.class,()->service.hold(user,requested));
        mobileWallet.transfer(user,Security.digest(login.get("token")),new MobileApi.Transfer(UUID.randomUUID(),
            MobileApi.Action.LOAD,MobileApi.Source.AVAILABLE,25000,null));
        assertEquals(25000,control.policy(user).limit());
        grant=service.hold(user,requested).get("grant");
        assertEquals(grant,service.hold(user,requested).get("grant"));
        assertEquals(0,balance(payer,"OFFLINE"));
        assertEquals(25000,balance(payer,"RESERVED"));
        assertEquals(475000,balance(payer,"AVAILABLE"));
        service.settle(receiver.user,exchange(receiver,15000));
        assertEquals(485000,balance(payer,"AVAILABLE"));
        assertEquals(0,balance(payer,"RESERVED"));
        assertEquals(515000,balance(receiver,"AVAILABLE"));
    }

    @Test void onlyOwnedActivePhoneGetsMobileProofAndOnePaymentCanWin() throws Exception {
        String mobile="9"+ThreadLocalRandom.current().nextInt(100000000,1000000000);
        var login=mobileWallet.register(new MobileApi.Registration(mobile,"Test Recipient","Lab"+UUID.randomUUID()));
        String alias=login.get("alias");
        UUID user=db.queryForObject("select owner from mobile_profiles where mobile=?",UUID.class,mobile);
        var keys=pair();
        var id=UUID.randomUUID();
        var cert=service.enroll(user,signed(keys,enrollment(id,alias,encode(keys.getPublic().getEncoded()),issuer.encoded())))
            .get("certificate");
        assertFalse(control.checkpoint(payer.user,id,UUID.randomUUID(),null).containsKey("mobileProof"));
        assertFalse(control.checkpoint(user,id,UUID.randomUUID(),UUID.randomUUID()).containsKey("mobileProof"));
        var stamp=control.checkpoint(user,id,UUID.randomUUID(),null);
        String proof=(String)stamp.get("mobileProof");
        var purchase=UUID.randomUUID();
        String r=signed(keys,mobileRequestBody(purchase,15075,time(),cert,proof));
        assertFalse(r.contains(mobile));
        assertTrue(request(r,issuer.key(),time()).matchesMobile(mobile));
        assertFalse(request(r,issuer.key(),time()).matchesMobile("6"+mobile.substring(1)));
        String swapped=signed(receiver.keys,mobileRequestBody(purchase,15075,time(),receiver.certificate,proof));
        assertThrows(IllegalArgumentException.class,()->request(swapped,issuer.key(),time()));
        String p=signed(payer.keys,paymentBody(r,time(),payer.certificate,grant));
        var bundle=new PeerApi.Bundle(purchase,r,p,signed(keys,receiptBody(p,time())));
        var posted=service.settle(user,bundle);
        assertEquals(posted,service.settle(payer.user,bundle));
        var competing=exchange(receiver,15075);
        assertThrows(IllegalArgumentException.class,()->service.settle(receiver.user,competing));
        assertEquals(1,db.queryForObject("select count(*) from peer_postings where grant_id=?",Integer.class,hold.id()));
        assertEquals(484925,balance(payer,"AVAILABLE"));
        assertEquals(500000,balance(receiver,"AVAILABLE"));
        service.revoke(user,id);
        assertFalse(control.checkpoint(user,id,UUID.randomUUID(),null).containsKey("mobileProof"));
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
    @Test void reservationRejectsAmbiguousAmountsBeforePosting() throws Exception {
        UUID id=UUID.randomUUID();
        var reservation=new PeerApi.Hold(id,payer.device,1000,signed(payer.keys,reserveBody(id,payer.device,1000)));
        String clean=json.writeValueAsString(reservation);
        String amount="\"paise\":1000";
        assertTrue(clean.contains(amount));
        try(var http=HttpClient.newHttpClient()){
            for(String wire:List.of(clean.replace(amount,amount+".5"),
                    clean.replace(amount,"\"paise\":2500,"+amount),clean+" {}")){
                var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/peer/holds"))
                    .header("Authorization","Bearer "+sessions.get(payer.user))
                    .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(wire)).build();
                assertEquals(400,http.send(request,HttpResponse.BodyHandlers.discarding()).statusCode());
            }
        }
        assertEquals(20000,balance(payer,"RESERVED"));
        assertEquals(0,db.queryForObject("select count(*) from peer_grants where id=?",Integer.class,id));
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
        UUID journal=UUID.fromString(evidence.get("id").asString());
        confirmPosted(evidence.get("proof").asString(),postedBody(journal,b.purchase(),20000,PeerProof.hash(b.payment()),b.receipt()),issuer.key());
        assertEquals(409,send("purchases/"+b.purchase(),newPhone().user,null).statusCode());
    }
    @Test void policyLimitsMultipleGrantsAndRejectsWrongClock() throws Exception {
        assertEquals(25000,control.policy(payer.user).limit());
        for(long size:new long[]{25000,10000}) {
            var ref=UUID.randomUUID();
            var h=new PeerApi.Hold(ref,payer.device,size,signed(payer.keys,reserveBody(ref,payer.device,size)));
            assertEquals(service.hold(payer.user,h),service.hold(payer.user,h));
        }
        assertEquals(0,control.policy(payer.user).limit());
        UUID extra=UUID.randomUUID();
        var fourth=new PeerApi.Hold(extra,payer.device,1,signed(payer.keys,reserveBody(extra,payer.device,1)));
        assertThrows(IllegalArgumentException.class,()->service.hold(payer.user,fourth));
        assertEquals(55000,balance(payer,"RESERVED"));
        var nonce=UUID.randomUUID();
        var reply=control.checkpoint(payer.user,payer.device,nonce,hold.id());
        long t=(long)reply.get("time");
        verifyCheckpoint((String)reply.get("proof"),checkpoint(payer.device,nonce,t,hold.id(),"OPEN"),issuer.key());
        assertThrows(IllegalArgumentException.class,()->verifyCheckpoint((String)reply.get("proof"),
            checkpoint(payer.device,UUID.randomUUID(),t,hold.id(),"OPEN"),issuer.key()));
        assertEquals("UNKNOWN",control.checkpoint(receiver.user,payer.device,nonce,hold.id()).get("status"));
        assertThrows(IllegalArgumentException.class,()->control.close(payer.user,hold.id()));
    }

    @Test void historicalExpiredHoldClosesExactlyOnceAfterReviewWindow() throws Exception {
        // Seed a historical reservation with an authentic expired grant. Never edit posted rows.
        UUID ref=UUID.randomUUID();
        long exp=time()-3700;
        new org.springframework.transaction.support.TransactionTemplate(manager).executeWithoutResult(tx->{
            var journal=simulation.post(payer.user,"PEER_HOLD",ref,"AVAILABLE","RESERVED",1000);
            var token=issuer.sign(grantBody(ref,payer.device,1000,exp-DAY,exp));
            db.update("insert into peer_grants(id,owner,device,paise,expires,token,journal) values(?,?,?,?,?,?,?)",
                ref,payer.user,payer.device,1000,exp,token,journal);
        });
        assertEquals("RISK_HOLD",control.policy(payer.user).reason());
        assertThrows(IllegalArgumentException.class,()->control.close(receiver.user,ref));
        control.dispute(payer.user,ref);
        assertEquals("OPEN_DISPUTE",assertThrows(IllegalArgumentException.class,()->control.close(payer.user,ref)).getMessage());
        control.acknowledge(payer.user,db.queryForObject("select id from peer_events where owner=? and reference=? and kind='DISPUTE'",
            Long.class,payer.user,ref));
        var released=control.close(payer.user,ref);
        assertEquals(released,control.close(payer.user,ref));
        assertEquals(20000,balance(payer,"RESERVED"));
        assertEquals(480000,balance(payer,"AVAILABLE"));
        assertEquals("CLOSED",control.checkpoint(payer.user,payer.device,UUID.randomUUID(),ref).get("status"));
        assertThrows(DataAccessException.class,()->db.update("delete from peer_final where grant_id=?",ref));
        var b=exchange(receiver,15000);
        service.settle(receiver.user,b);
        assertThrows(IllegalArgumentException.class,()->control.close(payer.user,hold.id()));
    }

    @Test void reviewsAndAlertsAreScopedAndDoNotMoveFunds() throws Exception {
        assertEquals(409,send("disputes/"+hold.id(),receiver.user,Map.of()).statusCode());
        assertEquals(200,send("disputes/"+hold.id(),payer.user,Map.of()).statusCode());
        var view=json.readTree(send("operations",payer.user,null).body());
        var item=view.path("timeline").get(0);
        assertTrue(item.path("pending").asBoolean());
        assertEquals(0,view.path("integrity").path("invalid").asInt(-1));
        var path="reviews/"+item.path("id").asLong()+"/ack";
        assertEquals(409,send(path,receiver.user,Map.of()).statusCode());
        assertEquals(200,send(path,payer.user,Map.of()).statusCode());
        assertEquals(20000,balance(payer,"RESERVED"));
        var other=newPhone();
        var first=exchange(receiver,10000);
        var second=exchange(other,10000);
        service.settle(payer.user,first);
        assertEquals(409,send("sync",other.user,second).statusCode());
        assertEquals(409,send("sync",payer.user,second).statusCode());
        assertEquals("RISK_HOLD",control.policy(payer.user).reason());
        assertEquals("STANDARD",control.policy(other.user).reason());
        assertEquals(1,db.queryForObject("select count(*) from peer_events where owner=? and kind='GRANT_ALREADY_SPENT'",Integer.class,payer.user));
    }

    @Test void renewalNeedsCurrentKeyFreshNonceAndActiveDevice() throws Exception {
        UUID n=(UUID)control.challenge(payer.user,payer.device).get("nonce");
        String body=renewal(payer.device,n,payer.certificate);
        var wrong=new PeerApi.Renew(n,signed(receiver.keys,body));
        assertThrows(IllegalArgumentException.class,()->control.renew(payer.user,payer.device,wrong));
        var valid=new PeerApi.Renew(n,signed(payer.keys,body));
        var renewal=control.renew(payer.user,payer.device,valid).get("certificate");
        assertEquals(payer.device,certificate(renewal,issuer.key(),time()).id());
        assertThrows(IllegalArgumentException.class,()->control.renew(payer.user,payer.device,valid));
        service.revoke(payer.user,payer.device);
        assertThrows(IllegalArgumentException.class,()->control.renew(payer.user,payer.device,valid));
    }

    @Autowired DecisionOutbox outbox;
    @Autowired org.springframework.transaction.PlatformTransactionManager manager;

    @Test void rotationRequiresBothSignersAndNoOpenGrant() throws Exception {
        var next=pair();
        var device=UUID.randomUUID();
        String alias=db.queryForObject("select username from users where id=?",String.class,payer.user);
        service.enroll(payer.user,signed(next,enrollment(device,alias,encode(next.getPublic().getEncoded()),issuer.encoded())));
        UUID nonce=(UUID)control.challenge(payer.user,payer.device).get("nonce");
        String body=rotation(payer.device,device,nonce,issuer.encoded());
        var change=new PeerApi.Rotation(device,nonce,signed(payer.keys,body),signed(next,body));
        assertThrows(IllegalArgumentException.class,()->control.rotate(payer.user,payer.device,
            new PeerApi.Rotation(device,nonce,change.retire(),change.retire())));
        assertEquals("OUTSTANDING_GRANT",assertThrows(IllegalArgumentException.class,
            ()->control.rotate(payer.user,payer.device,change)).getMessage());
        service.settle(receiver.user,exchange(receiver,1000));
        assertEquals(200,send("devices/"+payer.device+"/rotate",payer.user,change).statusCode());
        assertEquals(401,send("state",payer.user,null).statusCode());
        control.rotate(payer.user,payer.device,change);
        assertThrows(IllegalArgumentException.class,()->service.hold(payer.user,hold));
        assertEquals(1,db.queryForObject("select count(*) from peer_rotations where previous=?",Integer.class,payer.device));
        assertFalse(db.queryForObject("select revoked from peer_devices where id=?",Boolean.class,device));
    }

    @Test void committedDecisionDrainsOnceAndRollbackProducesNoMessage() throws Exception {
        var bundle=exchange(receiver,11000);
        var tx=new org.springframework.transaction.support.TransactionTemplate(manager);
        UUID aborted=tx.execute(status->{
            var transfer=service.settle(receiver.user,bundle);
            status.setRollbackOnly();
            return transfer.id();
        });
        assertEquals(0,db.queryForObject("select count(*) from peer_outbox where journal=?",Integer.class,aborted));
        assertEquals(20000,balance(payer,"RESERVED"));
        var answer=send("sync",receiver.user,bundle);
        assertEquals(200,answer.statusCode());
        UUID id=UUID.fromString(json.readTree(answer.body()).path("id").asString());
        String trace=answer.headers().firstValue("traceparent").orElseThrow().split("-")[1];
        assertEquals(trace,db.queryForObject("select trace_id from peer_outbox where journal=?",String.class,id));
        int batches=db.queryForObject("select count(*)/100+1 from peer_outbox where delivered is null",Integer.class);
        tx.executeWithoutResult(status->{
            for(int i=0;i<batches;i++)outbox.deliver();
            assertEquals(1,db.queryForObject("select count(*) from peer_delivery where journal=?",Integer.class,id));
            status.setRollbackOnly();
        });
        assertEquals(0,db.queryForObject("select count(*) from peer_delivery where journal=?",Integer.class,id));
        try(var pool=Executors.newFixedThreadPool(2)) {
            var tasks=List.of(pool.submit(()->{for(int i=0;i<batches;i++)outbox.deliver();}),
                              pool.submit(()->{for(int i=0;i<batches;i++)outbox.deliver();}));
            for(var result:tasks)result.get(20,TimeUnit.SECONDS);
        }
        assertEquals(1,db.queryForObject("select count(*) from peer_delivery where journal=?",Integer.class,id));
        assertEquals(0,db.queryForObject("select count(*) from peer_broken_seals",Integer.class));
        assertThrows(DataAccessException.class,()->db.update("delete from peer_seals where owner=?",payer.user));
        try(var client=HttpClient.newHttpClient()) {
            var response=client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/internal/metrics")).build(),
                HttpResponse.BodyHandlers.ofString());
            assertEquals(200,response.statusCode());
            assertTrue(response.body().contains("relay_outbox_pending 0"));
            assertFalse(response.body().contains(payer.user.toString()));
        }
    }

    @Test void quarantinedKeyCannotObtainNewAllowanceAfterAcknowledgement() throws Exception {
        var first=exchange(receiver,500);
        var other=exchange(newPhone(),600);
        service.settle(payer.user,first);
        assertThrows(IllegalArgumentException.class,()->service.settle(payer.user,other));
        long warning=db.queryForObject("select id from peer_events where owner=? and kind='GRANT_ALREADY_SPENT'",Long.class,payer.user);
        control.acknowledge(payer.user,warning);
        var id=UUID.randomUUID();
        var next=new PeerApi.Hold(id,payer.device,500,signed(payer.keys,reserveBody(id,payer.device,500)));
        assertEquals("KEY_QUARANTINED",assertThrows(IllegalArgumentException.class,()->service.hold(payer.user,next)).getMessage());
        assertEquals(0,balance(payer,"RESERVED"));
        assertEquals(service.status(payer.user,first.purchase()),service.settle(receiver.user,first));
    }

    @Test void changedAmountForSamePurchaseQuarantinesOnlyAfterVerifiedConflict() throws Exception {
        var first=exchange(receiver,7000);
        var posted=service.settle(payer.user,first);
        var other=exchange(receiver,8000,first.purchase());
        var invalid=new PeerApi.Bundle(other.purchase(),other.request(),other.payment(),first.receipt());
        assertEquals(409,send("sync",receiver.user,invalid).statusCode());
        assertEquals("NOT_PARTICIPANT",assertThrows(IllegalArgumentException.class,
            ()->service.settle(UUID.randomUUID(),other)).getMessage());
        var resigned=new PeerApi.Bundle(first.purchase(),first.request(),first.payment(),
            signed(receiver.keys,receiptBody(first.payment(),time())));
        var mismatch=send("sync",payer.user,resigned);
        assertEquals(409,mismatch.statusCode());
        assertEquals("CONFLICTING_EVIDENCE",json.readTree(mismatch.body()).path("error").asString());
        assertEquals("STANDARD",control.policy(payer.user).reason());
        assertEquals("CLOCK",control.checkpoint(payer.user,payer.device,UUID.randomUUID(),null).get("status"));
        var conflict=send("sync",receiver.user,other);
        assertEquals(409,conflict.statusCode());
        assertEquals("GRANT_ALREADY_SPENT",json.readTree(conflict.body()).path("error").asString());
        assertEquals("REVOKED",control.checkpoint(payer.user,payer.device,UUID.randomUUID(),null).get("status"));
        assertEquals("SETTLED",control.checkpoint(payer.user,payer.device,UUID.randomUUID(),hold.id()).get("status"));
        assertEquals("STANDARD",control.policy(receiver.user).reason());
        assertEquals("RISK_HOLD",control.policy(payer.user).reason());
        assertEquals(posted,service.settle(receiver.user,first));
        assertEquals(493000,balance(payer,"AVAILABLE"));
        assertEquals(507000,balance(receiver,"AVAILABLE"));
    }

    @Test void staleHoldCannotBeReissuedAndClockRequiresAnActiveOwnedDevice() throws Exception {
        var nonce=UUID.randomUUID();
        assertEquals("UNKNOWN",control.checkpoint(receiver.user,payer.device,nonce,null).get("status"));
        assertEquals("UNKNOWN",control.checkpoint(payer.user,UUID.randomUUID(),nonce,null).get("status"));
        var bundle=exchange(receiver,1000);
        var posted=service.settle(payer.user,bundle);
        assertEquals("GRANT_INACTIVE",assertThrows(IllegalArgumentException.class,
            ()->service.hold(payer.user,hold)).getMessage());
        db.update("update peer_devices set expires=? where id=?",time()-1,payer.device);
        assertEquals("REVOKED",control.checkpoint(payer.user,payer.device,nonce,null).get("status"));
        assertEquals("SETTLED",control.checkpoint(payer.user,payer.device,nonce,hold.id()).get("status"));
        var challenge=(UUID)control.challenge(payer.user,payer.device).get("nonce");
        var proof=new PeerApi.Renew(challenge,signed(payer.keys,renewal(payer.device,challenge,payer.certificate)));
        assertEquals("DEVICE_DENIED",assertThrows(IllegalArgumentException.class,
            ()->control.renew(payer.user,payer.device,proof)).getMessage());
        assertEquals(posted,service.settle(payer.user,bundle));
    }

    private void reserveMismatch(Runnable write) {
        var tx=new org.springframework.transaction.support.TransactionTemplate(manager);
        var error=assertThrows(DataAccessException.class,()->tx.executeWithoutResult(status->{
            status.setRollbackOnly();
            write.run();
            db.execute("set constraints all immediate");
        }));
        assertEquals("23514",((java.sql.SQLException)error.getMostSpecificCause()).getSQLState());
    }
    @Test void incompleteJournalsAbortIncludingTheirDeliveryObligations() throws Exception {
        reserveMismatch(()->simulation.post(payer.user,"PEER_HOLD",UUID.randomUUID(),"AVAILABLE","RESERVED",500));
        reserveMismatch(()->simulation.post(payer.user,"PEER_CHANGE",hold.id(),"RESERVED","AVAILABLE",500));
        reserveMismatch(()->simulation.post(payer.user,"SETTLE",UUID.randomUUID(),"RESERVED","MERCHANT",100));
        reserveMismatch(()->db.update("insert into peer_final(grant_id,outcome,journal) values(?,'SETTLED',?)",
            hold.id(),UUID.randomUUID()));
        var b=exchange(receiver,13000);
        for(long change:new long[]{0,6999,7001}){
            var journal=UUID.randomUUID();
            reserveMismatch(()->{
                db.update("""
                    insert into peer_postings(id,purchase,grant_id,payer,receiver,receiving_device,held,paise,request,payment,receipt)
                    values(?,?,?,?,?,?,20000,13000,?,?,?)
                    """,journal,b.purchase(),hold.id(),payer.user,receiver.user,receiver.device,b.request(),b.payment(),b.receipt());
                if(change>0)db.update("""
                    insert into ledger_journals values(?,?,'PEER_CHANGE',?,'RESERVED','AVAILABLE',?)
                    """,UUID.randomUUID(),payer.user,hold.id(),change);
            });
            assertEquals(0,db.queryForObject("select count(*) from peer_outbox where journal=?",Integer.class,journal));
        }
        assertEquals(20000,balance(payer,"RESERVED"));
        assertEquals(500000,balance(receiver,"AVAILABLE"));
        assertEquals(13000,service.settle(receiver.user,b).paise());
        assertEquals(487000,balance(payer,"AVAILABLE"));
        assertEquals(0,balance(payer,"RESERVED"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={true,false})
    void clonedGrantRaceAcrossTwoRecipients(boolean samePurchase) throws Exception {
        Phone other=newPhone();
        var left=exchange(receiver,20000);
        var right=exchange(other,20000,samePurchase?left.purchase():UUID.randomUUID());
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
        assertEquals(1,db.queryForObject("select count(*) from peer_quarantine where device=? and grant_id=?",
            Integer.class,payer.device,hold.id()));
        assertEquals(1,db.queryForObject("select count(*) from peer_outbox o join peer_final f using(journal) where grant_id=?",
            Integer.class,hold.id()));
    }
}
