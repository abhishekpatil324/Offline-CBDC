-- A durable, local delivery obligation for each committed terminal decision.
create table peer_outbox (
    journal uuid primary key references peer_final(journal),
    created timestamptz not null default clock_timestamp(),
    trace_id text default nullif(current_setting('relay.trace_id',true),'') check(trace_id ~ '^[0-9a-f]{32}$'),
    delivered timestamptz
);
create index peer_outbox_ready on peer_outbox(created,journal) where delivered is null;
create table peer_delivery (
    journal uuid primary key references peer_final(journal),
    outcome text not null check(outcome in ('SETTLED','CLOSED')),
    processed timestamptz not null default clock_timestamp()
);
create trigger immutable_peer_delivery before update or delete on peer_delivery
    for each row execute function forbid_change();
create function queue_peer_decision() returns trigger language plpgsql as $$
begin
    insert into peer_outbox(journal) values(new.journal);
    return new;
end $$;
create trigger queue_final after insert on peer_final for each row execute function queue_peer_decision();
insert into peer_outbox(journal) select journal from peer_final;

create index peer_hold_velocity on ledger_journals(owner,posted_at desc) where purpose='PEER_HOLD';
create index active_device_keys on peer_devices(owner,expires) where not revoked;
create index pending_security_events on peer_events(owner,kind,id) where review;
create index owner_sessions on sessions(owner);
create index owner_timeline on peer_events(owner,id desc);
