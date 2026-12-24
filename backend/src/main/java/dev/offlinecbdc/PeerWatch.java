package dev.offlinecbdc;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Store only scoped identifiers and known codes. Never log signed frames or tokens. */
@Service
class PeerWatch {
    private final JdbcTemplate db;
    PeerWatch(JdbcTemplate db){ this.db=db; }

    void record(UUID owner,String kind,UUID reference,boolean review,Integer ms) {
        db.update("insert into peer_events(owner,kind,reference,review,duration_ms) values(?,?,?,?,?)",
            owner,kind,reference,review,ms);
    }
    @Transactional
    void denied(UUID owner,UUID ref,String code) {
        if(code==null || !code.matches("[A-Z_]{2,48}"))code="REJECTED";
        boolean risk=Set.of("GRANT_ALREADY_SPENT","CONFLICTING_EVIDENCE","GRANT_CLOSED","EXPIRED_GRANT",
            "ATTESTATION_REJECTED","DEVICE_DENIED","VELOCITY_LIMIT","RISK_HOLD").contains(code);
        // Aggregate repeated rejections so one retry loop cannot fill the timeline.
        db.update("""
            insert into peer_events(owner,kind,reference,review)
            select ?,?,?,? where not exists(select from peer_events where owner=? and kind=?
            and reference is not distinct from ? and happened>now()-interval '5 minutes')
            """,owner,code,ref,risk,owner,code,ref);
    }
    boolean frozen(UUID owner) {
        return Boolean.TRUE.equals(db.queryForObject("""
            select exists(select from peer_events e left join peer_reviews r on r.event=e.id
            where owner=? and e.review and r.event is null and kind in ('GRANT_ALREADY_SPENT','CONFLICTING_EVIDENCE','ATTESTATION_REJECTED'))
            """,Boolean.class,owner));
    }
}
