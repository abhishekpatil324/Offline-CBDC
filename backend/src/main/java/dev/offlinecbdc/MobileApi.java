package dev.offlinecbdc;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/mobile")
@ConditionalOnProperty(name="relay.mode",havingValue="SIMULATION")
class MobileApi {
    record Registration(@NotNull String mobile,@NotNull String name,@NotNull String password) {}
    record Login(@NotNull String mobile,@NotNull String password) {}
    record Recipient(@NotNull String mobile) {}
    enum Action { SEND, LOAD, RETURN }
    enum Source { AVAILABLE, OFFLINE }
    record Transfer(@NotNull UUID purchase,@NotNull Action action,@NotNull Source source,
                    @Positive @Max(99999999) long paise,String mobile) {}

    private final MobileWallet wallet;
    MobileApi(MobileWallet wallet) { this.wallet=wallet; }

    @PostMapping("/register") Map<String,String> register(@Valid @RequestBody Registration input) {
        return wallet.register(input);
    }
    @PostMapping("/login") Map<String,String> login(@Valid @RequestBody Login input) {
        return wallet.login(input);
    }
    @GetMapping("/state") Map<String,Object> state(@AuthenticationPrincipal UUID owner) {
        return wallet.state(owner);
    }
    @PostMapping("/recipient") Map<String,String> recipient(@AuthenticationPrincipal UUID owner,
            @Valid @RequestBody Recipient input) {
        return wallet.recipient(owner,input.mobile());
    }
    @PostMapping("/transfers") MobileWallet.Receipt transfer(@AuthenticationPrincipal UUID owner,
            @RequestHeader("Authorization") String bearer,@Valid @RequestBody Transfer input) {
        return wallet.transfer(owner,Security.digest(bearer.substring(7)),input);
    }
}
