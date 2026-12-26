package dev.offlinecbdc;

import tools.jackson.databind.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.restclient.test.autoconfigure.AutoConfigureMockRestServiceServer;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.context.*;
import org.springframework.test.web.client.*;
import org.springframework.test.web.servlet.*;
import org.springframework.web.client.RestClient;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpMethod.*;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static dev.offlinecbdc.TestOrders.State.*;

@SpringBootTest(properties="relay.mode=RAZORPAY_TEST", webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@AutoConfigureMockRestServiceServer
class CheckoutTest {
    static final String secret=randomUUID().toString(), webhook=randomUUID().toString();
    static final String key="rzp_test_"+id();
    static final String url="https://api.razorpay.com/v1/";
    static String id() { return randomUUID().toString().replace("-",""); }

    @DynamicPropertySource static void config(DynamicPropertyRegistry properties) {
        properties.add("RAZORPAY_KEY_ID",()->key);
        properties.add("RAZORPAY_KEY_SECRET",()->secret);
        properties.add("RAZORPAY_WEBHOOK_SECRET",()->webhook);
    }

    @Autowired Accounts accounts;
    @Autowired Checkout checkout;
    @Autowired TestOrders orders;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc http;
    @Autowired ObjectMapper json;
    @Autowired org.springframework.boot.restclient.test.MockServerRestClientCustomizer clientMocks;
    MockRestServiceServer provider;
    @org.springframework.boot.test.web.server.LocalServerPort int port;
    UUID owner,purchase=randomUUID();
    String auth,order="order_"+id(),pay="pay_"+id(),refund="rfnd_"+id();

    @BeforeEach void setup() {
        provider=clientMocks.getServer();
        var c=new Api.Credentials(id(),id());
        auth="Bearer "+accounts.register(c).get("token");
        owner=db.queryForObject("select id from users where username=? and mode='RAZORPAY_TEST'",UUID.class,c.username());
    }

    @AfterEach void verifyMocks() { provider.verify(); }

    static String sign(String key,String body) throws Exception {
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key.getBytes(UTF_8),"HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(body.getBytes(UTF_8)));
    }

    String orderBody(String receipt) {
        return """
            {"id":"%s","receipt":"%s","amount":12550,"currency":"INR","status":"created"}
            """.formatted(order,receipt);
    }

    String payment(String state) {
        return """
            {"id":"%s","order_id":"%s","amount":12550,"currency":"INR","status":"%s","captured":%s}
            """.formatted(pay,order,state,state.equals("captured") || state.equals("refunded"));
    }

    String refundBody(String state) {
        return """
            {"id":"%s","payment_id":"%s","amount":12550,"currency":"INR","status":"%s"}
            """.formatted(refund,pay,state);
    }

    static String items(String... rows) { return "{\"items\":["+String.join(",",rows)+"]}"; }

    TestOrders.Order ready() {
        provider.expect(requestTo(url+"orders")).andExpect(method(POST))
            .andExpect(header("Authorization","Basic "+Base64.getEncoder().encodeToString((key+":"+secret).getBytes(UTF_8))))
            .andRespond(req -> {
                JsonNode data=json.readTree(((MockClientHttpRequest)req).getBodyAsBytes());
                assertEquals(12550,data.get("amount").intValue());
                assertEquals("INR",data.get("currency").asString());
                assertEquals(CREATING,orders.get(owner,purchase).state());
                return withSuccess(orderBody(data.get("receipt").asString()),APPLICATION_JSON).createResponse(req);
            });
        var o=checkout.create(owner,purchase,12550);
        assertEquals(READY,o.state());
        done();
        return o;
    }
    void done() { provider.verify(); provider.reset(); }

    void expect(String path,String data) {
        provider.expect(requestTo(url+path)).andExpect(method(GET)).andRespond(withSuccess(data,APPLICATION_JSON));
    }
    String path() { return "orders/"+order+"/payments"; }
    ResultActions send(String event,String body,String signature) throws Exception {
        return http.perform(post("/api/checkout/webhook").contentType(APPLICATION_JSON)
            .header("x-razorpay-event-id",event).header("X-Razorpay-Signature",signature).content(body));
    }

    @Test void noLiveKeysAndSeparateSecrets() {
        assertThrows(IllegalStateException.class,()->new Relay("LIVE_MERCHANT"));
        assertThrows(IllegalStateException.class,()->new Relay("SIMULATION").localOnly("0.0.0.0"));
        for (String bad:List.of("","rzp_live_"+id(),"rzp_test_"))
            assertThrows(IllegalStateException.class,()->new Razorpay(RestClient.builder(),bad,secret,webhook));
        assertThrows(IllegalStateException.class,()->new Razorpay(RestClient.builder(),key,secret,secret));
    }

    @Autowired Razorpay gateway;
    @Test void accessCheckIsReadOnlyAndOptIn() {
        gateway.checkAccess(false);
        provider.expect(request -> {
            assertEquals(GET,request.getMethod());
            assertTrue(request.getURI().toString().matches(url+"orders[?]receipt=[a-f0-9-]{36}"));
        }).andRespond(withSuccess(items(),APPLICATION_JSON));
        gateway.checkAccess(true);
    }

    @Test void failedAccessCheckHidesProviderData() {
        provider.expect(method(GET)).andRespond(withBadRequest().body(secret));
        var error=assertThrows(IllegalStateException.class,()->gateway.checkAccess(true));
        assertFalse(error.getMessage().contains(secret));
        assertNull(error.getCause());
    }

    @Test void invalidCollectionCannotConfirmAccess() {
        provider.expect(method(GET)).andRespond(withSuccess("{}",APPLICATION_JSON));
        assertThrows(IllegalStateException.class,()->gateway.checkAccess(true));
    }

    @Test void loopbackServiceStartsWithTestAccounts() throws Exception {
        String root="http://127.0.0.1:"+port+"/api/";
        try (var client=java.net.http.HttpClient.newHttpClient()) {
            var mode=java.net.http.HttpRequest.newBuilder(java.net.URI.create(root+"mode")).GET().build();
            var modeResponse=client.send(mode,java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals(200,modeResponse.statusCode());
            assertEquals("RAZORPAY_TEST",json.readTree(modeResponse.body()).get("mode").asString());
            var request=java.net.http.HttpRequest.newBuilder(java.net.URI.create(root+"checkout"))
                .header("Authorization",auth).GET().build();
            var response=client.send(request,java.net.http.HttpResponse.BodyHandlers.ofString());
            assertEquals(200,response.statusCode());
            var data=json.readTree(response.body());
            assertEquals(key,data.get("keyId").asString());
            assertTrue(data.get("orders").isEmpty());
            assertFalse(response.body().contains(secret));
            assertFalse(response.body().contains(webhook));
        }
    }

    @Test void isolatedAndAuthenticated() throws Exception {
        http.perform(get("/api/mode")).andExpect(jsonPath("$.mode").value("RAZORPAY_TEST"));
        http.perform(get("/api/checkout")).andExpect(status().isUnauthorized());
        http.perform(get("/api/state").header("Authorization",auth)).andExpect(status().isNotFound());
        http.perform(get("/api/checkout").header("Authorization",auth))
            .andExpect(jsonPath("$.keyId").value(key)).andExpect(jsonPath("$.orders").isEmpty());
        for (String value:List.of("1","1000001","111.4"))
            http.perform(post("/api/checkout").header("Authorization",auth).contentType(APPLICATION_JSON)
                .content("{\"purchase\":\""+purchase+"\",\"paise\":"+value+"}")).andExpect(status().isBadRequest());
        assertEquals(0,db.queryForObject("select count(*) from ledger_accounts where owner=?",Integer.class,owner));
        var o=ready();
        assertEquals(o,checkout.create(owner,purchase,12550));
        assertThrows(IllegalArgumentException.class,()->checkout.create(owner,purchase,12551));
        assertThrows(IllegalArgumentException.class,()->checkout.refresh(randomUUID(),purchase));
        assertThrows(IllegalArgumentException.class,()->checkout.refund(owner,purchase));
        assertThrows(IllegalArgumentException.class,()->orders.transition(
            new TestOrders.Order(o.receipt(),purchase,12550,null,null,null,CREATING,0,o.createdAt()),FAILED,order,null,null));
    }

    @Test void concurrentClaim() throws Exception {
        var gate=new CyclicBarrier(6);
        try (var pool=Executors.newFixedThreadPool(6)) {
            var jobs=new ArrayList<Future<TestOrders.Claim>>();
            for(int i=0;i<6;i++) jobs.add(pool.submit(()->{
                gate.await(10,TimeUnit.SECONDS);
                return orders.claim(owner,purchase,12550);
            }));
            var receipts=new HashSet<UUID>();
            int creators=0;
            for(var job:jobs) {
                var result=job.get(15,TimeUnit.SECONDS);
                if (result.created()) creators++;
                receipts.add(result.order().receipt());
            }
            assertEquals(1,creators);
            assertEquals(1,receipts.size());
        }
    }

    @Test void lostCreateResponse() throws Exception {
        provider.expect(requestTo(url+"orders")).andRespond(withException(new java.net.SocketTimeoutException()));
        http.perform(post("/api/checkout").header("Authorization",auth).contentType(APPLICATION_JSON)
            .content("{\"purchase\":\""+purchase+"\",\"paise\":12550}")).andExpect(status().isServiceUnavailable());
        done();
        var o=checkout.create(owner,purchase,12550);
        assertEquals(CREATING,o.state());
        String lookup="orders?receipt="+o.receipt();
        expect(lookup,items(orderBody(id())));
        assertThrows(IllegalArgumentException.class,()->checkout.refresh(owner,purchase));
        done();
        expect(lookup,items(orderBody(o.receipt().toString())));
        expect(path(),items());
        assertEquals(order,checkout.refresh(owner,purchase).orderId());
        assertEquals(1,orders.list(owner).size());
    }

    @Test void callbackIsBoundToOriginalOrderAndAmount() throws Exception {
        ready();
        String proof=sign(secret,order+"|"+pay);
        assertThrows(IllegalArgumentException.class,()->checkout.verify(owner,purchase,pay,sign(secret,id()+"|"+pay)));
        expect("payments/"+pay,payment("captured").replace("12550","12200"));
        assertThrows(IllegalArgumentException.class,()->checkout.verify(owner,purchase,pay,proof));
        done();
        expect("payments/"+pay,payment("captured"));
        expect(path(),items());
        http.perform(post("/api/checkout/"+purchase+"/verify").header("Authorization",auth).contentType(APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("paymentId",pay,"signature",proof))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("CAPTURED"));
    }

    @Test void signedWebhookRetriesAndLateAuthorization() throws Exception {
        ready();
        String failed="""
            { "event": "payment.failed", "payload": {"payment":{"entity":{"order_id":"%s"}}} }
            """.formatted(order);
        String event=id(), signature=sign(webhook,failed);
        send(event,failed.trim(),signature).andExpect(status().isUnauthorized());
        send(event,failed,sign(secret,failed)).andExpect(status().isUnauthorized());
        provider.expect(requestTo(url+path())).andRespond(withServerError());
        send(event,failed,signature).andExpect(status().isServiceUnavailable());
        done();
        expect(path(),items(payment("failed")));
        send(event,failed,signature).andExpect(status().isNoContent());
        done();
        send(event,failed,signature).andExpect(status().isNoContent());
        send(event,failed.trim(),sign(webhook,failed.trim())).andExpect(status().isConflict());
        assertEquals(FAILED,orders.get(owner,purchase).state());
        expect(path(),items(payment("authorized")));
        assertEquals(AUTHORIZED,checkout.refresh(owner,purchase).state());
        done();
        expect(path(),items(payment("captured"),payment("failed").replace(pay,"pay_"+id())));
        send(id(),failed,signature).andExpect(status().isNoContent());
        done();
        expect(path(),items(payment("failed")));
        send(id(),failed,signature).andExpect(status().isNoContent());
        assertEquals(CAPTURED,orders.get(owner,purchase).state());
        assertEquals(5,orders.history(owner,purchase).size());
    }

    @Test void duplicateCaptureGoesToReview() {
        ready();
        expect(path(),items(payment("captured"),payment("captured").replace(pay,"pay_"+id())));
        assertEquals(REVIEW,checkout.refresh(owner,purchase).state());
        assertThrows(IllegalArgumentException.class,()->checkout.refund(owner,purchase));
    }

    @Test void failedRefundCannotCreateANewRefund() {
        ready();
        expect(path(),items(payment("captured")));
        assertEquals(CAPTURED,checkout.refresh(owner,purchase).state());
        done();
        provider.expect(requestTo(url+"payments/"+pay+"/refund")).andExpect(method(POST))
            .andRespond(withSuccess(refundBody("failed"),APPLICATION_JSON));
        assertEquals(REFUND_FAILED,checkout.refund(owner,purchase).state());
        assertEquals(REFUND_FAILED,checkout.refund(owner,purchase).state());
    }

    @Test void ambiguousRefundAndReport() throws Exception {
        var o=ready();
        expect(path(),items(payment("captured")));
        assertEquals(CAPTURED,checkout.refresh(owner,purchase).state());
        done();
        String refunds="payments/"+pay+"/refund";
        provider.expect(requestTo(url+refunds)).andExpect(method(POST))
            .andExpect(header("X-Refund-Idempotency",o.receipt().toString()))
            .andRespond(withException(new java.net.SocketTimeoutException()));
        assertThrows(Razorpay.Unavailable.class,()->checkout.refund(owner,purchase));
        done();
        expect(refunds+"s",items(refundBody("pending")));
        assertEquals(REFUND_PENDING,checkout.refund(owner,purchase).state());
        done();
        expect(refunds+"s",items(refundBody("processed")));
        String body="{\"payload\":{\"refund\":{\"entity\":{\"payment_id\":\""+pay+"\"}}}}";
        send(id(),body,sign(webhook,body)).andExpect(status().isNoContent());
        assertEquals(REFUNDED,checkout.refund(owner,purchase).state());
        done();
        String path="settlements/recon/combined?year=2026&month=2&day=4&count=100&skip=0";
        var day=LocalDate.of(2026,2,4);
        String row="""
            {"type":"payment","entity_id":"%s","amount":12550,"credit":12300,
             "currency":"INR","settled":true,"on_hold":false,"settlement_id":"setl_123"}
            """.formatted(pay);
        expect(path,items(row.replace(pay,id())));
        expect(path,items(row.replace("12550","12551")));
        expect(path,items(row));
        assertEquals("NO_MATCH",checkout.reconcile(owner,purchase,day).status());
        assertEquals("MISMATCH",checkout.reconcile(owner,purchase,day).status());
        assertEquals(12300L,checkout.reconcile(owner,purchase,day).netPaise());
        assertEquals(0,db.queryForObject("select count(*) from ledger_journals where owner=?",Integer.class,owner));
    }
}
