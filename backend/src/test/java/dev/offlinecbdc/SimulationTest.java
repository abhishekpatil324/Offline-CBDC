package dev.offlinecbdc;

import java.util.*;
import java.util.concurrent.*;
import static java.util.UUID.randomUUID;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static dev.offlinecbdc.Api.*;

@SpringBootTest(properties="relay.mode=SIMULATION")
@AutoConfigureMockMvc
class SimulationTest {
    @Autowired Simulation sim;
    @Autowired Accounts accounts;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc http;
    UUID owner,grant,device;
    Credentials c;

    @BeforeEach void setup() {
        c=new Credentials(randomUUID().toString().replace("-",""),randomUUID().toString());
        accounts.register(c);
        owner=db.queryForObject("select id from users where username=?",UUID.class,c.username());
        device=sim.enroll(owner,randomUUID());
        grant=sim.reserve(owner,new Reservation(randomUUID(),device,50000));
    }
    @Test void authentication() throws Exception {
        http.perform(get("/api/state")).andExpect(status().isUnauthorized());
        http.perform(post("/api/register").contentType("application/json").content("{}"))
            .andExpect(status().isBadRequest());
        assertThrows(IllegalArgumentException.class,()->accounts.login(new Credentials(c.username(),randomUUID().toString())));
        String token=accounts.login(c).get("token");
        http.perform(get("/api/checkout").header("Authorization","Bearer "+token)).andExpect(status().isNotFound());
        http.perform(get("/api/state").header("Authorization","Bearer "+token))
            .andExpect(status().isOk()).andExpect(jsonPath("$.reserved").value(50000));
        http.perform(post("/api/logout").header("Authorization","Bearer "+token)).andExpect(status().isOk());
        http.perform(get("/api/state").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
    }
    @Test void safetyAndExpiry() {
        var request=new Reservation(grant,device,50000);
        assertEquals(grant,sim.reserve(owner,request));
        assertThrows(IllegalArgumentException.class,()->sim.reserve(owner,new Reservation(randomUUID(),device,200000)));
        assertThrows(IllegalArgumentException.class,()->sim.pay(owner,new Payment(randomUUID(),grant,50001,Channel.QR)));
        db.update("update offline_authorizations set expires=now()-interval '1 minute' where id=?",grant);
        assertThrows(IllegalArgumentException.class,()->sim.pay(owner,new Payment(randomUUID(),grant,1,Channel.QR)));
    }
    @Test void lostAckAndConcurrentSettlement() throws Exception {
        UUID purchase=randomUUID();
        Payment payment=new Payment(purchase,grant,15000,Channel.BLE);
        UUID id=sim.pay(owner,payment);
        assertEquals(id,sim.pay(owner,new Payment(purchase,grant,15000,Channel.QR)));
        assertThrows(IllegalArgumentException.class,()->sim.pay(owner,new Payment(purchase,grant,14999,Channel.QR)));
        var sync=new Command(Operation.SYNC,Channel.QR);
        assertThrows(IllegalArgumentException.class,()->sim.command(owner,id,sync));
        assertEquals("UNCERTAIN",sim.command(owner,id,new Command(Operation.ACCEPT_LOSE_ACK,Channel.BLE)).get("state"));
        assertEquals(50000L,sim.state(owner).get("reserved"));
        assertEquals("ACKNOWLEDGED",sim.command(owner,id,new Command(Operation.RECOVER,Channel.QR)).get("state"));
        try(var pool=Executors.newFixedThreadPool(4)) {
            var gate=new CyclicBarrier(4);
            var jobs=new ArrayList<Future<Object>>();
            for(int i=0;i<4;i++) jobs.add(pool.submit(()->{
                gate.await(10,TimeUnit.SECONDS);
                return sim.command(owner,id,sync).get("state");
            }));
            for(var job:jobs) assertEquals("SETTLED",job.get(20,TimeUnit.SECONDS));
        }
        assertEquals(1,db.queryForObject("select count(*) from settlements where intent=?",Integer.class,id));
        assertEquals(15000L,sim.state(owner).get("merchant"));
        assertEquals(35000L,sim.state(owner).get("reserved"));
        for (int i=0;i<2;i++) sim.command(owner,id,new Command(Operation.REFUND,Channel.QR));
        assertEquals(0L,sim.state(owner).get("merchant"));
        assertEquals(465000L,sim.state(owner).get("available"));
        assertEquals(0,db.queryForObject("""
            select count(*) from (select journal from ledger_entries where owner=?
            group by journal having sum(delta)<>0 or count(*)<>2) bad
            """,Integer.class,owner));
        assertThrows(org.springframework.dao.DataAccessException.class,
            ()->db.update("delete from ledger_journals where owner=?",owner));
    }
    @Test void merchantCanSyncWithoutPayerAck() {
        UUID id=sim.pay(owner,new Payment(randomUUID(),grant,100,Channel.QR));
        sim.command(owner,id,new Command(Operation.ACCEPT_LOSE_ACK,Channel.QR));
        sim.command(owner,id,new Command(Operation.SYNC,Channel.BLE));
        assertEquals("SETTLED",sim.command(owner,id,new Command(Operation.RECOVER,Channel.BLE)).get("state"));
    }
}
