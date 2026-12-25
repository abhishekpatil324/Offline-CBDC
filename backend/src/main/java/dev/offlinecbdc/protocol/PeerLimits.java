package dev.offlinecbdc.protocol;

/** Limits in integer paise. A signed grant can only become more restrictive offline. */
public final class PeerLimits {
    private PeerLimits() {}
    public static final int MAX_OPEN=3;
    // Ordinal exposure indicator, not a probability of fraud.
    public static int exposure(int open,int recent,boolean blocked) {
        if(blocked || open<0 || open>=MAX_OPEN || recent<0 || recent>=6)return 100;
        return Math.min(99,Math.max(open*35,recent*17));
    }
    public static long reserve(int open,int recent,boolean blocked) {
        int score=exposure(open,recent,blocked);
        if(score==100)return 0;
        if(score>=68)return 10000;
        if(score>=34)return 25000;
        return PeerProof.CAP;
    }
    public static long spend(PeerProof.Grant grant,long time) {
        long age=time-grant.issued();
        if(age< -60 || time>=grant.expires() || age>=PeerProof.DAY) return 0;
        return Math.min(grant.limit(),age>=72000?10000:age>=43200?25000:PeerProof.CAP);
    }
}
