-- Only lab accounts can own a mobile profile. The alias on signed frames stays opaque.
create table mobile_profiles (
    owner uuid primary key,
    mode text not null default 'SIMULATION' check(mode='SIMULATION'),
    mobile text not null unique check(mobile ~ '^[6-9][0-9]{9}$'),
    full_name text not null check(char_length(full_name) between 2 and 80),
    foreign key(mode,owner) references users(mode,id)
);
create trigger immutable_mobile_profile before update or delete on mobile_profiles
    for each row execute function forbid_change();

alter table ledger_accounts drop constraint ledger_accounts_bucket_check;
alter table ledger_accounts add constraint ledger_accounts_bucket_check
    check(bucket in ('ISSUER','AVAILABLE','RESERVED','MERCHANT','DISPUTED','OFFLINE'));

-- One immutable record supplies both legs for transfers and wallet loads.
create table mobile_postings (
    id uuid primary key, purchase uuid not null, payer uuid not null references mobile_profiles,
    receiver uuid not null references mobile_profiles, source text not null, destination text not null,
    paise bigint not null check(paise between 1 and 99999999), posted_at timestamptz not null default clock_timestamp(),
    unique(payer,purchase),
    foreign key(payer,source) references ledger_accounts(owner,bucket),
    foreign key(receiver,destination) references ledger_accounts(owner,bucket),
    check(source in ('AVAILABLE','OFFLINE') and destination in ('AVAILABLE','OFFLINE')),
    check((payer=receiver and source<>destination) or (payer<>receiver and destination='AVAILABLE'))
);
create index mobile_sent on mobile_postings(payer,posted_at desc);
create index mobile_received on mobile_postings(receiver,posted_at desc);
create trigger immutable_mobile_posting before update or delete on mobile_postings
    for each row execute function forbid_change();

create or replace view ledger_entries as
 select id journal,owner,source bucket,-paise delta from ledger_journals
 union all select id,owner,destination,paise from ledger_journals
 union all select id,payer,'RESERVED',-paise from peer_postings
 union all select id,receiver,'AVAILABLE',paise from peer_postings
 union all select id,payer,source,-paise from mobile_postings
 union all select id,receiver,destination,paise from mobile_postings;

-- Loading a signed phone allowance must consume exactly the same amount from the
-- funded wallet. Both journals and the grant commit together or all roll back.
create function check_mobile_grant() returns trigger language plpgsql as $$
begin
    if new.purpose='OFFLINE_GRANT' then
        if new.source<>'OFFLINE' or new.destination<>'AVAILABLE' or not exists(
            select from peer_grants g join mobile_profiles m on m.owner=g.owner
            where g.owner=new.owner and g.id=new.reference and g.paise=new.paise
        ) then raise exception 'invalid wallet draw' using errcode='23514'; end if;
    elsif new.source='OFFLINE' or new.destination='OFFLINE' then
        raise exception 'unsupported wallet journal' using errcode='23514';
    elsif new.purpose='PEER_HOLD' and exists(select from mobile_profiles where owner=new.owner)
        and not exists(select from ledger_journals j where j.owner=new.owner and j.purpose='OFFLINE_GRANT'
                       and j.reference=new.reference and j.paise=new.paise)
    then raise exception 'missing wallet draw' using errcode='23514';
    end if;
    return null;
end $$;
create constraint trigger enforce_mobile_grant after insert on ledger_journals
    deferrable initially deferred for each row
    when (new.source='OFFLINE' or new.destination='OFFLINE' or new.purpose in ('PEER_HOLD','OFFLINE_GRANT'))
    execute function check_mobile_grant();
