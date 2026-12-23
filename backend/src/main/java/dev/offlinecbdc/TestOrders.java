package dev.offlinecbdc;

import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class TestOrders {
    enum State { CREATING, READY, ATTEMPTED, FAILED, AUTHORIZED, CAPTURED, REFUND_PENDING, REFUND_FAILED, REFUNDED, REVIEW }
    record Order(UUID receipt,UUID purchase,long paise,String orderId,String paymentId,String refundId,
                 State state,int version,Instant createdAt) {}
    record Claim(Order order,boolean created) {}
    record Owner(UUID owner,UUID purchase) {}
    private final JdbcTemplate db;
    private final RowMapper<Order> row=(r,i) -> new Order(r.getObject("receipt",UUID.class),
        r.getObject("purchase",UUID.class),r.getLong("paise"),r.getString("order_id"),
        r.getString("payment_id"),r.getString("refund_id"),State.valueOf(r.getString("state")),
        r.getInt("version"),r.getTimestamp("created_at").toInstant());

    TestOrders(JdbcTemplate db) { this.db=db; }

    List<Order> list(UUID owner) {
        return db.query("select * from test_orders where owner=? order by created_at desc",row,owner);
    }

    Order get(UUID owner,UUID purchase) {
        return db.query("select * from test_orders where owner=? and purchase=?",row,owner,purchase)
            .stream().findFirst().orElseThrow(() -> new IllegalArgumentException("UNKNOWN_PURCHASE"));
    }

    Optional<Owner> find(String order,String payment) {
        return db.query("select owner,purchase from test_orders where order_id=? or payment_id=?",
            (rs,i) -> new Owner(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class)),order,payment)
            .stream().findFirst();
    }

    // The claim commits before any remote request. Only the inserting caller can POST /orders.
    @Transactional
    Claim claim(UUID owner,UUID purchase,long paise) {
        boolean created=db.update("""
            insert into test_orders(receipt,owner,purchase,paise) values(?,?,?,?)
            on conflict(owner,purchase) do nothing
            """,UUID.randomUUID(),owner,purchase,paise)==1;
        Order order=get(owner,purchase);
        if (order.paise()!=paise) throw new IllegalArgumentException("KEY_REUSED");
        if (created) audit(order);
        return new Claim(order,created);
    }

    @Transactional
    Order transition(Order old,State state,String order,String payment,String refund) {
        if (old.state()==state && Objects.equals(payment,old.paymentId()) && Objects.equals(refund,old.refundId()))
            return db.queryForObject("select * from test_orders where receipt=?",row,old.receipt());
        // A delayed network result may never replace newer evidence.
        Order updated=db.query("""
            update test_orders set version=version+1,state=?,order_id=?,payment_id=?,refund_id=?
            where receipt=? and version=? returning *
            """,row,state.name(),order,payment,refund,old.receipt(),old.version())
            .stream().findFirst().orElseThrow(() -> new IllegalArgumentException("REFRESH_REQUIRED"));
        audit(updated);
        return updated;
    }

    private void audit(Order order) {
        db.update("insert into test_events(receipt,version,state) values(?,?,?)",
            order.receipt(),order.version(),order.state().name());
    }

    List<Map<String,Object>> history(UUID owner,UUID purchase) {
        return db.queryForList("""
            select state,recorded_at from test_events where receipt=? order by version
            """,get(owner,purchase).receipt());
    }

    boolean seen(String id,String hash) {
        var prior=db.queryForList("select body_hash from test_webhooks where event_id=?",String.class,id);
        if (prior.isEmpty()) return false;
        if (!hash.equals(prior.getFirst())) throw new IllegalArgumentException("EVENT_ID_REUSED");
        return true;
    }

    void complete(String id,String hash) {
        if (db.update("insert into test_webhooks(event_id,body_hash) values(?,?) on conflict do nothing",id,hash)==0)
            seen(id,hash);
    }
}
