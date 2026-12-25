-- Check the final transaction state. The service writes a hold before its grant,
-- and a settlement before its change. An incomplete sequence must never commit.
create function reserve_journal_valid(j ledger_journals) returns boolean
language sql stable strict as $$
    select case j.purpose
        when 'PEER_HOLD' then j.source='AVAILABLE' and j.destination='RESERVED' and exists(
            select from peer_grants g where g.journal=j.id
        )
        when 'PEER_CHANGE' then j.source='RESERVED' and j.destination='AVAILABLE' and exists(
            select from peer_postings p where p.grant_id=j.reference and p.payer=j.owner
                and j.paise=p.held-p.paise
        )
        when 'PEER_CLOSE' then j.source='RESERVED' and j.destination='AVAILABLE' and exists(
            select from peer_final f join peer_grants g on g.id=f.grant_id
            where f.grant_id=j.reference and f.outcome='CLOSED' and f.journal=j.id
              and g.owner=j.owner and g.paise=j.paise
        )
        when 'RESERVE' then j.source='AVAILABLE' and j.destination='RESERVED' and exists(
            select from offline_authorizations a join devices d on d.id=a.device
            where a.id=j.reference and d.owner=j.owner and a.paise=j.paise
        )
        when 'SETTLE' then j.source='RESERVED' and j.destination='MERCHANT' and exists(
            select from settlements s join payment_intents i on i.id=s.intent
            where s.journal=j.id and i.id=j.reference and i.owner=j.owner and i.paise=j.paise
        )
        else j.source<>'RESERVED' and j.destination<>'RESERVED'
    end
$$;

-- Check the other direction as well. The primary key of peer_final and the
-- unique (owner,purpose,reference) journal key bound each result to one grant.
create function peer_decision_valid(f peer_final) returns boolean
language sql stable strict as $$
    select case f.outcome
        when 'SETTLED' then exists(
            select from peer_postings p
            left join ledger_journals j on j.owner=p.payer and j.reference=p.grant_id and j.purpose='PEER_CHANGE'
            where p.id=f.journal and p.grant_id=f.grant_id and p.held-p.paise=coalesce(j.paise,0)
        )
        when 'CLOSED' then exists(
            select from ledger_journals j where j.id=f.journal and j.reference=f.grant_id and j.purpose='PEER_CLOSE'
        )
        else false
    end
$$;

-- Fail the upgrade on inconsistent history. Never repair a posted row in place.
lock table ledger_journals,peer_grants,peer_postings,peer_final in share row exclusive mode;
do $$
begin
    if exists(select from ledger_journals j where not reserve_journal_valid(j))
       or exists(select from peer_final f where not peer_decision_valid(f))
       or exists(select from peer_postings p where not exists(
            select from peer_final f where f.grant_id=p.grant_id and f.journal=p.id and f.outcome='SETTLED'
       )) then
        raise exception 'historical reserve mismatch' using errcode='23514';
    end if;
end $$;

create function check_reserve_journal() returns trigger language plpgsql as $$
begin
    if not reserve_journal_valid(new) then
        raise exception 'reserve journal mismatch' using errcode='23514';
    end if;
    return null;
end $$;
create constraint trigger enforce_reserve_journal after insert on ledger_journals
    deferrable initially deferred for each row
    when (new.source='RESERVED' or new.destination='RESERVED'
        or new.purpose in ('PEER_HOLD','PEER_CHANGE','PEER_CLOSE','RESERVE','SETTLE'))
    execute function check_reserve_journal();

create function check_peer_decision() returns trigger language plpgsql as $$
begin
    if not peer_decision_valid(new) then
        raise exception 'incomplete peer decision' using errcode='23514';
    end if;
    return null;
end $$;
create constraint trigger enforce_peer_decision after insert on peer_final
    deferrable initially deferred for each row execute function check_peer_decision();
