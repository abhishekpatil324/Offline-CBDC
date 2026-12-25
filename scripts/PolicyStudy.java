import dev.offlinecbdc.protocol.PeerLimits;
import dev.offlinecbdc.protocol.PeerProof;
import java.util.*;

// Exhaustive finite abstraction. Money is integer paise. Two disconnected recipients
// may both accept. A receipt can be lost locally, recovered, or delivered repeatedly.
public final class PolicyStudy {
    enum Phase { OPEN, EXPIRED, REVIEWED }
    record State(int accepted,int receipts,int known,int credits,boolean closed,Phase phase) {
        State accept(int bit){return new State(accepted|bit,receipts,known,credits,closed,phase);}
        State deliver(int bit){return new State(accepted,receipts|bit,known,credits,closed,phase);}
        State learn(int bit){return new State(accepted,receipts,known|bit,credits,closed,phase);}
        State award(int bit){return new State(accepted,receipts,known,credits|bit,closed,phase);}
        State next(Phase p){return new State(accepted,receipts,known,credits,closed,p);}
        State release(){return new State(accepted,receipts,known,credits,true,phase);}
    }
    static List<State> edges(State s,boolean allowSecond) {
        var successors=new ArrayList<State>();
        successors.add(s); // timeout, restart, replay or rejection with no new information
        for(int bit:new int[]{1,2}) {
            if(s.phase==Phase.OPEN)successors.add(s.accept(bit));
            if((s.accepted&bit)==0)continue;
            successors.add(s.deliver(bit));
            if(s.phase==Phase.OPEN && (s.credits==0 || allowSecond))successors.add(s.award(bit));
            if((s.credits&bit)!=0)successors.add(s.learn(bit)); // authenticated lookup, even after expiry
        }
        if(s.phase==Phase.OPEN)successors.add(s.next(Phase.EXPIRED));
        if(s.phase==Phase.EXPIRED)successors.add(s.next(Phase.REVIEWED));
        if(s.phase==Phase.REVIEWED && s.credits==0)successors.add(s.release());
        return successors;
    }
    static void verify(boolean faulty) {
        var initial=new State(0,0,0,0,false,Phase.OPEN);
        var seen=new HashSet<State>();
        var queue=new ArrayDeque<State>();
        queue.add(initial);
        int transitions=0;
        while(!queue.isEmpty()) {
            State s=queue.remove();
            if(!seen.add(s))continue;
            int decisions=Integer.bitCount(s.credits)+(s.closed?1:0);
            if(decisions>1)throw new AssertionError("multiple decisions");
            if((s.credits & ~s.accepted)!=0 || (s.known & ~s.credits)!=0 ||
               (s.receipts & ~s.accepted)!=0 || (s.closed && s.phase!=Phase.REVIEWED))
                throw new AssertionError("decision without evidence");
            var next=edges(s,faulty);
            if(s.credits!=0 && !next.contains(s.learn(s.credits)))throw new AssertionError("lost response");
            for(State n:next) {
                if(s.credits!=0 && (n.credits&s.credits)!=s.credits || s.closed && !n.closed)
                    throw new AssertionError("reversal");
                transitions++;
                queue.add(n);
            }
        }
        System.out.printf("Finite model: %d states, %d transitions including retries.%n",seen.size(),transitions);
    }
    public static void main(String[] args) {
        verify(false);
        try {verify(true);throw new IllegalStateException("negative control undetected");}
        catch(AssertionError expected) {
            if(!"multiple decisions".equals(expected.getMessage()))throw expected;
            System.out.println("Negative control detected competing winners.");
        }
        int scenarios=0;
        for(int open=0;open<=3;open++)for(int recent=0;recent<=6;recent++)for(boolean blocked:new boolean[]{false,true}){
            long cap=PeerLimits.reserve(open,recent,blocked);
            if(cap<0 || cap>50000 || cap<PeerLimits.reserve(open+1,recent,blocked)
                || cap<PeerLimits.reserve(open,recent+1,blocked) || (blocked && cap!=0))throw new AssertionError();
            scenarios++;
        }
        System.out.println("Reservation scenarios: "+scenarios);
        // Uniform grid of ages and amounts. Never present this as a real fraud distribution.
        for(int limit:new int[]{50000,25000,10000}){
            var grant=new PeerProof.Grant(new UUID(0,1),new UUID(0,2),limit,100,86500);
            int fixed=0,adaptive=0;
            long exposure=0;
            long prior=limit;
            for(int h=0;h<=24;h++){
                long cap=PeerLimits.spend(grant,100+3600L*h);
                if(cap>prior || cap<0 || h==24 && cap!=0)throw new AssertionError();
                prior=cap;
                exposure+=cap;
                for(int paise=100;paise<=50000;paise+=100){
                    if(h<24 && paise<=limit)fixed++;
                    if(paise<=cap)adaptive++;
                }
            }
            System.out.printf(Locale.ROOT,"Grant INR %d, fixed %d, adaptive %d, mean hourly cap INR %.2f%n",
                limit/100,fixed,adaptive,exposure/2400.0);
        }
    }
}
