package dev.offlinecbdc;

import jakarta.servlet.http.*;
import java.util.UUID;
import java.util.concurrent.atomic.LongAdder;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Low-cardinality simulation telemetry. Never put URLs, account data, or proofs in a metric or span. */
@RestController
@ConditionalOnProperty(name="relay.mode",havingValue="SIMULATION")
class LabTelemetry {
    private static final ThreadLocal<String> active=new ThreadLocal<>();
    private static final LongAdder requests=new LongAdder(), denied=new LongAdder(), nanos=new LongAdder();
    private final JdbcTemplate db;
    private final boolean enabled;
    LabTelemetry(JdbcTemplate db,@Value("${relay.metrics:false}") boolean enabled){
        this.db=db;
        this.enabled=enabled;
    }
    interface Scope extends AutoCloseable { @Override void close(); }
    static Scope start(HttpServletRequest request,HttpServletResponse response) {
        if(!request.getRequestURI().startsWith("/api/peer/"))return ()->{};
        String parent=request.getHeader("traceparent");
        String id=parent!=null && parent.matches("00-(?!0{32})[a-f0-9]{32}-(?!0{16})[a-f0-9]{16}-0[01]")?
            parent.substring(3,35):UUID.randomUUID().toString().replace("-","");
        String span=UUID.randomUUID().toString().replace("-","").substring(0,16);
        response.setHeader("traceparent","00-"+id+"-"+span+"-01");
        active.set(id);
        long start=System.nanoTime();
        return ()->{
            active.remove();
            long elapsed=System.nanoTime()-start;
            requests.increment();
            nanos.add(elapsed);
            if(response.getStatus()>=400)denied.increment();
            if("/api/peer/sync".equals(request.getRequestURI()))
                LoggerFactory.getLogger(LabTelemetry.class).info("trace={} span={} stage=sync status={} micros={}",
                    id,span,response.getStatus(),elapsed/1000);
        };
    }
    static void link(JdbcTemplate db) {
        if(active.get()!=null)db.queryForObject("select set_config('relay.trace_id',?,true)",String.class,active.get());
    }

    @GetMapping(value="/internal/metrics",produces="text/plain")
    ResponseEntity<String> metrics(HttpServletRequest req){
        if(!enabled || !"127.0.0.1".equals(req.getRemoteAddr()) || req.isSecure())return ResponseEntity.notFound().build();
        var counters=db.queryForMap("""
            select count(*) pending,coalesce(extract(epoch from clock_timestamp()-min(created)),0)::bigint oldest,
              (select count(*) from peer_delivery) delivered,
              (select count(*) from peer_quarantine) quarantined,
              (select count(*) from pg_stat_activity where datname=current_database() and wait_event_type='Lock') waiting
            from peer_outbox where delivered is null
            """);
        return ResponseEntity.ok("relay_peer_requests_total "+requests.sum()+"\n"+
            "relay_peer_rejections_total "+denied.sum()+"\n"+
            "relay_peer_seconds_total "+nanos.sum()/1e9+"\n"+
            "relay_outbox_pending "+counters.get("pending")+"\n"+
            "relay_outbox_oldest_seconds "+counters.get("oldest")+"\n"+
            "relay_decisions_delivered_total "+counters.get("delivered")+"\n"+
            "relay_quarantined_keys "+counters.get("quarantined")+"\n"+
            "relay_db_lock_waiters "+counters.get("waiting")+"\n");
    }
}
