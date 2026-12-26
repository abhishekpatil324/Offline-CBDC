package dev.offlinecbdc;

import static dev.offlinecbdc.protocol.PeerProof.*;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(properties="relay.mode=SIMULATION")
@DirtiesContext
@org.springframework.context.annotation.Import(PeerTransfersTest.Fixture.class)
class CodeEnrollmentTest {
    @TempDir static Path inbox;
    @DynamicPropertySource static void configure(DynamicPropertyRegistry registry){
        registry.add("RELAY_ENROLLMENT_OTP_DIR",()->inbox.toString());
    }
    @Autowired MobileWallet mobile;
    @Autowired PeerTransfers transfers;
    @Autowired PeerControl control;
    @Autowired LabIssuer issuer;
    @Autowired JdbcTemplate db;

    @Test void directEnrollmentCannotSkipTheSecondChannel() throws Exception {
        String number="9"+ThreadLocalRandom.current().nextInt(100000000,1000000000);
        var profile=mobile.register(new MobileApi.Registration(number,"Demo Owner","Lab9"+UUID.randomUUID()));
        String alias=profile.get("alias");
        UUID owner=db.queryForObject("select owner from mobile_profiles where mobile=?",UUID.class,number);
        UUID device=UUID.randomUUID();
        var key=PeerTransfersTest.pair();
        String signature=PeerTransfersTest.signed(key,enrollment(device,alias,encode(key.getPublic().getEncoded()),issuer.encoded()));
        assertThrows(IllegalArgumentException.class,()->transfers.enroll(owner,signature));
        var challenge=control.challenge(owner,device);
        assertEquals(true,challenge.get("codeRequired"));
        assertFalse(challenge.containsKey("code"));
        UUID nonce=(UUID)challenge.get("nonce");
        var message=inbox.resolve(nonce+".relay-otp");
        String otp=Files.readString(message).split(" ")[1];
        assertThrows(IllegalArgumentException.class,()->transfers.enroll(owner,signature,nonce,null,null));
        String cert=transfers.enroll(owner,signature,nonce,null,otp).get("certificate");
        assertFalse(Files.exists(message));
        assertEquals(cert,transfers.enroll(owner,signature).get("certificate"));
        assertEquals(false,control.challenge(owner,device).get("codeRequired"));
    }
}
