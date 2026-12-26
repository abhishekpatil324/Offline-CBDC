package dev.offlinecbdc;

import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class EnrollmentCodesTest {
    @TempDir Path inbox;
    Instant time=Instant.now();
    final Clock clock=new Clock(){
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return this;}
        public Instant instant(){return time;}
    };
    final UUID user=UUID.randomUUID(),device=UUID.randomUUID(),nonce=UUID.randomUUID();
    EnrollmentCodes codes;
    String code;
    @BeforeEach void setup() throws Exception {
        codes=new EnrollmentCodes(inbox.toString(),clock);
        codes.issue(user,device,nonce,"9988776655");
        code=Files.readString(inbox.resolve(nonce+".relay-otp")).split(" ")[1];
    }
    @Test void boundedAttemptsAndExpiry() throws Exception {
        assertThrows(IllegalArgumentException.class,()->codes.issue(user,device,UUID.randomUUID(),"9988776655"));
        String wrong=code.equals("123456")?"234567":"123456";
        for(int i=0;i<5;i++)assertThrows(IllegalArgumentException.class,()->codes.verify(user,device,nonce,wrong));
        assertThrows(IllegalArgumentException.class,()->codes.verify(user,device,nonce,code));
        assertFalse(Files.exists(inbox.resolve(nonce+".relay-otp")));
        time=time.plusSeconds(31);
        setup();
        time=time.plusSeconds(300);
        assertThrows(IllegalArgumentException.class,()->codes.verify(user,device,nonce,code));
        codes.sweep();
        assertFalse(Files.exists(inbox.resolve(nonce+".relay-otp")));
    }
    @Test void challengeBoundAndSingleUseAcrossConcurrentRequests() throws Exception {
        assertThrows(IllegalArgumentException.class,()->codes.verify(UUID.randomUUID(),device,nonce,code));
        assertThrows(IllegalArgumentException.class,()->codes.verify(user,UUID.randomUUID(),nonce,code));
        assertThrows(IllegalArgumentException.class,()->codes.verify(user,device,UUID.randomUUID(),code));
        try(var pool=Executors.newFixedThreadPool(4)){
            var gate=new CyclicBarrier(4);
            Callable<Boolean> check=()->{
                gate.await(5,TimeUnit.SECONDS);
                try { codes.verify(user,device,nonce,code); return true; }
                catch(IllegalArgumentException rejected){return false;}
            };
            int successes=0;
            for(var result:pool.invokeAll(Collections.nCopies(4,check)))if(result.get())successes++;
            assertEquals(1,successes);
        }
    }
    @Test void restartAndReplacementInvalidateOldCode() throws Exception {
        var restarted=new EnrollmentCodes(inbox.toString(),clock);
        assertThrows(IllegalArgumentException.class,()->restarted.verify(user,device,nonce,code));
        time=time.plusSeconds(31);
        codes.issue(user,device,UUID.randomUUID(),"9988776655");
        assertThrows(IllegalArgumentException.class,()->codes.verify(user,device,nonce,code));
    }
}
