package dev.offlinecbdc;

import static dev.offlinecbdc.MobileApi.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.*;

@SpringBootTest(properties="relay.mode=SIMULATION")
@AutoConfigureMockMvc
class MobileWalletTest {
    @Autowired MockMvc http;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired MobileWallet wallet;
    @Autowired Accounts accounts;
    String secret="Lab"+UUID.randomUUID();
    String phone(){return "8"+ThreadLocalRandom.current().nextInt(100000000,1000000000);}
    String a=phone(),b=phone(),token,other;
    JsonNode call(String path,String bearer,Object body,int code) throws Exception {
        var request=body==null?get("/api/"+path):post("/api/"+path).contentType("application/json")
            .content(json.writeValueAsBytes(body));
        if(bearer!=null) request.header("Authorization","Bearer "+bearer);
        var response=http.perform(request).andReturn().getResponse();
        assertEquals(code,response.getStatus());
        return json.readTree(response.getContentAsByteArray());
    }
    String register(String mobile,String name) throws Exception {
        return call("mobile/register",null,new Registration(mobile,name,secret),200).path("token").asString();
    }
    UUID owner(String mobile){
        return db.queryForObject("select owner from mobile_profiles where mobile=?",UUID.class,mobile);
    }
    long balance(String bearer,String field) throws Exception {
        return call("mobile/state",bearer,null,200).path(field).asLong();
    }
    Transfer send(long value){return new Transfer(UUID.randomUUID(),Action.SEND,Source.AVAILABLE,value,b);}
    @BeforeEach void setup() throws Exception {
        token=register("+91 "+a,"  Aarav   Shah ");
        other=register(b,"मीरा देशमुख");
    }

    @Test void validationAndAccountBoundaries() throws Exception {
        assertEquals("Aarav Shah",call("mobile/state",token,null,200).path("name").asString());
        assertEquals("MOBILE_TAKEN",call("mobile/register",null,new Registration(a,"Ana Roy",secret),409).path("error").asString());
        assertEquals("INVALID_MOBILE",call("mobile/register",null,new Registration("1234567890","Ana Roy",secret),409).path("error").asString());
        for(var bad:List.of("A","J0hn","  ","<>","Lea\nRoy","1234"))
            assertThrows(IllegalArgumentException.class,()->MobileWallet.name(bad));
        for(var bad:List.of("short1","passwordonly","Fullname"+a,"111111111111"))
            assertThrows(IllegalArgumentException.class,()->MobileWallet.password(bad,a));
        assertEquals("INVALID_PASSWORD",call("mobile/register",null,new Registration(phone(),"Ana Roy","short1"),409).path("error").asString());
        assertEquals("INVALID_NAME",call("mobile/register",null,new Registration(phone(),"3",secret),409).path("error").asString());
        call("mobile/login",null,new Login(a,secret+"!"),401);
        call("mobile/transfers",null,send(100),401);
        var legacy=accounts.register(new Api.Credentials(UUID.randomUUID().toString().replace("-",""),secret));
        call("mobile/state",legacy.get("token"),null,409);
        call("mobile/transfers",legacy.get("token"),send(100),409);
        call("mobile/transfers",token,send(-1),400);
        call("mobile/transfers",token,send(0),400);
        assertEquals(500000,balance(token,"available"));
    }

    @Test void sessionMustStillExistWhenPaymentIsMade() throws Exception {
        var t=send(15075);
        assertEquals("SELF_TRANSFER",call("mobile/recipient",token,new Recipient(a),409).path("error").asString());
        assertEquals("MOBILE_NOT_REGISTERED",call("mobile/recipient",token,new Recipient(phone()),409).path("error").asString());
        assertEquals("मीरा देशमुख",call("mobile/recipient",token,new Recipient(b),200).path("name").asString());
        call("logout",other,Map.of(),200);
        assertEquals("RECIPIENT_SIGNED_OUT",call("mobile/transfers",token,t,409).path("error").asString());
        assertEquals(500000,balance(token,"available"));
        other=call("mobile/login",null,new Login("+91"+b,secret),200).path("token").asString();
        var receipt=call("mobile/transfers",token,t,200);
        assertEquals(484925,balance(token,"available"));
        assertEquals(515075,balance(other,"available"));
        var received=call("mobile/state",other,null,200).path("entries").get(0);
        assertEquals("RECEIVED",received.path("kind").asString());
        assertEquals(receipt.path("journal"),received.path("id"));
        assertFalse(received.toString().contains(a));
        db.update("update sessions set expires=now()-interval '1 second' where owner=?",owner(b));
        assertEquals(receipt,call("mobile/transfers",token,t,200));
        assertEquals("RECIPIENT_SIGNED_OUT",call("mobile/transfers",token,send(500),409).path("error").asString());
        assertEquals(484925,balance(token,"available"));
        call("mobile/state",other,null,401);
    }

    @Test void fundingAndWithdrawalsMoveExactlyOneBalance() throws Exception {
        var t=new Transfer(UUID.randomUUID(),Action.LOAD,Source.AVAILABLE,50000,null);
        var r=call("mobile/transfers",token,t,200);
        assertEquals(r,call("mobile/transfers",token,t,200));
        assertEquals(450000,balance(token,"available"));
        assertEquals(50000,balance(token,"offline"));
        call("mobile/transfers",token,new Transfer(t.purchase(),Action.SEND,Source.AVAILABLE,50000,b),409);
        call("mobile/transfers",token,new Transfer(UUID.randomUUID(),Action.LOAD,Source.AVAILABLE,150001,null),409);
        call("mobile/transfers",token,new Transfer(UUID.randomUUID(),Action.SEND,Source.OFFLINE,50001,b),409);
        call("mobile/transfers",token,new Transfer(UUID.randomUUID(),Action.SEND,Source.OFFLINE,12000,b),200);
        call("mobile/transfers",token,new Transfer(UUID.randomUUID(),Action.RETURN,Source.OFFLINE,38000,null),200);
        assertEquals(488000,balance(token,"available"));
        assertEquals(0,balance(token,"offline"));
        assertEquals(512000,balance(other,"available"));
        assertThrows(org.springframework.dao.DataAccessException.class,()->
            db.update("delete from mobile_postings where purchase=?",t.purchase()));
    }

    @Test void concurrentRetriesAndCompetingDebits() throws Exception {
        var first=send(400000);
        var second=send(400000);
        var gate=new CyclicBarrier(6);
        UUID id=owner(a);
        try(var threads=Executors.newFixedThreadPool(6)){
            List<Future<UUID>> jobs=new ArrayList<>();
            for(int i=0;i<6;i++){
                var t=i%2==0?first:second;
                jobs.add(threads.submit(()->{
                    gate.await(10,TimeUnit.SECONDS);
                    try { return wallet.transfer(id,Security.digest(token),t).journal(); }
                    catch(IllegalArgumentException e) { assertEquals("INSUFFICIENT_FUNDS",e.getMessage());return null; }
                }));
            }
            var journals=new HashSet<UUID>();
            int refused=0;
            for(var job:jobs){
                var result=job.get(15,TimeUnit.SECONDS);
                if(result==null)refused++; else journals.add(result);
            }
            assertEquals(3,refused);
            assertEquals(1,journals.size());
        }
        assertEquals(100000,balance(token,"available"));
        assertEquals(900000,balance(other,"available"));
    }
}
