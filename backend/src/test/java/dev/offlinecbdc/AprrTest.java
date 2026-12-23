package dev.offlinecbdc;

import org.junit.jupiter.api.Test;
import static dev.offlinecbdc.Aprr.*;
import static org.junit.jupiter.api.Assertions.*;

class AprrTest {
    Decision route(Prior prior,boolean online,int hours,int pending,boolean receipt,long amount) {
        return decide(new Evidence(prior,online,online,online,200,true,true,amount,
            45000,40000,36000,hours,pending,0,true,true,receipt),LOCAL);
    }
    @Test void unknownCannotFallBack() {
        for (boolean online : new boolean[]{true,false})
            assertEquals(Action.WAIT,route(Prior.ONLINE_UNKNOWN,online,0,0,true,100).action());
        assertEquals(Action.ONLINE,route(Prior.NEW,true,0,0,false,100).action());
        assertEquals(Action.OFFLINE,route(Prior.FINAL_FAILURE,false,0,0,false,100).action());
    }
    @Test void recoveryNeverCreatesAnotherPayment() {
        assertEquals(Action.RECOVER,route(Prior.OFFLINE_SENT,false,26,9,true,200).action());
        assertEquals(Action.WAIT,route(Prior.OFFLINE_SENT,false,26,9,false,200).action());
    }
    @Test void bounds() {
        assertEquals(36000,route(Prior.NEW,false,0,0,false,36000).limit());
        assertEquals(Action.DECLINE,route(Prior.NEW,false,0,0,false,36001).action());
        assertEquals(25000,route(Prior.NEW,false,12,0,false,30000).limit());
        assertEquals(Action.DECLINE,route(Prior.NEW,false,24,0,false,10).action());
        assertEquals(Action.DECLINE,route(Prior.NEW,false,0,8,false,10).action());
    }
}
