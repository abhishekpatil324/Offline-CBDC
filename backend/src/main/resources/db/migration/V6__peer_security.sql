-- Each account has its own append order. Concurrent inserts need not allocate event IDs
-- in commit order. Serialize only the chain head, never rewrite a historical event.
create table peer_seals (
    event bigint primary key references peer_events,
    owner uuid not null references users,
    position bigint not null check(position>0),
    previous bytea not null check(octet_length(previous)=32),
    seal bytea not null check(octet_length(seal)=32),
    unique(owner,position)
);
create trigger immutable_peer_seals before update or delete on peer_seals
    for each row execute function forbid_change();

create function peer_hash(previous bytea,e peer_events) returns bytea
language sql immutable strict as $$
    select sha256(previous || convert_to(jsonb_build_array(
        'relay.audit.v1',e.id,e.owner,e.kind,e.reference,e.review,e.duration_ms,
        (extract(epoch from e.happened)*1000000)::bigint
    )::text,'UTF8'))
$$;

create function seal_event(e peer_events) returns void language plpgsql as $$
declare
    prior bytea;
    n bigint;
begin
    perform 1 from users where id=e.owner for no key update;
    select position,seal into n,prior from peer_seals where owner=e.owner order by position desc limit 1;
    prior=coalesce(prior,decode(repeat('00',32),'hex'));
    insert into peer_seals values(e.id,e.owner,coalesce(n,0)+1,prior,peer_hash(prior,e));
end $$;

lock table peer_events in share row exclusive mode;
do $$
declare e peer_events;
begin
    for e in select * from peer_events order by owner,id loop
        perform seal_event(e);
    end loop;
end $$;
create function seal_new_event() returns trigger language plpgsql as $$
begin
    perform seal_event(new);
    return new;
end $$;
create trigger seal_peer_event after insert on peer_events for each row execute function seal_new_event();

create view peer_broken_seals as
    with chain as (
        select s.*,row_number() over w as ordinal,
            lag(seal,1,decode(repeat('00',32),'hex')) over w as expected
        from peer_seals s window w as (partition by owner order by position)
    )
    select e.id from peer_events e left join chain c on c.event=e.id
    where c.event is null or c.owner<>e.owner or c.position<>c.ordinal
        or c.previous<>c.expected or c.seal<>peer_hash(c.previous,e);

-- A signed competing claim permanently disqualifies this key from new allowances.
-- Old claims still have an independent path to reconciliation.
create table peer_quarantine (
    device uuid primary key references peer_devices,
    grant_id uuid not null references peer_grants,
    noticed timestamptz not null default clock_timestamp()
);
create trigger immutable_peer_quarantine before update or delete on peer_quarantine
    for each row execute function forbid_change();

create table peer_rotations (
    previous uuid primary key references peer_devices,
    successor uuid unique not null references peer_devices,
    nonce uuid unique not null,
    evidence_hash text not null,
    changed timestamptz not null default clock_timestamp(),
    check(previous<>successor)
);
create trigger immutable_peer_rotations before update or delete on peer_rotations
    for each row execute function forbid_change();
