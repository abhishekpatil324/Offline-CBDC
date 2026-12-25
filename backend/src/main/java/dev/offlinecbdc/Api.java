package dev.offlinecbdc;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;

@RestController
@RequestMapping("/api")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="relay.mode",havingValue="SIMULATION")
class Api {
    private final Simulation sim;
    Api(Simulation sim) { this.sim=sim; }

    record Credentials(@NotNull @Pattern(regexp="[a-z0-9_]{3,40}") String username,
                       @NotNull @Pattern(regexp="[ -~]{12,64}") String password) {}
    record Reservation(@NotNull UUID id, @NotNull UUID device, @Positive @Max(200000) long paise) {}
    enum Channel { BLE, QR }
    record Payment(@NotNull UUID purchase,@NotNull UUID authorization,@Positive long paise,@NotNull Channel channel) {}
    enum Operation { ACCEPT_LOSE_ACK, ACCEPT, RECOVER, SYNC, REFUND }
    record Command(@NotNull Operation operation,@NotNull Channel channel) {}

    @PostMapping("/devices/{id}") UUID enroll(@AuthenticationPrincipal UUID owner,@PathVariable UUID id) {
        return sim.enroll(owner,id);
    }
    @PostMapping("/reserve") UUID reserve(@AuthenticationPrincipal UUID owner,@Valid @RequestBody Reservation r) {
        return sim.reserve(owner,r);
    }
    @PostMapping("/payments") UUID pay(@AuthenticationPrincipal UUID owner,@Valid @RequestBody Payment p) {
        return sim.pay(owner,p);
    }
    @PostMapping("/payments/{id}") Map<String,Object> change(@AuthenticationPrincipal UUID owner,
            @PathVariable UUID id,@Valid @RequestBody Command c) { return sim.command(owner,id,c); }
    @GetMapping("/state") Map<String,Object> state(@AuthenticationPrincipal UUID owner) { return sim.state(owner); }
}

@RestControllerAdvice
class Errors {

    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class,
        org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    ResponseEntity<?> invalid() { return ResponseEntity.badRequest().body(Map.of("error","INVALID_INPUT")); }
    @ExceptionHandler(DuplicateKeyException.class)
    ResponseEntity<?> duplicate() { return ResponseEntity.status(409).body(Map.of("error","CONFLICT")); }
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<?> denied(IllegalArgumentException ex) {
        return ResponseEntity.status("BAD_LOGIN".equals(ex.getMessage()) ? 401 : 409)
            .body(Map.of("error",ex.getMessage()!=null && ex.getMessage().matches("[A-Z_]{2,48}")?
                ex.getMessage():"INVALID_INPUT"));
    }
}
