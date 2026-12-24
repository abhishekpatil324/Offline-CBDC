import java.sql.*;
import java.nio.file.*;
import java.util.*;

/** Disposable cluster only. These fixtures exercise stores and constraints, not signatures or payment rails. */
public class LedgerDrill {
    static long scalar(Connection db,String query) throws SQLException {
        try(Statement s=db.createStatement(); ResultSet result=s.executeQuery(query)){
            if(!result.next()) throw new IllegalStateException("No result");
            return result.getLong(1);
        }
    }
    static void require(boolean ok) {
        if(!ok) throw new IllegalStateException("Drill invariant failed");
    }
    static void verify(Connection db,int count) throws SQLException {
        require(scalar(db,"select count(*) from peer_postings")==count);
        require(scalar(db,"select count(*) from peer_final where outcome='SETTLED'")==count);
        require(scalar(db,"select count(*) from peer_open")==0);
        require(scalar(db,"select count(*) from ledger_journals where purpose='INTERRUPTED'")==0);
        require(scalar(db,"select count(*) from ledger_journals where purpose='PEER_HOLD'")==count);
        require(scalar(db,"select count(*) from (select journal from ledger_entries group by journal having count(*)<>2 or sum(delta)<>0) t")==0);
        require(scalar(db,"select count(*) from (select owner,bucket from ledger_entries where bucket<>'ISSUER' group by owner,bucket having sum(delta)<0) t")==0);
        require(scalar(db,"select coalesce(sum(delta),0) from ledger_entries where bucket='RESERVED'")==0);
        require(scalar(db,"select coalesce(sum(delta),0) from ledger_entries where bucket='AVAILABLE'")==count*100L);
    }
    public static void main(String[] args)throws Exception {
        int count=Integer.parseInt(args[1]);
        require(count>=1000 && count<=100000 && count%1000==0);
        int port=Integer.parseInt(System.getenv("DRILL_PORT"));
        require(port>1024 && port!=15432 && port!=55432);
        try(Connection db=DriverManager.getConnection("jdbc:postgresql://127.0.0.1:"+port+"/postgres","drill",System.getenv("DRILL_PASS"));
            Statement s=db.createStatement()){
            try(ResultSet r=s.executeQuery("show data_directory")) {
                require(r.next() && Files.isSameFile(Path.of(r.getString(1)),Path.of(System.getenv("DRILL_DATA"))));
            }
            if(args[0].equals("verify")){
                db.setReadOnly(true);
                verify(db,count);
                System.out.println("Verified "+count+" settlements and no interrupted journal.");
                return;
            }
            require(args[0].equals("create"));
            require(scalar(db,"select count(*) from pg_tables where schemaname='public'")==0);
            try(var files=Files.list(Path.of("backend/src/main/resources/db/migration"))){
                for(var migration:files.filter(p->p.toString().endsWith(".sql")).sorted().toList())
                    s.execute(Files.readString(migration));
            }
            s.execute("""
                create temp table actors as select n,gen_random_uuid() id,gen_random_uuid() device from generate_series(0,1999)n;
                insert into users(id,username,password_hash) select id,'drill_'||n,'DISABLED' from actors;
                insert into ledger_accounts select id,b from actors cross join unnest(array['ISSUER','AVAILABLE','RESERVED']) b;
                insert into peer_devices(id,owner,public_key,certificate,expires)
                    select device,id,device::text,'FIXTURE',extract(epoch from now())::bigint+86400 from actors;
                """);
            s.execute("insert into ledger_journals select gen_random_uuid(),id,'ISSUE',id,'ISSUER','AVAILABLE',"+(count/1000*100)+" from actors where n<1000");
            s.execute("""
                create temp table batch as select a.id payer,a.device,b.id receiver,b.device dest,gen_random_uuid() grant_id,
                  gen_random_uuid() purchase,gen_random_uuid() journal from actors a join actors b on b.n=a.n+1000;
                """);
            db.setAutoCommit(false);
            var latencies=new ArrayList<Long>();
            long start=System.nanoTime();
            for(int i=0;i<count/1000;i++){
                long tick=System.nanoTime();
                s.execute("""
                    update batch set grant_id=gen_random_uuid(),purchase=gen_random_uuid(),journal=gen_random_uuid();
                    insert into ledger_journals select journal,payer,'PEER_HOLD',grant_id,'AVAILABLE','RESERVED',100 from batch;
                    insert into peer_grants(id,owner,device,paise,expires,token,journal)
                        select grant_id,payer,device,100,extract(epoch from now())::bigint+86400,grant_id::text,journal from batch;
                    insert into peer_postings(id,purchase,grant_id,payer,receiver,receiving_device,held,paise,request,payment,receipt)
                        select gen_random_uuid(),purchase,grant_id,payer,receiver,dest,100,100,'FIXTURE',purchase::text,'FIXTURE' from batch;
                    """);
                db.commit();
                latencies.add((System.nanoTime()-tick)/1000000);
            }
            double seconds=(System.nanoTime()-start)/1e9;
            Collections.sort(latencies);
            System.out.printf(Locale.ROOT,"Synthetic SQL rows %d in %.3fs, %.1f transfers/s, batch of 1000 p50 %d ms, p95 %d ms%n",
                count,seconds,count/seconds,latencies.get((latencies.size()-1)/2),latencies.get((int)Math.ceil(latencies.size()*.95)-1));
            try{
                s.execute("""
                    insert into peer_postings(id,purchase,grant_id,payer,receiver,receiving_device,held,paise,request,payment,receipt)
                    select gen_random_uuid(),purchase,grant_id,payer,receiver,dest,100,100,'FIXTURE',purchase::text,'FIXTURE' from batch
                    """);
                throw new IllegalStateException("Duplicate accepted");
            }catch(SQLException e){require("23505".equals(e.getSQLState()));db.rollback();}
            verify(db,count);
            db.commit();
            s.execute("insert into ledger_journals select gen_random_uuid(),id,'INTERRUPTED',id,'AVAILABLE','RESERVED',1 from actors where n=1000");
            require(scalar(db,"select count(*) from ledger_journals where purpose='INTERRUPTED'")==1);
            // Close a connection with an uncommitted write, then verify from a new process.
        }
    }
}
