package dev.offlinecbdc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.beans.factory.annotation.Value;

@SpringBootApplication
public class Relay {
    public Relay(@Value("${relay.mode}") String mode) {
        if (!"SIMULATION".equals(mode)) throw new IllegalStateException("Only SIMULATION is supported");
    }

    public static void main(String[] args) {
        SpringApplication.run(Relay.class, args);
    }
}
