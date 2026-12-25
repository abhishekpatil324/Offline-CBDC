package dev.offlinecbdc;

import static dev.offlinecbdc.MobileApi.*;
import java.text.Normalizer;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional
@ConditionalOnProperty(name="relay.mode",havingValue="SIMULATION")
class MobileWallet {
    private final JdbcTemplate db;
    private final Accounts accounts;
    private final Simulation ledger;
    private final PeerWatch watch;

    MobileWallet(JdbcTemplate db,Accounts accounts,Simulation ledger,PeerWatch watch) {
        this.db=db; this.accounts=accounts; this.ledger=ledger; this.watch=watch;
    }

    private static void check(boolean ok,String reason) {
        if(!ok) throw new IllegalArgumentException(reason);
    }

    static String number(String input) {
        check(input!=null && input.length()<=18,"INVALID_MOBILE");
        String normalized=input.strip().replace(" ","").replace("-","").replaceFirst("^\\+91","");
        check(normalized.matches("[6-9][0-9]{9}"),"INVALID_MOBILE");
        return normalized;
    }
    static String name(String input) {
        String value=Normalizer.normalize(input,Normalizer.Form.NFC).strip().replaceAll(" +"," ");
        check(value.codePointCount(0,value.length())<=80 && value.codePoints().filter(Character::isLetter).count()>=2
            && value.matches("\\p{L}[\\p{M}\\p{L}]*(?:[ .’'-]\\p{L}[\\p{M}\\p{L}]*)*"),"INVALID_NAME");
        return value;
    }
    static void password(String value,String mobile) {
        check(value.matches("[ -~]{12,64}") && !value.contains(mobile)
            && value.matches(".*[A-Za-z].*") && value.matches(".*[0-9].*"),"INVALID_PASSWORD");
    }
    Map<String,String> register(Registration input) {
        String mobile=number(input.mobile());
        String full=name(input.name());
        password(input.password(),mobile);
        // Never place a full name or mobile number in the public device certificate.
        String alias="m_"+UUID.randomUUID().toString().replace("-","");
        var id=accounts.create(new Api.Credentials(alias,input.password()));
        check(db.update("insert into mobile_profiles(owner,mobile,full_name) values(?,?,?) on conflict(mobile) do nothing",
            id,mobile,full)==1,"MOBILE_TAKEN");
        db.update("insert into ledger_accounts(owner,bucket) values(?,'OFFLINE')",id);
        return session(id,alias);
    }
    Map<String,String> login(Login input) {
        String mobile=number(input.mobile());
        check(input.password().matches("[ -~]{12,64}"),"BAD_LOGIN");
        var users=db.queryForList("""
            select u.id,u.username,u.password_hash from users u join mobile_profiles m on m.owner=u.id
            where u.mode='SIMULATION' and m.mobile=?
            """,mobile);
        UUID id=accounts.authenticate(users,input.password());
        return session(id,(String)users.getFirst().get("username"));
    }
    private Map<String,String> session(UUID id,String alias) {
        return Map.of("token",accounts.session(id).get("token"),"alias",alias);
    }

    private void member(UUID owner) {
        check(ledger.mobile(owner),"MOBILE_ACCOUNT_REQUIRED");
    }
    private Map<String,Object> lookup(UUID owner,String input) {
        var results=db.queryForList("select owner,full_name from mobile_profiles where mobile=?",number(input));
        check(!results.isEmpty(),"MOBILE_NOT_REGISTERED");
        var target=results.getFirst();
        check(!owner.equals(target.get("owner")),"SELF_TRANSFER");
        return target;
    }
    Map<String,String> recipient(UUID owner,String input) {
        member(owner);
        var target=lookup(owner,input);
        check(db.queryForObject("select exists(select from sessions where owner=? and expires>clock_timestamp())",
            Boolean.class,target.get("owner")),"RECIPIENT_SIGNED_OUT");
        return Map.of("name",(String)target.get("full_name"));
    }

    record Receipt(UUID journal,UUID purchase,long paise) {}
    Receipt transfer(UUID owner,String tokenHash,Transfer input) {
        member(owner);
        boolean send=input.action()==Action.SEND;
        check(input.paise()>0 && input.paise()<=99999999 && input.source()!=null,"INVALID_INPUT");
        if(!send) check(input.mobile()==null && ((input.action()==Action.LOAD && input.source()==Source.AVAILABLE)
            || (input.action()==Action.RETURN && input.source()==Source.OFFLINE)),"INVALID_INPUT");
        UUID to=send?(UUID)lookup(owner,input.mobile()).get("owner"):owner;
        String from=input.source().name();
        String destination=input.action()==Action.LOAD?"OFFLINE":"AVAILABLE";

        // Same owner lock order as signed peer settlement. Recheck the exact bearer
        // after waiting and hold the selected sessions through the write.
        db.queryForList("select id from users where id in (?,?) order by id for update",owner,to);
        check(!db.queryForList("""
            select owner from sessions where owner=? and token_hash=? and expires>clock_timestamp() for share
            """,owner,tokenHash).isEmpty(),"BAD_LOGIN");
        var prior=db.queryForList("select * from mobile_postings where payer=? and purchase=?",owner,input.purchase());
        if(!prior.isEmpty()) {
            var row=prior.getFirst();
            check(to.equals(row.get("receiver")) && from.equals(row.get("source"))
                && destination.equals(row.get("destination")) && row.get("paise").equals(input.paise()),"KEY_REUSED");
            return new Receipt((UUID)row.get("id"),input.purchase(),input.paise());
        }
        check(!watch.frozen(owner),"RISK_HOLD");
        check(ledger.balance(owner,from)>=input.paise(),"INSUFFICIENT_FUNDS");
        if(input.action()==Action.LOAD) {
            check(ledger.balance(owner,"OFFLINE")+ledger.balance(owner,"RESERVED")+input.paise()<=200000,"RESERVE_CAP");
        }
        if(send) check(!db.queryForList("""
            select owner from sessions where owner=? and expires>clock_timestamp()
            order by expires desc,token_hash limit 1 for share
            """,to).isEmpty(),"RECIPIENT_SIGNED_OUT");
        var id=UUID.randomUUID();
        db.update("""
            insert into mobile_postings(id,purchase,payer,receiver,source,destination,paise) values(?,?,?,?,?,?,?)
            """,id,input.purchase(),owner,to,from,destination,input.paise());
        return new Receipt(id,input.purchase(),input.paise());
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    Map<String,Object> state(UUID owner) {
        member(owner);
        var profile=db.queryForMap("select full_name,mobile from mobile_profiles where owner=?",owner);
        var entries=db.queryForList("""
            select p.id,p.purchase,p.paise,p.posted_at,p.source,p.destination,
              case when p.payer=p.receiver then case when p.source='OFFLINE' then 'RETURN' else 'LOAD' end
                   when p.payer=? then 'SENT' else 'RECEIVED' end kind,
              m.full_name, right(m.mobile,4) digits
            from mobile_postings p join mobile_profiles m on m.owner=case when p.payer=? then p.receiver else p.payer end
            where p.payer=? or p.receiver=?
            order by p.posted_at desc,p.id desc limit 100
            """,owner,owner,owner,owner);
        return Map.of("name",profile.get("full_name"),"mobile",profile.get("mobile"),"available",ledger.balance(owner,"AVAILABLE"),
            "offline",ledger.balance(owner,"OFFLINE"),"reserved",ledger.balance(owner,"RESERVED"),"entries",entries);
    }
}
