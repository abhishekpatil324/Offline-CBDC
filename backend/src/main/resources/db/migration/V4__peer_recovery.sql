alter table peer_devices add column assurance text not null default 'LAB'
    check(assurance in ('LAB','TEE','STRONGBOX'));
create table peer_challenges (
    owner uuid not null references users, device uuid not null, nonce uuid not null unique,
    expires bigint not null, primary key(owner,device)
);
-- One terminal decision per allowance. Existing settled rows participate too.
create table peer_final (
    grant_id uuid primary key references peer_grants, outcome text not null check(outcome in ('SETTLED','CLOSED')),
    journal uuid not null unique, decided_at timestamptz not null default clock_timestamp()
);
insert into peer_final(grant_id,outcome,journal,decided_at)
    select grant_id,'SETTLED',id,posted_at from peer_postings;
create function peer_decision() returns trigger language plpgsql as $$
begin
    if tg_table_name='peer_postings' then
        insert into peer_final(grant_id,outcome,journal) values(new.grant_id,'SETTLED',new.id);
    elsif new.purpose='PEER_CLOSE' then
        if new.source<>'RESERVED' or new.destination<>'AVAILABLE' or not exists(
            select 1 from peer_grants where id=new.reference and owner=new.owner and paise=new.paise
              and expires+3600<=extract(epoch from clock_timestamp())
        ) then raise exception 'invalid closure'; end if;
        insert into peer_final(grant_id,outcome,journal) values(new.reference,'CLOSED',new.id);
    end if;
    return new;
end $$;
create trigger peer_commit after insert on peer_postings for each row execute function peer_decision();
create trigger peer_close after insert on ledger_journals for each row when(new.purpose='PEER_CLOSE') execute function peer_decision();
create trigger immutable_peer_final before update or delete on peer_final for each row execute function forbid_change();
create view peer_open as select g.* from peer_grants g
    where not exists (select from peer_final f where f.grant_id=g.id);
create index peer_grants_owner on peer_grants(owner,expires);

create table peer_events (
    id bigint generated always as identity primary key, owner uuid not null references users,
    kind text not null check(kind ~ '^[A-Z_]{2,48}$'), reference uuid,
    review boolean not null default false, duration_ms integer check(duration_ms>=0),
    happened timestamptz not null default clock_timestamp()
);
create index peer_events_owner on peer_events(owner,happened desc);
create index peer_events_reference on peer_events(owner,reference,kind);
create trigger immutable_peer_events before update or delete on peer_events for each row execute function forbid_change();
create table peer_reviews (
    event bigint primary key references peer_events, decided timestamptz not null default clock_timestamp(),
    decision text not null check(decision in ('ACKNOWLEDGED','CLOSED'))
);
create trigger immutable_peer_reviews before update or delete on peer_reviews for each row execute function forbid_change();
