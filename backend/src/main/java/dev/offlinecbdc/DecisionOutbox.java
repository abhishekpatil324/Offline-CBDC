package dev.offlinecbdc;

import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Local reporting only. Delivery can never initiate or retry a transfer. */
@Service
@ConditionalOnProperty(name="relay.mode",havingValue="SIMULATION")
class DecisionOutbox {
    private final JdbcTemplate db;
    DecisionOutbox(JdbcTemplate db){this.db=db;}

    @Scheduled(fixedDelayString="${relay.outbox.delay:2000}",initialDelayString="${relay.outbox.delay:2000}")
    @Transactional
    public void deliver() {
        var traces=db.queryForList("""
            with batch as (
                select o.journal,f.outcome from peer_outbox o join peer_final f using(journal)
                where o.delivered is null order by o.created,o.journal limit 100
                for update of o skip locked
            ), receipts as (
                insert into peer_delivery(journal,outcome) select journal,outcome from batch
                on conflict(journal) do nothing returning journal
            )
            update peer_outbox o set delivered=clock_timestamp() from batch b
            where o.journal=b.journal and (exists(select from receipts r where r.journal=o.journal)
                or exists(select from peer_delivery d where d.journal=o.journal and d.outcome=b.outcome))
            returning o.trace_id
            """,String.class);
        if(!traces.isEmpty())TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                for(String trace:traces)if(trace!=null)
                    LoggerFactory.getLogger(DecisionOutbox.class).info("trace={} stage=local_delivery",trace);
            }
        });
    }
}
