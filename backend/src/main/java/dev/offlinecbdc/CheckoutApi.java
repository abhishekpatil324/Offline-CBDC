package dev.offlinecbdc;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import dev.offlinecbdc.TestOrders.Order;

@RestController
@RequestMapping("/api/checkout")
@ConditionalOnProperty(name="relay.mode",havingValue="RAZORPAY_TEST")
class CheckoutApi {
    private final Checkout checkout;
    private final TestOrders orders;
    private final Razorpay provider;

    CheckoutApi(Checkout checkout,TestOrders orders,Razorpay provider) {
        this.checkout=checkout;
        this.orders=orders;
        this.provider=provider;
    }

    record Request(@NotNull UUID purchase,@Min(100) @Max(1000000) long paise) {}
    record Proof(@NotNull @Pattern(regexp="pay_[a-zA-Z0-9]{1,64}") String paymentId,
                 @NotNull @Pattern(regexp="[a-fA-F0-9]{64}") String signature) {}
    record View(String keyId,List<Order> orders) {}

    @GetMapping View list(@AuthenticationPrincipal UUID owner) {
        return new View(provider.publicKey(),orders.list(owner));
    }

    @PostMapping Order create(@AuthenticationPrincipal UUID owner,@Valid @RequestBody Request request) {
        return checkout.create(owner,request.purchase(),request.paise());
    }

    @GetMapping("/{purchase}/events")
    List<Map<String,Object>> events(@AuthenticationPrincipal UUID owner,@PathVariable UUID purchase) {
        return orders.history(owner,purchase);
    }

    @PostMapping("/{purchase}/verify")
    Order verify(@AuthenticationPrincipal UUID owner,@PathVariable UUID purchase,@Valid @RequestBody Proof proof) {
        return checkout.verify(owner,purchase,proof.paymentId(),proof.signature());
    }

    @PostMapping("/{purchase}/refresh")
    Order refresh(@AuthenticationPrincipal UUID owner,@PathVariable UUID purchase) {
        return checkout.refresh(owner,purchase);
    }

    @PostMapping("/{purchase}/refund")
    Order refund(@AuthenticationPrincipal UUID owner,@PathVariable UUID purchase) {
        return checkout.refund(owner,purchase);
    }

    @GetMapping("/{purchase}/reconcile")
    Checkout.Match reconcile(@AuthenticationPrincipal UUID owner,@PathVariable UUID purchase,@RequestParam LocalDate day) {
        return checkout.reconcile(owner,purchase,day);
    }

    @PostMapping(value="/webhook",consumes="application/json")
    ResponseEntity<Void> event(@RequestHeader("x-razorpay-event-id") String eventId,
            @RequestHeader("X-Razorpay-Signature") String signature,@RequestBody byte[] body) {
        checkout.webhook(eventId,signature,body);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(Razorpay.Unavailable.class)
    ResponseEntity<?> unavailable() {
        return ResponseEntity.status(503).body(Map.of("error","PROVIDER_UNAVAILABLE"));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<?> denied(IllegalArgumentException error) {
        String code=error.getMessage();
        return ResponseEntity.status("INVALID_SIGNATURE".equals(code) ? 401 : 409).body(Map.of("error",code));
    }
}
