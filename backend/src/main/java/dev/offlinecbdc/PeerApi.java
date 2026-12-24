package dev.offlinecbdc;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/peer")
@ConditionalOnProperty(name="relay.mode",havingValue="SIMULATION")
class PeerApi {
    private final PeerTransfers transfers;
    private final LabIssuer issuer;
    PeerApi(PeerTransfers transfers,LabIssuer issuer) { this.transfers=transfers; this.issuer=issuer; }

    record Proof(@NotBlank @Size(max=512) String proof) {}
    record Hold(@NotNull UUID id,@NotNull UUID device,@Min(1) @Max(50000) long paise,@NotBlank @Size(max=512) String proof) {}
    record Bundle(@NotNull UUID purchase,@NotBlank @Size(max=650) String request,
                  @NotBlank @Size(max=1400) String payment,@NotBlank @Size(max=200) String receipt) {}

    @GetMapping("/issuer") Map<String,String> issuer() { return Map.of("issuer",issuer.encoded()); }
    @PostMapping("/devices") Map<String,String> enroll(@AuthenticationPrincipal UUID owner,@Valid @RequestBody Proof input) {
        return transfers.enroll(owner,input.proof());
    }
    @PostMapping("/holds") Map<String,String> hold(@AuthenticationPrincipal UUID owner,@Valid @RequestBody Hold input) {
        return transfers.hold(owner,input);
    }
    @PostMapping("/sync") Map<String,Object> sync(@AuthenticationPrincipal UUID owner,@Valid @RequestBody Bundle bundle) {
        return transfers.confirm(transfers.settle(owner,bundle));
    }
    @GetMapping("/purchases/{purchase}") Map<String,Object> status(@AuthenticationPrincipal UUID owner,@PathVariable UUID purchase) {
        return transfers.confirm(transfers.status(owner,purchase));
    }
    @GetMapping("/state") Map<String,Object> state(@AuthenticationPrincipal UUID owner) { return transfers.summary(owner); }
    @PostMapping("/devices/{id}/revoke") Map<String,Boolean> revoke(@AuthenticationPrincipal UUID owner,@PathVariable UUID id) {
        transfers.revoke(owner,id);
        return Map.of("revoked",true);
    }
}
