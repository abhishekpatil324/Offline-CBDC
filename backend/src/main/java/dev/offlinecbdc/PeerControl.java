package dev.offlinecbdc;

import dev.offlinecbdc.protocol.PeerLimits;
import static dev.offlinecbdc.protocol.PeerProof.*;
import java.time.Instant;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
@ConditionalOnProperty(name="relay.mode",havingValue="SIMULATION")
class PeerControl {
    private final JdbcTemplate db;
    private final Simulation ledger;
    private final LabIssuer issuer;
    private final PeerWatch watch;
    private final AndroidTrust trust;
    private final EnrollmentCodes codes;
    PeerControl(JdbcTemplate db,Simulation ledger,LabIssuer issuer,PeerWatch watch,AndroidTrust trust,EnrollmentCodes codes) {
        this.codes=codes;
        this.db=db;this.ledger=ledger;this.issuer=issuer;this.watch=watch;this.trust=trust;
    }
    private long now(){return Instant.now().getEpochSecond();}
    private static void check(boolean ok,String error){ if(!ok)throw new IllegalArgumentException(error); }

    Map<String,Object> challenge(UUID owner,UUID device) {
        ledger.lock(owner);
        db.update("delete from peer_challenges where owner=? and expires<=?",owner,now());
        check(db.queryForObject("select count(*) from peer_challenges where owner=?",Integer.class,owner)<8,"VELOCITY_LIMIT");
        var nonce=UUID.randomUUID();
        db.update("""
            insert into peer_challenges(owner,device,nonce,expires) values(?,?,?,?)
            on conflict(owner,device) do update set nonce=excluded.nonce,expires=excluded.expires
            """,owner,device,nonce,now()+300);
        boolean required=codes.enabled() && ledger.mobile(owner) && !db.queryForObject(
            "select exists(select from peer_devices where owner=? and id=?)",Boolean.class,owner,device);
        if(required)codes.issue(owner,device,nonce,db.queryForObject(
            "select mobile from mobile_profiles where owner=?",String.class,owner));
        return Map.of("nonce",nonce,"strict",trust.strict(),"codeRequired",required);
    }
    void authorizeEnrollment(UUID owner,UUID device,UUID nonce,String code) {
        boolean required=codes.enabled() && ledger.mobile(owner);
        if(required)codes.verify(owner,device,nonce,code);
        if(required || trust.strict())consume(owner,device,nonce);
    }
    void consume(UUID owner,UUID device,UUID nonce) {
        check(db.update("delete from peer_challenges where owner=? and device=? and nonce=? and expires>?",
            owner,device,nonce,now())==1,"CHALLENGE_EXPIRED");
    }
    void checkTrust(UUID device) {
        if(!trust.strict())return;
        var rows=db.queryForList("select * from peer_assurance where device=?",device);
        check(rows.size()==1,"ATTESTATION_REJECTED");
        var r=rows.getFirst();
        trust.recheck((String)r.get("app_digest"),(String)r.get("root_digest"),(String)r.get("serials"),(long)r.get("valid_until"));
    }
    void checkIssuance(UUID device) {
        check(!db.queryForObject("select exists(select from peer_quarantine where device=?)",Boolean.class,device),
            "KEY_QUARANTINED");
    }

    // Rotate to an independently enrolled successor. Both devices sign the same challenge.
    // Only a matching retry may recover the result without consuming another nonce.
    void rotate(UUID owner,UUID previous,PeerApi.Rotation change) {
        ledger.lock(owner);
        UUID next=change.successor();
        check(!previous.equals(next),"DEVICE_DENIED");
        var rows=db.queryForList("""
            select id,public_key,revoked,expires from peer_devices
            where owner=? and id in (?,?) order by id for update
            """,owner,previous,next);
        check(rows.size()==2,"DEVICE_DENIED");
        String intent=rotation(previous,next,change.nonce(),issuer.encoded());
        String evidence=hash(change.retire()+"|"+change.activate());
        var prior=db.queryForList("select * from peer_rotations where previous=?",previous);
        if(!prior.isEmpty()) {
            var record=prior.getFirst();
            check(next.equals(record.get("successor")) && change.nonce().equals(record.get("nonce"))
                && evidence.equals(record.get("evidence_hash")),"KEY_REUSED");
            return;
        }
        consume(owner,previous,change.nonce());
        for(var row:rows){
            UUID id=(UUID)row.get("id");
            check(!(boolean)row.get("revoked") && (long)row.get("expires")>now(),"DEVICE_DENIED");
            checkTrust(id);
            if(next.equals(id))checkIssuance(id);
            String proof=previous.equals(id)?change.retire():change.activate();
            var signer=key((String)row.get("public_key"));
            verifyRotation(proof,intent,signer);
        }
        check(!db.queryForObject("select exists(select from peer_open where device=?)",Boolean.class,previous),"OUTSTANDING_GRANT");
        db.update("insert into peer_rotations(previous,successor,nonce,evidence_hash) values(?,?,?,?)",
            previous,next,change.nonce(),evidence);
        db.update("update peer_devices set revoked=true where id=?",previous);
        db.update("delete from sessions where owner=?",owner);
        watch.record(owner,"KEY_RETIRED",previous,false,null);
        watch.record(owner,"KEY_ACTIVATED",next,false,null);
    }

    Map<String,String> renew(UUID owner,UUID id,PeerApi.Renew input) {
        ledger.lock(owner);
        var rows=db.queryForList("select * from peer_devices where id=? and owner=? and not revoked and expires>?",id,owner,now());
        check(!rows.isEmpty(),"DEVICE_DENIED");
        var row=rows.getFirst();
        checkTrust(id);
        checkIssuance(id);
        consume(owner,id,input.nonce());
        var pub=key((String)row.get("public_key"));
        verifyRenewal(input.proof(),renewal(id,input.nonce(),(String)row.get("certificate")),pub);
        String alias=db.queryForObject("select username from users where id=?",String.class,owner);
        long exp=now()+30*DAY;
        String cert=issuer.sign(certificateBody(new Device(id,alias,pub,exp),exp));
        db.update("update peer_devices set certificate=?,expires=? where id=?",cert,exp,id);
        watch.record(owner,"RENEWED",id,false,null);
        return Map.of("certificate",cert);
    }
    record Policy(long limit,String reason,int active,int recent,int exposureScore) {}
    Policy policy(UUID owner) {
        var stats=db.queryForMap("""
            select count(*) n,count(*) filter(where expires<=?) expired from peer_open where owner=?
            """,now(),owner);
        int open=((Number)stats.get("n")).intValue();
        int recent=db.queryForObject("""
            select count(*) from ledger_journals where owner=? and purpose='PEER_HOLD'
              and posted_at>=now()-interval '10 minutes'
            """,Integer.class,owner);
        boolean blocked=watch.frozen(owner) || ((Number)stats.get("expired")).longValue()>0;
        long limit=PeerLimits.reserve(open,recent,blocked);
        if(limit>0 && ledger.mobile(owner)) {
            long funded=ledger.balance(owner,"OFFLINE");
            if(funded<limit) return new Policy(funded,"OFFLINE_WALLET",open,recent,
                PeerLimits.exposure(open,recent,blocked));
        }
        return new Policy(limit,blocked?"RISK_HOLD":recent>=6?"VELOCITY_LIMIT":open>=PeerLimits.MAX_OPEN?
            "OUTSTANDING_GRANT":limit<CAP?"REDUCED_LIMIT":"STANDARD",open,recent,
            PeerLimits.exposure(open,recent,blocked));
    }

    Map<String,Object> checkpoint(UUID owner,UUID device,UUID nonce,UUID grant) {
        ledger.lock(owner);
        String state="CLOCK";
        if(grant!=null) {
            var rows=db.queryForList("""
                select coalesce(f.outcome,case when g.expires<=? then 'EXPIRED' else 'OPEN' end) state
                from peer_grants g left join peer_final f on f.grant_id=g.id
                where g.id=? and g.owner=? and g.device=?
                """,now(),grant,owner,device);
            state=rows.isEmpty()?"UNKNOWN":(String)rows.getFirst().get("state");
        }
        // A terminal result remains recoverable after retirement. A new clock anchor or
        // confirmation of spending power requires a currently trusted, owned device.
        if(!Set.of("CLOSED","SETTLED").contains(state)) {
            var devices=db.queryForList("""
                select revoked or expires<=? or exists(select from peer_quarantine q where q.device=d.id) disabled
                from peer_devices d where id=? and owner=?
                """,now(),device,owner);
            if(devices.isEmpty()) state="UNKNOWN";
            else if((boolean)devices.getFirst().get("disabled")) state="REVOKED";
            else checkTrust(device);
        }
        long t=now();
        var reply=new HashMap<String,Object>();
        reply.put("time",t);
        reply.put("status",state);
        reply.put("proof",issuer.sign(dev.offlinecbdc.protocol.PeerProof.checkpoint(device,nonce,t,grant,state)));
        if("CLOCK".equals(state)) {
            // Only issue for this authenticated owner's active device, never a caller-supplied number.
            db.queryForList("""
                select d.certificate,m.mobile from peer_devices d join mobile_profiles m on m.owner=d.owner
                where d.id=? and d.owner=?
                """,device,owner).forEach(row -> reply.put("mobileProof",issuer.sign(
                    mobileBody((String)row.get("certificate"),(String)row.get("mobile"),t))));
        }
        return reply;
    }

    // Explicit decision after the server has permanently stopped accepting this grant.
    UUID close(UUID owner,UUID grant) {
        ledger.lock(owner);
        var rows=db.queryForList("select * from peer_grants where id=? and owner=? for update",grant,owner);
        check(!rows.isEmpty(),"UNKNOWN_GRANT");
        var decision=db.queryForList("select * from peer_final where grant_id=?",grant);
        if(!decision.isEmpty()) {
            check("CLOSED".equals(decision.getFirst().get("outcome")),"ALREADY_SETTLED");
            return (UUID)decision.getFirst().get("journal");
        }
        check((long)rows.getFirst().get("expires")+3600<=now(),"REVIEW_WINDOW");
        check(!watch.frozen(owner),"RISK_HOLD");
        check(!db.queryForObject("""
            select exists(select from peer_events e left join peer_reviews r on r.event=e.id
            where e.owner=? and e.kind='DISPUTE' and e.reference=? and r.event is null)
            """,Boolean.class,owner,grant),"OPEN_DISPUTE");
        LabTelemetry.link(db);
        UUID journal=ledger.post(owner,"PEER_CLOSE",grant,"RESERVED","AVAILABLE",(long)rows.getFirst().get("paise"));
        watch.record(owner,"CLOSED",grant,false,null);
        return journal;
    }

    void dispute(UUID owner,UUID ref) {
        ledger.lock(owner);
        check(db.queryForObject("""
            select exists(select from peer_grants where owner=? and id=?
            union all select from peer_postings where purchase=? and (payer=? or receiver=?))
            """,Boolean.class,owner,ref,ref,owner,owner),"NOT_PARTICIPANT");
        if(!db.queryForObject("select exists(select from peer_events where kind='DISPUTE' and owner=? and reference=?)",
            Boolean.class,owner,ref)) watch.record(owner,"DISPUTE",ref,true,null);
    }

    void acknowledge(UUID owner,long event) {
        ledger.lock(owner);
        check(db.queryForObject("select exists(select from peer_events where owner=? and id=? and review)",
            Boolean.class,owner,event),"UNKNOWN_REVIEW");
        if(db.update("insert into peer_reviews(event,decision) values(?,'ACKNOWLEDGED') on conflict do nothing",event)==1)
            watch.record(owner,"ACKNOWLEDGED",db.queryForObject("select reference from peer_events where id=?",UUID.class,event),false,null);
    }
    Map<String,Object> operations(UUID owner) {
        ledger.lock(owner);
        return Map.of("policy",policy(owner),"strict",trust.strict(),
            "devices",db.queryForList("select id,assurance,revoked,expires from peer_devices where owner=? order by expires desc",owner),
            "holds",db.queryForList("""
                select id,device,paise,expires,expires<=? expired,expires+3600<=? closable
                from peer_open where owner=? order by expires
                """,now(),now(),owner),
            "timeline",db.queryForList("""
                select e.id,e.kind,e.reference,e.happened,e.duration_ms,e.review and r.event is null pending
                from peer_events e left join peer_reviews r on r.event=e.id where owner=?
                order by pending desc,e.id desc limit 80
                """,owner),
            "integrity",db.queryForMap("""
                with ids as (select journal from ledger_entries where owner=?)
                select count(*) journals,count(*) filter(where legs<>2 or net<>0 or smallest>=0) invalid
                from (select journal,count(*) legs,sum(delta) net,min(delta) smallest from ledger_entries
                      where journal in (select journal from ids) group by journal) t
                """,owner),
            "settlements",db.queryForList("""
                select purchase,id,paise,posted_at,(receiver=?) incoming from peer_postings where payer=? or receiver=?
                order by posted_at desc limit 30
                """,owner,owner,owner));
    }
}
