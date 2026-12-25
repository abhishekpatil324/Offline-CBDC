package dev.offlinecbdc;

import jakarta.validation.Valid;
import java.security.SecureRandom;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class AccountApi {
    private final Accounts accounts;
    AccountApi(Accounts accounts) { this.accounts=accounts; }

    @GetMapping("/mode") Map<String,String> mode(@Value("${relay.mode}") String mode) {
        return Map.of("mode",mode);
    }
    @PostMapping("/register") Map<String,String> register(@Valid @RequestBody Api.Credentials c) {
        return accounts.register(c);
    }
    @PostMapping("/login") Map<String,String> login(@Valid @RequestBody Api.Credentials c) {
        return accounts.login(c);
    }
    @PostMapping("/logout") Map<String,Boolean> logout(@RequestHeader("Authorization") String bearer) {
        accounts.logout(bearer);
        return Map.of("signedOut",true);
    }
}

@Service
@Transactional
class Accounts {
    private final JdbcTemplate db;
    private final String mode;
    private final Optional<Simulation> simulation;
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder(11);
    private final SecureRandom random=new SecureRandom();
    private final String dummyHash=passwords.encode(UUID.randomUUID().toString());

    Accounts(JdbcTemplate db, @Value("${relay.mode}") String mode, Optional<Simulation> simulation) {
        this.db=db;
        this.mode=mode;
        this.simulation=simulation;
    }

    Map<String,String> register(Api.Credentials c) {
        return session(create(c));
    }
    UUID create(Api.Credentials c) {
        UUID owner=UUID.randomUUID();
        db.update("insert into users(id,mode,username,password_hash) values(?,?,?,?)",
            owner,mode,c.username(),passwords.encode(c.password()));
        simulation.ifPresent(sim -> sim.initialize(owner));
        return owner;
    }

    Map<String,String> login(Api.Credentials c) {
        var users=db.queryForList("""
            select id,password_hash from users where mode=? and username=?
            and not exists(select from mobile_profiles m where m.owner=users.id)
            """,mode,c.username());
        return session(authenticate(users,c.password()));
    }

    UUID authenticate(List<Map<String,Object>> users,String password) {
        String hash=users.isEmpty()?dummyHash:(String)users.getFirst().get("password_hash");
        if (!passwords.matches(password,hash) || users.isEmpty())
            throw new IllegalArgumentException("BAD_LOGIN");
        return (UUID)users.getFirst().get("id");
    }

    Map<String,String> session(UUID owner) {
        db.update("delete from sessions where expires<=now()");
        byte[] bytes=new byte[32];
        random.nextBytes(bytes);
        String token=HexFormat.of().formatHex(bytes);
        db.update("insert into sessions values(?,?,now()+interval '30 minutes')",Security.digest(token),owner);
        return Map.of("token",token);
    }
    void logout(String bearer) {
        db.update("delete from sessions where token_hash=?",Security.digest(bearer.substring(7)));
    }
}
