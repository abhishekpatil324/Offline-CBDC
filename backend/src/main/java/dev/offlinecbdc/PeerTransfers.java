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

    private final PeerControl control;
    private final PeerWatch watch;
    private final AndroidTrust trust;
    PeerTransfers(JdbcTemplate db,LabIssuer issuer,Simulation ledger,PeerControl control,PeerWatch watch,AndroidTrust trust) {
        this.control=control; this.watch=watch; this.trust=trust;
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
        return enroll(owner,proof,null,null,null);
    }
    Map<String,String> enroll(UUID owner,String proof,UUID nonce,List<String> chain,String code) {
        Device d=enrolled(proof,issuer.encoded());
        ledger.lock(owner);
        check(d.alias().equals(db.queryForObject("select username from users where id=?",String.class,owner)),"ACCOUNT_MISMATCH");
        var prior=one("select * from peer_devices where owner=? and id=? and not revoked and expires>?",owner,d.id(),now());
        if(!prior.isEmpty()) {
            check(prior.get("public_key").equals(encode(d.key().getEncoded())),"DEVICE_DENIED");
            control.checkTrust(d.id());
            return Map.of("certificate",(String)prior.get("certificate"));
        }
        check(db.queryForObject("select count(*) from peer_devices where owner=? and not revoked",Integer.class,owner)<5,"DEVICE_LIMIT");
        control.authorizeEnrollment(owner,d.id(),nonce,code);
        var evidence=trust.verify(d.key(),nonce,chain);
        long expires=now()+30*DAY;
        String cert=issuer.sign(certificateBody(d,expires));
        db.update("""
            insert into peer_devices(id,owner,public_key,certificate,expires,assurance) values(?,?,?,?,?,?)
            on conflict(id) do nothing
            """,d.id(),owner,encode(d.key().getEncoded()),cert,expires,evidence.level());
        if(trust.strict())db.update("insert into peer_assurance(device,app_digest,root_digest,serials,valid_until) values(?,?,?,?,?)",
            d.id(),evidence.app(),evidence.root(),evidence.serials(),evidence.until());
        watch.record(owner,"ENROLLED",d.id(),false,null);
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
        control.checkTrust(request.device());
        reserve(request.proof(),request.id(),request.device(),request.paise(),key((String)device.get("public_key")));
        control.checkIssuance(request.device());
        var prior=one("select * from peer_grants where id=?",request.id());
        if (!prior.isEmpty()) {
            check(request.device().equals(prior.get("device")) && prior.get("paise").equals(request.paise()),"KEY_REUSED");
            check((long)prior.get("expires")>time &&
                one("select journal from peer_final where grant_id=?",request.id()).isEmpty(),"GRANT_INACTIVE");
            return Map.of("grant",(String)prior.get("token"));
        }
        check(request.paise()>0 && request.paise()<=CAP && ledger.balance(owner,"RESERVED")+request.paise()<=200000,"RESERVE_CAP");
        var risk=control.policy(owner);
        check(request.paise()<=risk.limit(),risk.reason());
        long expires=Math.min(time+DAY,(long)device.get("expires"));
        var token=issuer.sign(grantBody(request.id(),request.device(),request.paise(),time,expires));
        if(ledger.mobile(owner)) ledger.post(owner,"OFFLINE_GRANT",request.id(),"OFFLINE","AVAILABLE",request.paise());
        UUID journal=ledger.post(owner,"PEER_HOLD",request.id(),"AVAILABLE","RESERVED",request.paise());
        db.update("insert into peer_grants(id,owner,device,paise,expires,token,journal) values(?,?,?,?,?,?,?)",
            request.id(),owner,request.device(),request.paise(),expires,token,journal);
        watch.record(owner,risk.limit()<CAP?"REDUCED_HOLD":"RESERVED",request.id(),false,null);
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

    // Only risk evidence and the issuance block survive this rejection.
    private static final class ConfirmedConflict extends IllegalArgumentException {
        ConfirmedConflict() { super("GRANT_ALREADY_SPENT"); }
    }
    @Transactional(noRollbackFor=ConfirmedConflict.class)
    Posted settle(UUID caller,PeerApi.Bundle b) {
        long started=System.nanoTime();
        var posted=find(caller,b.purchase());
        if (exact(posted,b)) return result(posted);
        Payment p=receipt(b.request(),b.payment(),b.receipt(),issuer.key(),now());
        var request=p.request();
        check(b.purchase().equals(request.purchase()),"WRONG_PURCHASE");
        UUID sender=ownerOf(p.sender()), recipient=ownerOf(request.receiver());
        check(!sender.equals(recipient) && (sender.equals(caller)||recipient.equals(caller)),"NOT_PARTICIPANT");

        // Both owners are locked in global order, including when the receiver reconnects first.
        db.queryForList("select id from users where id in (?,?) order by id for update",sender,recipient);
        posted=find(caller,b.purchase());
        if (exact(posted,b)) return result(posted);
        var grant=one("select * from peer_grants where id=? and owner=? and device=? for update",
            p.grant().id(),sender,p.sender().id());
        check(!grant.isEmpty() && grant.get("paise").equals(p.grant().limit()) &&
            b.payment().contains("."+grant.get("token")+"."),"UNKNOWN_GRANT");
        check(db.queryForObject("select count(*) from peer_devices where id in (?,?) and not revoked and expires>?",
            Integer.class,p.sender().id(),request.receiver().id(),now())==2,"DEVICE_DENIED");
        control.checkTrust(p.sender().id());
        control.checkTrust(request.receiver().id());
        check(one("select journal from peer_final where grant_id=? and outcome='CLOSED'",p.grant().id()).isEmpty(),"GRANT_CLOSED");
        check((long)grant.get("expires")>now(),"EXPIRED_GRANT");
        var winner=one("select purchase,receiving_device,paise from peer_postings where grant_id=?",p.grant().id());
        if(!winner.isEmpty()) {
            // Signature bytes can differ for the same intent. Never substitute a new receipt
            // for the committed one, or attribute a receiver's retry to a double spend.
            boolean sameIntent=b.purchase().equals(winner.get("purchase"))
                && request.receiver().id().equals(winner.get("receiving_device"))
                && winner.get("paise").equals(request.paise());
            check(!sameIntent,"CONFLICTING_EVIDENCE");
            db.update("insert into peer_quarantine(device,grant_id) values(?,?) on conflict do nothing",
                p.sender().id(),p.grant().id());
            watch.denied(sender,b.purchase(),"GRANT_ALREADY_SPENT");
            throw new ConfirmedConflict();
        }
        check(posted.isEmpty(),"CONFLICTING_EVIDENCE");
        check(ledger.balance(sender,"RESERVED")>=p.grant().limit(),"MISSING_RESERVE");
        LabTelemetry.link(db);
        UUID journal=UUID.randomUUID();
        db.update("""
            insert into peer_postings(id,purchase,grant_id,payer,receiver,receiving_device,held,paise,request,payment,receipt)
            values(?,?,?,?,?,?,?,?,?,?,?)
            """,journal,request.purchase(),p.grant().id(),sender,recipient,request.receiver().id(),p.grant().limit(),
            request.paise(),b.request(),b.payment(),b.receipt());
        long unused=p.grant().limit()-request.paise();
        if (unused>0) ledger.post(sender,"PEER_CHANGE",p.grant().id(),"RESERVED","AVAILABLE",unused);
        int ms=(int)((System.nanoTime()-started)/1_000_000L);
        watch.record(sender,"SENT",request.purchase(),false,ms);
        watch.record(recipient,"RECEIVED",request.purchase(),false,ms);
        return new Posted(journal,request.purchase(),request.paise(),b.receipt(),PeerProof.hash(b.payment()));
    }

    private boolean exact(Map<String,Object> prior,PeerApi.Bundle b) {
        return b.request().equals(prior.get("request")) && b.payment().equals(prior.get("payment"))
            && b.receipt().equals(prior.get("receipt"));
    }

    void revoke(UUID owner,UUID device) {
        ledger.lock(owner);
        check(db.update("update peer_devices set revoked=true where owner=? and id=?",owner,device)==1,"DEVICE_DENIED");
        watch.record(owner,"REVOKED",device,false,null);
        db.update("delete from sessions where owner=?",owner);
    }
    Map<String,Object> summary(UUID owner) {
        ledger.lock(owner);
        return Map.of("available",ledger.balance(owner,"AVAILABLE"),"reserved",ledger.balance(owner,"RESERVED"),
            "policy",control.policy(owner),
            "devices",db.queryForList("select id,revoked,expires from peer_devices where owner=?",owner),
            "transfers",db.queryForList("""
                select purchase,id,paise,(receiver=?) incoming,posted_at from peer_postings
                where payer=? or receiver=? order by posted_at desc limit 50
                """,owner,owner,owner));
    }
}
