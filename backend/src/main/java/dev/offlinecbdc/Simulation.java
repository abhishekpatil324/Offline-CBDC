package dev.offlinecbdc;

import java.security.SecureRandom;
import java.util.*;
import static java.util.UUID.randomUUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@Service
@Transactional
class Simulation {
    private final JdbcTemplate db;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(11);
    private final SecureRandom random = new SecureRandom();

    Simulation(JdbcTemplate db) { this.db=db; }

    Map<String,String> register(Api.Credentials c) {
        UUID owner=randomUUID();
        db.update("insert into users(id,username,password_hash) values(?,?,?)",owner,c.username(),passwords.encode(c.password()));
        db.update("insert into merchant_terminals values(?,?,?)",randomUUID(),owner,200000);
        for (String bucket:List.of("AVAILABLE","RESERVED","ISSUER","MERCHANT","DISPUTED"))
            db.update("insert into ledger_accounts values(?,?)",owner,bucket);
        post(owner,"ISSUE",owner,"ISSUER","AVAILABLE",500000);
        return session(owner);
    }

    Map<String,String> login(Api.Credentials c) {
        var user=one("select id,password_hash from users where username=?",c.username());
        require(!user.isEmpty() && passwords.matches(c.password(),(String)user.get("password_hash")),"BAD_LOGIN");
        return session((UUID)user.get("id"));
    }

    private Map<String,String> session(UUID owner) {
        byte[] bytes=new byte[32];
        random.nextBytes(bytes);
        String token=HexFormat.of().formatHex(bytes);
        db.update("insert into sessions values(?,?,now()+interval '30 minutes')",Security.digest(token),owner);
        return Map.of("token",token);
    }

    private Map<String,Object> one(String sql,Object... args) {
        return db.queryForList(sql,args).stream().findFirst().orElse(Map.of());
    }

    private void lock(UUID owner) {
        db.queryForObject("select id from users where id=? for update",UUID.class,owner);
    }

    private static void require(boolean condition,String code) {
        if (!condition) throw new IllegalArgumentException(code);
    }

    UUID enroll(UUID owner,UUID device) {
        lock(owner);
        db.update("insert into devices(id,owner) values(?,?) on conflict do nothing",device,owner);
        require(!one("select id from devices where id=? and owner=? and not revoked",device,owner).isEmpty(),"DEVICE_DENIED");
        return device;
    }

    private long balance(UUID owner,String bucket) {
        return db.queryForObject("select coalesce(sum(delta),0) from ledger_entries where owner=? and bucket=?",
            Long.class,owner,bucket);
    }

    private UUID post(UUID owner,String purpose,UUID reference,String from,String to,long paise) {
        if (!from.equals("ISSUER")) require(balance(owner,from)>=paise,"INSUFFICIENT_FUNDS");
        UUID journal=randomUUID();
        db.update("insert into ledger_journals(id,owner,purpose,reference,source,destination,paise) values(?,?,?,?,?,?,?)",
            journal,owner,purpose,reference,from,to,paise);
        return journal;
    }

    UUID reserve(UUID owner,Api.Reservation r) {
        lock(owner);
        require(!one("select id from devices where owner=? and id=? and not revoked",owner,r.device()).isEmpty(),"DEVICE_DENIED");
        var old=one("select * from offline_authorizations where id=?",r.id());
        if (!old.isEmpty()) {
            require(old.get("device").equals(r.device()) && old.get("paise").equals(r.paise()),"KEY_REUSED");
            return r.id();
        }
        require(balance(owner,"RESERVED")+r.paise()<=200000,"RESERVE_CAP");
        post(owner,"RESERVE",r.id(),"AVAILABLE","RESERVED",r.paise());
        db.update("insert into offline_authorizations values(?,?,?,?,now()+interval '24 hours')",
            r.id(),r.device(),r.paise(),r.paise());
        return r.id();
    }

    UUID pay(UUID owner,Api.Payment p) {
        lock(owner);
        var old=one("select * from payment_intents where owner=? and purchase=?",owner,p.purchase());
        if (!old.isEmpty()) {
            require(old.get("paise").equals(p.paise()) && old.get("authorization_id").equals(p.authorization()),"KEY_REUSED");
            return (UUID)old.get("id");
        }
        var grant=one("""
            select a.remaining, floor(extract(epoch from (now()-a.expires+interval '24 hours'))/3600)::int age
            from offline_authorizations a join devices d on d.id=a.device
            where a.id=? and d.owner=? and not d.revoked and a.expires>now()
            """,p.authorization(),owner);
        require(!grant.isEmpty(),"AUTHORIZATION_INVALID");
        var terminal=one("select * from merchant_terminals where owner=?",owner);
        int pending=db.queryForObject("select count(*) from payment_intents where owner=? and state not in ('SETTLED','REVERSED')",
            Integer.class,owner);
        var decision=Aprr.decide(new Aprr.Evidence(Aprr.Prior.NEW,false,false,false,0,true,true,
            p.paise(),balance(owner,"RESERVED"),(long)grant.get("remaining"),(long)terminal.get("remaining"),
            (int)grant.get("age"),pending,0,p.channel()==Api.Channel.BLE,p.channel()==Api.Channel.QR,false),Aprr.LOCAL);
        require(decision.action()==Aprr.Action.OFFLINE,decision.reason());
        UUID id=randomUUID();
        db.update("update offline_authorizations set remaining=remaining-? where id=?",p.paise(),p.authorization());
        db.update("update merchant_terminals set remaining=remaining-? where owner=?",p.paise(),owner);
        db.update("insert into payment_intents(id,purchase,owner,terminal,authorization_id,paise,state) values(?,?,?,?,?,?,'TRANSMITTED')",
            id,p.purchase(),owner,terminal.get("id"),p.authorization(),p.paise());
        db.update("insert into payment_attempts values(?,?,?)",randomUUID(),id,p.channel().name());
        audit(id,0,"TRANSMITTED",p.channel());
        return id;
    }

    private void audit(UUID id,int version,String event,Api.Channel channel) {
        db.update("insert into audit_events(intent,version,event,channel,session_id) values(?,?,?,?,?)",
            id,version,event,channel.name(),randomUUID());
    }

    Map<String,Object> command(UUID owner,UUID id,Api.Command c) {
        lock(owner);
        var row=one("select * from payment_intents where owner=? and id=?",owner,id);
        require(!row.isEmpty(),"UNKNOWN_INTENT");
        int version=(int)row.get("version");
        long amount=(long)row.get("paise");
        String current=(String)row.get("state");
        boolean accepted=!one("select id from payment_receipts where intent=?",id).isEmpty();
        String target;
        switch(c.operation()) {
            case ACCEPT, ACCEPT_LOSE_ACK -> {
                if (accepted) return row;
                require(current.equals("TRANSMITTED"),"WRONG_STATE");
                db.update("insert into payment_receipts(id,intent) values(?,?)",randomUUID(),id);
                audit(id,++version,"MERCHANT_ACCEPTED",c.channel());
                target=c.operation()==Api.Operation.ACCEPT ? "ACKNOWLEDGED" : "UNCERTAIN";
            }
            case RECOVER -> {
                require(accepted,"NO_RECEIPT");
                if (!current.equals("UNCERTAIN")) return row;
                target="ACKNOWLEDGED";
            }
            case SYNC -> {
                if (current.equals("SETTLED") || current.equals("REVERSED")) return row;
                require(accepted,"NO_RECEIPT");
                UUID journal=post(owner,"SETTLE",id,"RESERVED","MERCHANT",amount);
                db.update("insert into settlements values(?,?,?)",randomUUID(),id,journal);
                db.update("update merchant_terminals set remaining=remaining+? where owner=?",amount,owner);
                target="SETTLED";
            }
            case REFUND -> {
                if (current.equals("REVERSED")) return row;
                require(current.equals("SETTLED"),"WRONG_STATE");
                post(owner,"REFUND",id,"MERCHANT","AVAILABLE",amount);
                target="REVERSED";
            }
            default -> throw new IllegalArgumentException("INVALID_COMMAND");
        }
        audit(id,++version,target,c.channel());
        db.update("update payment_intents set state=?,version=? where id=?",target,version,id);
        return one("select * from payment_intents where id=?",id);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    Map<String,Object> state(UUID owner) {
        return Map.of("mode","SIMULATION",
            "available",balance(owner,"AVAILABLE"),"reserved",balance(owner,"RESERVED"),
            "merchant",balance(owner,"MERCHANT"),
            "terminal",one("select * from merchant_terminals where owner=?",owner),
            "grants",db.queryForList("""
                select a.* from offline_authorizations a join devices d on d.id=a.device
                where d.owner=? order by expires desc
                """,owner),
            "payments",db.queryForList("""
                select p.*,a.channel,r.id receipt,s.id settlement from payment_intents p
                join payment_attempts a on a.intent=p.id left join payment_receipts r on r.intent=p.id
                left join settlements s on s.intent=p.id where p.owner=? order by p.created_at desc
                """,owner),
            "events",db.queryForList("""
                select e.* from audit_events e join payment_intents p on p.id=e.intent
                where p.owner=? order by e.occurred_at,e.version
                """,owner),
            "journals",db.queryForList("select * from ledger_journals where owner=? order by posted_at desc",owner));
    }
}
