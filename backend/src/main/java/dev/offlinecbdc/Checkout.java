package dev.offlinecbdc;

import tools.jackson.databind.*;
import tools.jackson.core.JacksonException;
import java.time.LocalDate;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import dev.offlinecbdc.TestOrders.*;
import static dev.offlinecbdc.TestOrders.State.*;

@Service
@ConditionalOnProperty(name="relay.mode",havingValue="RAZORPAY_TEST")
class Checkout {
    private final TestOrders orders;
    private final Razorpay provider;
    private final ObjectMapper mapper;

    Checkout(TestOrders orders,Razorpay provider,ObjectMapper mapper) {
        this.orders=orders;
        this.provider=provider;
        this.mapper=mapper;
    }

    private static void check(boolean ok) {
        if (!ok) throw new IllegalArgumentException("PROVIDER_MISMATCH");
    }
    private static boolean amount(JsonNode entity,long paise) {
        JsonNode n=entity.path("amount");
        return n.isIntegralNumber() && n.canConvertToLong() && n.longValue()==paise
            && "INR".equals(entity.path("currency").asString());
    }

    Order create(UUID owner,UUID purchase,long paise) {
        Claim claim=orders.claim(owner,purchase,paise);
        if (!claim.created()) return claim.order();
        Order o=claim.order();
        return bind(o,provider.create(o.receipt(),o.paise()));
    }

    private Order bind(Order o,JsonNode remote) {
        String id=remote.path("id").asString("");
        check(id.matches("order_[a-zA-Z0-9]+") && amount(remote,o.paise()) &&
            o.receipt().toString().equals(remote.path("receipt").asString()) &&
            !remote.path("partial_payment").asBoolean(false));
        State next="created".equals(remote.path("status").asString()) ? READY : ATTEMPTED;
        return orders.transition(o,next,id,null,null);
    }

    Order verify(UUID owner,UUID purchase,String payment,String signature) {
        Order o=orders.get(owner,purchase);
        check(o.orderId()!=null);
        provider.verifyCallback(o.orderId(),payment,signature);
        JsonNode remote=provider.payment(payment);
        check(payment.equals(remote.path("id").asString()));
        validatePayment(o,remote);
        // The payment endpoint may lead the order history. Keep both sources of evidence.
        return refresh(owner,purchase,remote);
    }

    private void validatePayment(Order o,JsonNode p) {
        check(p.path("id").asString("").matches("pay_[a-zA-Z0-9]+") &&
            o.orderId().equals(p.path("order_id").asString()) && amount(p,o.paise()));
    }

    Order refresh(UUID owner,UUID purchase) {
        return refresh(owner,purchase,null);
    }

    private Order refresh(UUID owner,UUID purchase,JsonNode verified) {
        Order o=orders.get(owner,purchase);
        if (o.orderId()==null) {
            var results=provider.byReceipt(o.receipt());
            if (results.isEmpty()) return o;
            check(results.size()==1);
            o=bind(o,results.get(0));
        }
        if (o.state()==REFUNDED || o.state()==REVIEW) return o;
        if (o.state()==REFUND_PENDING || o.state()==REFUND_FAILED) return refreshRefund(o);
        State best=READY;
        String paid=null;
        List<JsonNode> evidence=new ArrayList<>();
        if (verified!=null) evidence.add(verified);
        provider.payments(o.orderId()).forEach(evidence::add);
        for (JsonNode p:evidence) {
            validatePayment(o,p);
            String id=p.get("id").asString();
            switch (p.path("status").asString()) {
                case "captured","refunded" -> {
                    check(p.path("captured").asBoolean(false));
                    if (paid!=null && !paid.equals(id))
                        return orders.transition(o,REVIEW,o.orderId(),o.paymentId(),null);
                    paid=id;
                    if (best!=REFUND_PENDING) best=CAPTURED;
                    if ("refunded".equals(p.path("status").asString()) || p.path("amount_refunded").asLong()>0)
                        best=REFUND_PENDING;
                }
                case "authorized" -> { if (paid==null) best=AUTHORIZED; }
                case "created" -> { if (best==READY || best==FAILED) best=ATTEMPTED; }
                case "failed" -> { if (best==READY) best=FAILED; }
                default -> throw new IllegalArgumentException("UNKNOWN_PAYMENT_STATE");
            }
        }
        if (o.paymentId()!=null && !o.paymentId().equals(paid)) {
            if (paid==null) return o;
            return orders.transition(o,REVIEW,o.orderId(),o.paymentId(),null);
        }
        if (best==READY || (o.state()==AUTHORIZED && paid==null)) return o;
        Order updated=orders.transition(o,best,o.orderId(),paid,null);
        return best==REFUND_PENDING ? refreshRefund(updated) : updated;
    }

    Order refund(UUID owner,UUID purchase) {
        Order o=orders.get(owner,purchase);
        if (o.state()==REFUNDED || o.state()==REFUND_FAILED || o.refundId()!=null) return o;
        if (o.state()==CAPTURED) o=orders.transition(o,REFUND_PENDING,o.orderId(),o.paymentId(),null);
        else if (o.state()!=REFUND_PENDING) throw new IllegalArgumentException("NOT_CAPTURED");
        else {
            // The first response could have been lost. Check before replaying the identical request.
            var found=refreshRefund(o);
            if (found.refundId()!=null || found.state()!=REFUND_PENDING) return found;
        }
        return applyRefund(o,provider.refund(o.paymentId(),o.receipt(),o.paise()));
    }

    private Order refreshRefund(Order o) {
        var matches=provider.refunds(o.paymentId());
        if (matches.isEmpty()) return o;
        if (matches.size()!=1 || !amount(matches.get(0),o.paise()))
            return orders.transition(o,REVIEW,o.orderId(),o.paymentId(),o.refundId());
        return applyRefund(o,matches.get(0));
    }

    private Order applyRefund(Order o,JsonNode r) {
        String id=r.path("id").asString("");
        check(id.matches("rfnd_[a-zA-Z0-9]+") && amount(r,o.paise()) &&
            o.paymentId().equals(r.path("payment_id").asString()) && (o.refundId()==null || id.equals(o.refundId())));
        State state=switch (r.path("status").asString()) {
            case "processed" -> REFUNDED;
            case "failed" -> REFUND_FAILED;
            case "pending" -> REFUND_PENDING;
            default -> throw new IllegalArgumentException("UNKNOWN_REFUND_STATE");
        };
        if (o.state()==REFUND_FAILED && state==REFUND_PENDING) return o;
        return orders.transition(o,state,o.orderId(),o.paymentId(),id);
    }

    void webhook(String eventId,String signature,byte[] raw) {
        provider.verifyWebhook(raw,signature);
        if (eventId==null || !eventId.matches("[A-Za-z0-9_-]{1,128}")) throw new IllegalArgumentException("INVALID_EVENT");
        String hash=Security.digest(Base64.getEncoder().encodeToString(raw));
        if (orders.seen(eventId,hash)) return;
        JsonNode root;
        try { root=mapper.readTree(raw); }
        catch (JacksonException e) { throw new IllegalArgumentException("INVALID_EVENT"); }
        JsonNode payload=root.path("payload");
        String order=payload.path("payment").path("entity").path("order_id").asString(null);
        if (order==null) order=payload.path("order").path("entity").path("id").asString(null);
        String payment=payload.path("refund").path("entity").path("payment_id").asString(null);
        if (order==null && payment==null) throw new IllegalArgumentException("INVALID_EVENT");
        // Signed payloads are wake-ups only. Fetch current evidence before marking delivery complete.
        orders.find(order,payment).ifPresent(o -> refresh(o.owner(),o.purchase()));
        orders.complete(eventId,hash);
    }

    record Match(String status,String settlementId,Long netPaise) {}
    Match reconcile(UUID owner,UUID purchase,LocalDate day) {
        Order o=orders.get(owner,purchase);
        if (o.paymentId()==null) throw new IllegalArgumentException("NOT_CAPTURED");
        // Only expose the selected payment. Never return the provider's merchant-wide report.
        for (int skip=0;skip<1000;skip+=100) {
            var rows=provider.report(day,skip);
            for (JsonNode row:rows) {
                if (!"payment".equals(row.path("type").asString()) ||
                    !o.paymentId().equals(row.path("entity_id").asString())) continue;
                if (!amount(row,o.paise())) return new Match("MISMATCH",null,null);
                if (!row.path("settled").asBoolean() || row.path("on_hold").asBoolean())
                    return new Match("UNSETTLED",null,null);
                String id=row.path("settlement_id").asString("");
                JsonNode credit=row.path("credit");
                check(id.matches("setl_[a-zA-Z0-9]+") && credit.isIntegralNumber() && credit.canConvertToLong()
                    && credit.longValue()>=0 && credit.longValue()<=o.paise());
                return new Match("MATCHED",id,credit.longValue());
            }
            if (rows.size()<100) return new Match("NO_MATCH",null,null);
        }
        return new Match("INCOMPLETE",null,null);
    }
}
