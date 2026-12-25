package dev.offlinecbdc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.beans.factory.annotation.Value;

@SpringBootApplication(exclude=org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration.class)
@org.springframework.scheduling.annotation.EnableScheduling
public class Relay {
    @Value("${server.address}")
    void localOnly(String address) {
        if (!"127.0.0.1".equals(address)) throw new IllegalStateException("RELAY requires IPv4 loopback");
    }

    public Relay(@Value("${relay.mode}") String mode) {
        if (!"SIMULATION".equals(mode) && !"RAZORPAY_TEST".equals(mode))
            throw new IllegalStateException("Only SIMULATION and RAZORPAY_TEST are supported");
    }

    public static void main(String[] args) {
        SpringApplication.run(Relay.class, args);
    }
}
