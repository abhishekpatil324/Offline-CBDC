-- The lab issuer and peer ledger are available only to simulation accounts.
create table peer_devices (
    id uuid primary key, owner uuid not null, mode text not null default 'SIMULATION' check(mode='SIMULATION'),
    public_key text unique not null, certificate text not null, expires bigint not null,
    revoked boolean not null default false, unique(id,owner),
    foreign key(mode,owner) references users(mode,id)
);
create index peer_device_owner on peer_devices(owner);
create unique index peer_journal_link on ledger_journals(id,owner,reference,paise,purpose);
create table peer_grants (
    id uuid primary key, owner uuid not null, device uuid not null, paise bigint not null check(paise between 1 and 50000),
    expires bigint not null, token text unique not null, journal uuid unique not null,
    purpose text not null default 'PEER_HOLD' check(purpose='PEER_HOLD'),
    foreign key(device,owner) references peer_devices(id,owner),
    foreign key(journal,owner,id,paise,purpose) references ledger_journals(id,owner,reference,paise,purpose),
    unique(id,owner,paise)
);
create index peer_grants_by_device on peer_grants(device);
create table peer_postings (
    id uuid primary key, purchase uuid unique not null, grant_id uuid unique not null,
    payer uuid not null, receiver uuid not null, receiving_device uuid not null,
    held bigint not null, paise bigint not null check(paise between 1 and held),
    request text not null, payment text unique not null, receipt text not null,
    posted_at timestamptz not null default clock_timestamp(), check(payer<>receiver),
    foreign key(grant_id,payer,held) references peer_grants(id,owner,paise),
    foreign key(receiving_device,receiver) references peer_devices(id,owner)
);
create index peer_payer on peer_postings(payer,posted_at desc);
create index peer_receiver on peer_postings(receiver,posted_at desc);
create trigger immutable_peer_grant before update or delete on peer_grants for each row execute function forbid_change();
create trigger immutable_peer_posting before update or delete on peer_postings for each row execute function forbid_change();

-- A single immutable row supplies both sides of every cross-account journal.
create or replace view ledger_entries as
 select id journal,owner,source bucket,-paise delta from ledger_journals
 union all select id,owner,destination,paise from ledger_journals
 union all select id,payer,'RESERVED',-paise from peer_postings
 union all select id,receiver,'AVAILABLE',paise from peer_postings;
create index ledger_owner_lookup on ledger_journals(owner,posted_at desc);
create index intents_for_owner on payment_intents(owner,created_at desc);
create index sessions_expiry on sessions(expires);
