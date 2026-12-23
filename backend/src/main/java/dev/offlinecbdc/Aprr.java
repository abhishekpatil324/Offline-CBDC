package dev.offlinecbdc;

import static java.lang.Math.min;

public final class Aprr {
    public enum Prior { NEW, FINAL_FAILURE, ONLINE_UNKNOWN, OFFLINE_SENT, ACCEPTED, SETTLED }
    public enum Action { ONLINE, OFFLINE, RECOVER, AUTHENTICATE, WAIT, DECLINE }
    public record Evidence(Prior prior, boolean internet, boolean gateway, boolean stable,
            int latencyMs, boolean enrolled, boolean authenticated, long amount,
            long reserved, long allowance, long terminal, int offlineHours, int pending,
            int conflicts, boolean ble, boolean qr, boolean receipt) {}
    public record Decision(Action action, String reason, long limit) {}
    public record Policy(long perPayment, int ttlHours, int maxPending, int latencyMs) {
        public Policy {
            if (perPayment < 1 || ttlHours < 1 || maxPending < 1 || latencyMs < 1)
                throw new IllegalArgumentException("Invalid policy");
        }
    }
    public static final Policy LOCAL = new Policy(50000,24,8,1500);

    public static Decision decide(Evidence e, Policy p) {
        if (e.prior == Prior.ONLINE_UNKNOWN) return new Decision(Action.WAIT,"PROVIDER_UNRESOLVED",0);
        if (e.prior == Prior.SETTLED) return new Decision(Action.RECOVER,"READ_SETTLEMENT",0);
        if (e.prior == Prior.OFFLINE_SENT || e.prior == Prior.ACCEPTED)
            return e.receipt && (e.ble || e.qr || e.internet)
                ? new Decision(Action.RECOVER,"ORIGINAL_RECEIPT",0)
                : new Decision(Action.WAIT,"HOLD_RESERVATION",0);
        if (!e.enrolled || e.amount <= 0) return new Decision(Action.DECLINE,"INELIGIBLE",0);
        if (!e.authenticated) return new Decision(Action.AUTHENTICATE,"CONFIRM_PURCHASE",0);
        if (e.internet && e.gateway && e.stable && e.latencyMs >= 0 && e.latencyMs <= p.latencyMs)
            return new Decision(Action.ONLINE,"GATEWAY_READY",0);
        if (!e.ble && !e.qr) return new Decision(Action.DECLINE,"NO_CHANNEL",0);
        if (e.offlineHours < 0 || e.offlineHours >= p.ttlHours || e.conflicts != 0
                || e.pending < 0 || e.pending >= p.maxPending)
            return new Decision(Action.DECLINE,"RISK_HOLD",0);
        long cap = (e.offlineHours >= p.ttlHours / 2 || e.pending >= p.maxPending / 2)
                ? p.perPayment / 2 : p.perPayment;
        long limit = Math.max(0,min(min(e.reserved,e.allowance),min(e.terminal,cap)));
        return e.amount <= limit ? new Decision(Action.OFFLINE,e.ble ? "BLE" : "QR",limit)
                : new Decision(Action.DECLINE,"EXCEEDS_LIMIT",limit);
    }
}
