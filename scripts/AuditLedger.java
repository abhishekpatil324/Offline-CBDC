import java.sql.*;

// Local research check. Emits aggregate counts only, never individual account or device details.
public class AuditLedger {
    static long count(Connection db,String sql) throws SQLException {
        try (Statement s=db.createStatement(); ResultSet r=s.executeQuery(sql)) {
            r.next();
            return r.getLong(1);
        }
    }

    public static void main(String[] args) throws Exception {
        String url=System.getenv("RELAY_DB_URL");
        if (url==null || !url.matches("jdbc:postgresql://127\\.0\\.0\\.1:[0-9]+/[a-zA-Z0-9_]+"))
            throw new IllegalArgumentException("Supply a loopback PostgreSQL database");
        try (Connection db=DriverManager.getConnection(url,System.getenv("RELAY_DB_USER"),System.getenv("RELAY_DB_PASSWORD"))) {
            db.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            db.setReadOnly(true);
            db.setAutoCommit(false);
            long journals=count(db,"select count(distinct journal) from ledger_entries");
            long unbalanced=count(db,"""
                select count(*) from (select journal from ledger_entries group by journal
                   having count(*)<>2 or sum(delta)<>0 or min(delta)>=0) invalid
                """);
            long negative=count(db,"""
                select count(*) from (select owner,bucket from ledger_entries where bucket<>'ISSUER'
                    group by owner,bucket having sum(delta)<0) invalid
                """);
            long mobilePosts=count(db,"select count(*) from mobile_postings");
            long mobileErrors=count(db,"""
                select count(*) from mobile_postings p
                where not exists(select from ledger_entries e where e.journal=p.id and e.owner=p.payer
                    and e.bucket=p.source and e.delta=-p.paise)
                   or not exists(select from ledger_entries e where e.journal=p.id and e.owner=p.receiver
                    and e.bucket=p.destination and e.delta=p.paise)
                """);
            long walletErrors=count(db,"""
                select count(*) from (
                    select owner from (
                        select owner,delta as amount from ledger_entries where bucket='OFFLINE'
                        union all select receiver,-paise from mobile_postings where destination='OFFLINE'
                        union all select payer,paise from mobile_postings where source='OFFLINE'
                        union all select g.owner,g.paise from peer_grants g join mobile_profiles m on m.owner=g.owner
                    ) flows group by owner having sum(amount)<>0
                ) unmatched
                """);
            long posts=count(db,"select count(*) from peer_postings");
            long invalidHolds=count(db,"""
                select count(*) from peer_grants g
                join ledger_journals h on h.id=g.journal
                left join peer_postings p on p.grant_id=g.id
                left join ledger_journals r on r.owner=g.owner and r.reference=g.id and r.purpose='PEER_CHANGE'
                where h.source<>'AVAILABLE' or h.destination<>'RESERVED'
                   or coalesce(r.paise,0)<>case when p.id is null then 0 else g.paise-p.paise end
                   or (r.id is not null and (r.source<>'RESERVED' or r.destination<>'AVAILABLE'))
                """);
            long orphaned=count(db,"""
                select count(*) from ledger_journals j
                where (j.purpose='PEER_HOLD' and not exists(select from peer_grants g where g.journal=j.id))
                   or (j.purpose='PEER_CHANGE' and not exists(select from peer_postings p
                        where p.grant_id=j.reference and p.payer=j.owner))
                   or (j.purpose='PEER_CLOSE' and not exists(select from peer_final f
                        where f.grant_id=j.reference and f.journal=j.id and f.outcome='CLOSED'))
                """);
            // Reconstruct liabilities independently of the journal totals. A demo payment
            // consumes authorization at transmission but debits the reserve only on sync.
            long reserveErrors=count(db,"""
                select count(*) from (
                    select owner from (
                        select owner,delta amount from ledger_entries where bucket='RESERVED'
                        union all select owner,-paise from peer_open
                        union all select d.owner,-a.remaining from offline_authorizations a join devices d on d.id=a.device
                        union all select owner,-paise from payment_intents where state in ('TRANSMITTED','UNCERTAIN','ACKNOWLEDGED')
                    ) flows group by owner having sum(amount)<>0
                ) mismatched
                """);
            long wrongOwner=count(db,"""
                select count(*) from peer_postings p where
                not exists(select 1 from ledger_entries e where e.journal=p.id and e.owner=p.payer
                    and e.bucket='RESERVED' and e.delta=-p.paise)
                or not exists(select 1 from ledger_entries e where e.journal=p.id and e.owner=p.receiver
                    and e.bucket='AVAILABLE' and e.delta=p.paise)
                """);
            long terminalErrors=count(db,"""
                select count(*) from peer_grants g left join peer_final f on f.grant_id=g.id
                left join peer_postings p on p.grant_id=g.id
                left join ledger_journals j on j.owner=g.owner and j.reference=g.id and j.purpose='PEER_CLOSE'
                where (f.outcome is null and (p.id is not null or j.id is not null))
                   or (f.outcome='SETTLED' and (p.id is distinct from f.journal or j.id is not null))
                   or (f.outcome='CLOSED' and (j.id is distinct from f.journal or p.id is not null or j.paise<>g.paise))
                """);
            long crossMode=count(db,"""
                select count(*) from users u join ledger_accounts a on u.id=a.owner where u.mode<>'SIMULATION'
                """);
            long brokenSeals=count(db,"select count(*) from peer_broken_seals");
            long badDelivery=count(db,"""
                select count(*) from peer_final f left join peer_outbox o using(journal)
                left join peer_delivery d using(journal)
                where o.journal is null or (o.delivered is null)<>(d.journal is null)
                    or d.outcome<>f.outcome
                """);
            long pending=count(db,"select count(*) from peer_outbox where delivered is null");
            System.out.printf("Broken audit seals %d, inconsistent deliveries %d, pending deliveries %d%n",
                brokenSeals,badDelivery,pending);
            db.rollback();
            System.out.printf("Journals %d, peer transfers %d, unbalanced %d, negative balances %d, "+
                "incorrect hold releases %d, incorrect counterparties %d, terminal errors %d, cross-mode accounts %d%n",
                journals,posts,unbalanced,negative,invalidHolds,wrongOwner,terminalErrors,crossMode);
            System.out.printf("Orphaned peer journals %d, accounts with unmatched reserves %d%n",orphaned,reserveErrors);
            System.out.printf("Mobile postings %d, incorrect legs %d, unmatched offline wallets %d%n",
                mobilePosts,mobileErrors,walletErrors);
            if(unbalanced+negative+invalidHolds+wrongOwner+terminalErrors+crossMode+brokenSeals+badDelivery
                +orphaned+reserveErrors+mobileErrors+walletErrors!=0)
                throw new IllegalStateException("Ledger audit failed");
        }
    }
}
