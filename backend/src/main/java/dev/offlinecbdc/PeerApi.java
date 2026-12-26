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
    private final PeerControl control;
    private final PeerWatch watch;
    PeerApi(PeerTransfers transfers,LabIssuer issuer,PeerControl control,PeerWatch watch) {
        this.control=control; this.watch=watch; this.transfers=transfers; this.issuer=issuer; }

    record Proof(@NotBlank @Size(max=512) String proof, UUID nonce,
        @Size(max=8) List<@NotBlank @Size(max=8192) String> chain,@Pattern(regexp="[0-9]{6}") String code) {}
    record Renew(@NotNull UUID nonce,@NotBlank @Size(max=512) String proof) {}
    record Check(@NotNull UUID nonce, UUID grant) {}
    record Rotation(@NotNull UUID successor,@NotNull UUID nonce,
        @NotBlank @Size(max=320) String retire,@NotBlank @Size(max=320) String activate) {}
    @PostMapping("/devices/{id}/rotate") Map<String,Boolean> rotate(@AuthenticationPrincipal UUID owner,
            @PathVariable UUID id,@Valid @RequestBody Rotation change) {
        return observe(owner,id,()->{
            control.rotate(owner,id,change);
            return Map.of("rotated",true);
        });
    }
    private <T> T observe(UUID owner,UUID ref,java.util.function.Supplier<T> action) {
        try {return action.get();}
        catch(IllegalArgumentException ex){
            // The settlement transaction already attributed a confirmed conflict to the payer.
            if(!"GRANT_ALREADY_SPENT".equals(ex.getMessage())) watch.denied(owner,ref,ex.getMessage());
            throw ex;
        }
    }
    record Hold(@NotNull UUID id,@NotNull UUID device,@Min(1) @Max(50000) long paise,@NotBlank @Size(max=512) String proof) {}
    record Bundle(@NotNull UUID purchase,@NotBlank @Size(max=800) String request,
                  @NotBlank @Size(max=1400) String payment,@NotBlank @Size(max=200) String receipt) {}

    @GetMapping("/issuer") Map<String,String> issuer() { return Map.of("issuer",issuer.encoded()); }
    @PostMapping("/devices") Map<String,String> enroll(@AuthenticationPrincipal UUID owner,@Valid @RequestBody Proof input) {
        return observe(owner,null,()->transfers.enroll(owner,input.proof(),input.nonce(),input.chain(),input.code()));
    }
    @PostMapping("/holds") Map<String,String> hold(@AuthenticationPrincipal UUID owner,@Valid @RequestBody Hold input) {
        return observe(owner,input.id(),()->transfers.hold(owner,input));
    }
    @PostMapping("/sync") Map<String,Object> sync(@AuthenticationPrincipal UUID owner,@Valid @RequestBody Bundle bundle) {
        return observe(owner,bundle.purchase(),()->transfers.confirm(transfers.settle(owner,bundle)));
    }
    @GetMapping("/purchases/{purchase}") Map<String,Object> status(@AuthenticationPrincipal UUID owner,@PathVariable UUID purchase) {
        return transfers.confirm(transfers.status(owner,purchase));
    }
    @GetMapping("/state") Map<String,Object> state(@AuthenticationPrincipal UUID owner) { return transfers.summary(owner); }
    @PostMapping("/devices/{id}/challenge") Map<String,Object> challenge(@AuthenticationPrincipal UUID owner,@PathVariable UUID id) {
        return control.challenge(owner,id);
    }
    @PostMapping("/devices/{id}/renew") Map<String,String> renew(@AuthenticationPrincipal UUID owner,@PathVariable UUID id,@Valid @RequestBody Renew input) {
        return observe(owner,id,()->control.renew(owner,id,input));
    }
    @PostMapping("/devices/{id}/checkpoint") Map<String,Object> checkpoint(@AuthenticationPrincipal UUID owner,@PathVariable UUID id,@Valid @RequestBody Check input) {
        return control.checkpoint(owner,id,input.nonce(),input.grant());
    }
    @GetMapping("/operations") Map<String,Object> operations(@AuthenticationPrincipal UUID owner) {
        return control.operations(owner);
    }
    @PostMapping("/holds/{id}/close") Map<String,UUID> close(@AuthenticationPrincipal UUID owner,@PathVariable UUID id) {
        return Map.of("journal",control.close(owner,id));
    }
    @PostMapping("/disputes/{id}") Map<String,Boolean> dispute(@AuthenticationPrincipal UUID owner,@PathVariable UUID id) {
        control.dispute(owner,id);
        return Map.of("recorded",true);
    }
    @PostMapping("/reviews/{event}/ack") Map<String,Boolean> ack(@AuthenticationPrincipal UUID owner,@PathVariable long event) {
        control.acknowledge(owner,event);
        return Map.of("recorded",true);
    }
    @PostMapping("/devices/{id}/revoke") Map<String,Boolean> revoke(@AuthenticationPrincipal UUID owner,@PathVariable UUID id) {
        transfers.revoke(owner,id);
        return Map.of("revoked",true);
    }
}
