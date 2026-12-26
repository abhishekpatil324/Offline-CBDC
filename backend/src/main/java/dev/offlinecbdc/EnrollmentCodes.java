package dev.offlinecbdc;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Single-process simulator. Only the operator of the local test inbox receives codes.
 * In-memory attempts are deliberately independent of database transaction rollbacks. */
@Component
@ConditionalOnProperty(name="relay.mode",havingValue="SIMULATION")
final class EnrollmentCodes {
    private final Clock clock;
    private final Path inbox;
    private final SecureRandom random=new SecureRandom();
    private final Map<UUID,Challenge> active=new HashMap<>();
    private final Map<UUID,Instant> lastIssued=new HashMap<>();
    private record Challenge(UUID owner,UUID device,UUID nonce,Instant until,byte[] expected,int remaining) {}

    @Autowired EnrollmentCodes(@Value("${RELAY_ENROLLMENT_OTP_DIR:}") String directory) throws IOException {
        this(directory,Clock.systemUTC());
    }
    EnrollmentCodes(String directory,Clock clock) throws IOException {
        this.clock=clock;
        inbox=directory.isBlank()?null:Files.createDirectories(Path.of(directory).toAbsolutePath());
        if(enabled()) sweep();
    }
    boolean enabled(){return inbox!=null;}
    private Path message(UUID nonce){return inbox.resolve(nonce+".relay-otp");}
    @Scheduled(fixedDelay=60000)
    synchronized void sweep() throws IOException {
        if(!enabled())return;
        var now=clock.instant();
        lastIssued.values().removeIf(t->!now.isBefore(t.plusSeconds(30)));
        active.values().removeIf(c->!now.isBefore(c.until));
        try(var files=Files.newDirectoryStream(inbox,"*.relay-otp")){
            for(var file:files) {
                String name=file.getFileName().toString();
                if(name.matches("[0-9a-f-]{36}\\.relay-otp") &&
                    active.values().stream().noneMatch(c->message(c.nonce).equals(file))) Files.deleteIfExists(file);
            }
        }
    }
    synchronized void issue(UUID owner,UUID device,UUID nonce,String mobile) {
        var now=clock.instant();
        if(!enabled())throw new IllegalStateException();
        if(lastIssued.getOrDefault(owner,Instant.EPOCH).plusSeconds(30).isAfter(now) || active.size()>=1024)
            throw new IllegalArgumentException("VELOCITY_LIMIT");
        String code=String.format(Locale.ROOT,"%06d",random.nextInt(1000000));
        try {
            var prior=active.remove(owner);
            if(prior!=null)Files.deleteIfExists(message(prior.nonce));
            Files.writeString(message(nonce),mobile.substring(6)+" "+code,StandardOpenOption.CREATE_NEW);
        } catch(IOException e){throw new IllegalArgumentException("INBOX_UNAVAILABLE");}
        lastIssued.put(owner,now);
        active.put(owner,new Challenge(owner,device,nonce,now.plusSeconds(300),code.getBytes(StandardCharsets.US_ASCII),5));
    }
    synchronized void verify(UUID owner,UUID device,UUID nonce,String code) {
        var c=active.get(owner);
        if(c==null || !c.device.equals(device) || !c.nonce.equals(nonce) || !clock.instant().isBefore(c.until))
            throw new IllegalArgumentException("CODE_EXPIRED");
        boolean valid=code!=null && code.matches("[0-9]{6}") &&
            MessageDigest.isEqual(c.expected,code.getBytes(StandardCharsets.US_ASCII));
        if(valid || c.remaining==1) {
            active.remove(owner);
            try {Files.deleteIfExists(message(c.nonce));}
            catch(IOException e){throw new IllegalArgumentException("INBOX_UNAVAILABLE");}
        } else active.put(owner,new Challenge(owner,device,nonce,c.until,c.expected,c.remaining-1));
        if(!valid)throw new IllegalArgumentException(c.remaining==1?"CODE_EXPIRED":"INVALID_CODE");
    }
}
