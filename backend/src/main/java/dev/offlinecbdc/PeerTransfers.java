package dev.offlinecbdc;

import java.time.Instant;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import dev.offlinecbdc.protocol.PeerProof;
import static dev.offlinecbdc.protocol.PeerProof.*;

@Service
@Transactional
@ConditionalOnProperty(name="relay.mode",havingValue="SIMULATION")
class PeerTransfers {
    private final JdbcTemplate db;
    private final LabIssuer issuer;
    private final Simulation ledger;

    PeerTransfers(JdbcTemplate db,LabIssuer issuer,Simulation ledger) {
        this.db=db; this.issuer=issuer; this.ledger=ledger;
    }
    private static void check(boolean condition,String code) {
        if (!condition) throw new IllegalArgumentException(code);
    }
    private Map<String,Object> one(String sql,Object... args) {
        return db.queryForList(sql,args).stream().findFirst().orElse(Map.of());
    }
    private static long now() { return Instant.now().getEpochSecond(); }

    Map<String,String> enroll(UUID owner,String proof) {
        Device d=enrolled(proof,issuer.encoded());
        ledger.lock(owner);
        check(d.alias().equals(db.queryForObject("select username from users where id=?",String.class,owner)),"ACCOUNT_MISMATCH");
        long expires=now()+30*DAY;
        String cert=issuer.sign(certificateBody(d,expires));
        db.update("""
            insert into peer_devices(id,owner,public_key,certificate,expires) values(?,?,?,?,?)
            on conflict(id) do nothing
            """,d.id(),owner,encode(d.key().getEncoded()),cert,expires);
        var device=one("select * from peer_devices where id=? and owner=? and not revoked and expires>?",d.id(),owner,now());
        check(encode(d.key().getEncoded()).equals(device.get("public_key")),"DEVICE_DENIED");
        return Map.of("certificate",(String)device.get("certificate"));
    }

    Map<String,String> hold(UUID owner,PeerApi.Hold request) {
        ledger.lock(owner);
        long time=now();
        var device=one("select * from peer_devices where owner=? and id=? and not revoked and expires>?",
            owner,request.device(),time);
        check(!device.isEmpty(),"DEVICE_DENIED");
        reserve(request.proof(),request.id(),request.device(),request.paise(),key((String)device.get("public_key")));
        var prior=one("select * from peer_grants where id=?",request.id());
        if (!prior.isEmpty()) {
            check(request.device().equals(prior.get("device")) && prior.get("paise").equals(request.paise()),"KEY_REUSED");
            return Map.of("grant",(String)prior.get("token"));
        }
        check(request.paise()>0 && request.paise()<=CAP && ledger.balance(owner,"RESERVED")+request.paise()<=200000,"RESERVE_CAP");
        check(one("""
            select g.id from peer_grants g where g.device=? and not exists
            (select 1 from peer_postings p where p.grant_id=g.id)
            """,request.device()).isEmpty(),"OUTSTANDING_GRANT");
        long expires=Math.min(time+DAY,(long)device.get("expires"));
        var token=issuer.sign(grantBody(request.id(),request.device(),request.paise(),time,expires));
        UUID journal=ledger.post(owner,"PEER_HOLD",request.id(),"AVAILABLE","RESERVED",request.paise());
        db.update("insert into peer_grants(id,owner,device,paise,expires,token,journal) values(?,?,?,?,?,?,?)",
            request.id(),owner,request.device(),request.paise(),expires,token,journal);
        return Map.of("grant",token);
    }

    record Posted(UUID id,UUID purchase,long paise,String receipt,String paymentHash) {}
    Map<String,Object> confirm(Posted p) {
        String proof=issuer.sign(postedBody(p.id(),p.purchase(),p.paise(),p.paymentHash(),p.receipt()));
        return Map.of("id",p.id(),"purchase",p.purchase(),"paise",p.paise(),
            "receipt",p.receipt(),"paymentHash",p.paymentHash(),"proof",proof);
    }
    private Posted result(Map<String,Object> row) {
        return new Posted((UUID)row.get("id"),(UUID)row.get("purchase"),(long)row.get("paise"),
            (String)row.get("receipt"),PeerProof.hash((String)row.get("payment")));
    }
    private Map<String,Object> find(UUID owner,UUID purchase) {
        return one("select * from peer_postings where purchase=? and (payer=? or receiver=?)",purchase,owner,owner);
    }
    Posted status(UUID owner,UUID purchase) {
        var row=find(owner,purchase);
        check(!row.isEmpty(),"NOT_SETTLED");
        return result(row);
    }

    private UUID ownerOf(Device device) {
        var row=one("select owner from peer_devices where id=? and public_key=?",device.id(),encode(device.key().getEncoded()));
        check(!row.isEmpty(),"UNKNOWN_DEVICE");
        return (UUID)row.get("owner");
    }

    Posted settle(UUID caller,PeerApi.Bundle b) {
        var posted=find(caller,b.purchase());
        if (!posted.isEmpty()) return replay(posted,b);
        Payment p=receipt(b.request(),b.payment(),b.receipt(),issuer.key(),now());
        var request=p.request();
        check(b.purchase().equals(request.purchase()),"WRONG_PURCHASE");
        UUID sender=ownerOf(p.sender()), recipient=ownerOf(request.receiver());
        check(!sender.equals(recipient) && (sender.equals(caller)||recipient.equals(caller)),"NOT_PARTICIPANT");

        // Both owners are locked in global order, including when the receiver reconnects first.
        db.queryForList("select id from users where id in (?,?) order by id for update",sender,recipient);
        posted=find(caller,b.purchase());
        if (!posted.isEmpty()) return replay(posted,b);
        var grant=one("select * from peer_grants where id=? and owner=? and device=? for update",
            p.grant().id(),sender,p.sender().id());
        check(!grant.isEmpty() && grant.get("paise").equals(p.grant().limit()) &&
            b.payment().contains("."+grant.get("token")+"."),"UNKNOWN_GRANT");
        check(db.queryForObject("select count(*) from peer_devices where id in (?,?) and not revoked and expires>?",
            Integer.class,p.sender().id(),request.receiver().id(),now())==2,"DEVICE_DENIED");
        check((long)grant.get("expires")>now(),"EXPIRED_GRANT");
        check(one("select id from peer_postings where grant_id=?",p.grant().id()).isEmpty(),"GRANT_ALREADY_SPENT");
        check(ledger.balance(sender,"RESERVED")>=p.grant().limit(),"MISSING_RESERVE");
        UUID journal=UUID.randomUUID();
        db.update("""
            insert into peer_postings(id,purchase,grant_id,payer,receiver,receiving_device,held,paise,request,payment,receipt)
            values(?,?,?,?,?,?,?,?,?,?,?)
            """,journal,request.purchase(),p.grant().id(),sender,recipient,request.receiver().id(),p.grant().limit(),
            request.paise(),b.request(),b.payment(),b.receipt());
        long unused=p.grant().limit()-request.paise();
        if (unused>0) ledger.post(sender,"PEER_CHANGE",p.grant().id(),"RESERVED","AVAILABLE",unused);
        return new Posted(journal,request.purchase(),request.paise(),b.receipt(),PeerProof.hash(b.payment()));
    }

    private Posted replay(Map<String,Object> prior,PeerApi.Bundle b) {
        check(b.request().equals(prior.get("request")) && b.payment().equals(prior.get("payment")) &&
            b.receipt().equals(prior.get("receipt")),"CONFLICTING_EVIDENCE");
        return result(prior);
    }

    void revoke(UUID owner,UUID device) {
        ledger.lock(owner);
        check(db.update("update peer_devices set revoked=true where owner=? and id=?",owner,device)==1,"DEVICE_DENIED");
        db.update("delete from sessions where owner=?",owner);
    }
    Map<String,Object> summary(UUID owner) {
        ledger.lock(owner);
        return Map.of("available",ledger.balance(owner,"AVAILABLE"),"reserved",ledger.balance(owner,"RESERVED"),
            "devices",db.queryForList("select id,revoked,expires from peer_devices where owner=?",owner),
            "transfers",db.queryForList("""
                select purchase,id,paise,(receiver=?) incoming,posted_at from peer_postings
                where payer=? or receiver=? order by posted_at desc limit 50
                """,owner,owner,owner));
    }
}
