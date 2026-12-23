package dev.offlinecbdc;

import static dev.offlinecbdc.WalletIssuer.*;
import static java.util.UUID.randomUUID;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class WalletIssuerTest {
    @Test void restrictsMerchantAndBindsEvidence() {
        var pilot=new Pilot(randomUUID(),50000);
        var p=new Purchase(randomUUID(),pilot.merchant(),"account-A",100);
        assertThrows(IllegalArgumentException.class,()->pilot.validate(new Purchase(p.id(),randomUUID(),"account-A",100)));
        assertThrows(IllegalArgumentException.class,()->pilot.validate(new Purchase(p.id(),pilot.merchant(),"account-A",50001)));
        assertEquals(State.UNKNOWN,pilot.match(p,new Evidence(p,null,State.UNKNOWN)));
        var other=new Purchase(p.id(),pilot.merchant(),"account-B",100);
        assertThrows(IllegalArgumentException.class,()->pilot.match(p,new Evidence(other,"ref",State.REDEEMED)));
        assertThrows(IllegalArgumentException.class,()->new Evidence(p,null,State.REDEEMED));
    }
}
