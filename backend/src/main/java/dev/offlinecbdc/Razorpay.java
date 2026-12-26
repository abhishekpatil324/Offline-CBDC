package dev.offlinecbdc;

import tools.jackson.databind.JsonNode;
import java.security.*;
import java.time.LocalDate;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import static java.nio.charset.StandardCharsets.UTF_8;

@Component
@ConditionalOnProperty(name="relay.mode",havingValue="RAZORPAY_TEST")
class Razorpay {
    private final String keyId, secret, webhook;
    private final RestClient api;

    Razorpay(RestClient.Builder builder, @Value("${RAZORPAY_KEY_ID:}") String keyId,
            @Value("${RAZORPAY_KEY_SECRET:}") String secret, @Value("${RAZORPAY_WEBHOOK_SECRET:}") String webhook) {
        if (!keyId.matches("rzp_test_[a-zA-Z0-9]+") || secret.isBlank() || webhook.isBlank() || webhook.equals(secret))
            throw new IllegalStateException("Require a Razorpay test key and separate API and webhook secrets");
        this.keyId=keyId;
        this.secret=secret;
        this.webhook=webhook;
        api=builder.baseUrl("https://api.razorpay.com/v1")
            .defaultHeaders(headers -> headers.setBasicAuth(keyId,secret,UTF_8)).build();
    }

    String publicKey() { return keyId; }

    // Runs only on explicit opt-in in the test merchant mode. No order is created.
    @org.springframework.beans.factory.annotation.Autowired
    void checkAccess(@Value("${relay.checkout.verify-access:false}") boolean enabled) {
        if (!enabled) return;
        try {
            // Exercise the exact receipt lookup used for recovery, without fetching order history.
            if (!byReceipt(UUID.randomUUID()).isEmpty())
                throw new IllegalStateException("Unexpected Razorpay test receipt response. Check merchant settings.");
        } catch (Unavailable failure) {
            throw new IllegalStateException("Razorpay test lookup could not be verified. Check the test key pair, Orders access and connectivity.");
        }
        org.slf4j.LoggerFactory.getLogger(Razorpay.class).info("Razorpay Test Mode receipt lookup verified. No order created.");
    }

    void verifyCallback(String order,String payment,String signature) {
        verify(secret,(order+"|"+payment).getBytes(UTF_8),signature);
    }

    void verifyWebhook(byte[] payload,String signature) { verify(webhook,payload,signature); }

    private static void verify(String secret,byte[] payload,String signature) {
        try {
            Mac mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(UTF_8),"HmacSHA256"));
            if (signature==null || !signature.matches("[a-fA-F0-9]{64}") ||
                    !MessageDigest.isEqual(mac.doFinal(payload),HexFormat.of().parseHex(signature)))
                throw new IllegalArgumentException("INVALID_SIGNATURE");
        } catch (GeneralSecurityException e) { throw new IllegalStateException("HMAC unavailable"); }
    }

    JsonNode create(UUID receipt,long paise) {
        return call(api.post().uri("/orders").contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("amount",paise,"currency","INR","receipt",receipt.toString(),"partial_payment",false)));
    }
    JsonNode byReceipt(UUID receipt) {
        return items(call(api.get().uri("/orders?receipt={receipt}",receipt)));
    }
    JsonNode payments(String order) {
        return items(call(api.get().uri("/orders/{id}/payments",order)));
    }
    JsonNode payment(String payment) {
        return call(api.get().uri("/payments/{id}",payment));
    }
    JsonNode refund(String payment,UUID receipt,long paise) {
        return call(api.post().uri("/payments/{id}/refund",payment)
            .header("X-Refund-Idempotency",receipt.toString()).contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("amount",paise,"speed","normal","receipt",receipt.toString())));
    }
    JsonNode refunds(String payment) {
        return items(call(api.get().uri("/payments/{id}/refunds",payment)));
    }
    JsonNode report(LocalDate date,int skip) {
        return items(call(api.get().uri("/settlements/recon/combined?year={y}&month={m}&day={d}&count=100&skip={s}",
            date.getYear(),date.getMonthValue(),date.getDayOfMonth(),skip)));
    }

    private static JsonNode items(JsonNode result) {
        if (!result.path("items").isArray()) throw new Unavailable();
        return result.get("items");
    }

    // Never pass provider exceptions, response bodies or credentials to clients or logs.
    private static JsonNode call(RestClient.RequestHeadersSpec<?> request) {
        try {
            var result=request.retrieve().toEntity(JsonNode.class);
            if (!result.getStatusCode().is2xxSuccessful() || result.getBody()==null) throw new Unavailable();
            return result.getBody();
        } catch (RestClientException e) { throw new Unavailable(); }
    }

    static class Unavailable extends RuntimeException {}
}
