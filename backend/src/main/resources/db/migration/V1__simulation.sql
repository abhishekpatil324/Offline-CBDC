create table users (
 id uuid primary key, username varchar(40) unique not null, password_hash text not null,
 created_at timestamptz not null default now()
);
create table sessions (
 token_hash text primary key, owner uuid not null references users, expires timestamptz not null
);
create table devices (
 id uuid primary key, owner uuid not null references users, enrolled_at timestamptz not null default now(),
 revoked boolean not null default false
);
create table merchant_terminals (
 id uuid primary key, owner uuid unique not null references users,
 remaining bigint not null check(remaining >= 0)
);
-- One isolated simulation per user, including a simulated counterparty.
create table ledger_accounts (
 owner uuid references users, bucket text check(bucket in ('ISSUER','AVAILABLE','RESERVED','MERCHANT','DISPUTED')),
 primary key(owner,bucket)
);
create table ledger_journals (
 id uuid primary key, owner uuid not null references users, purpose text not null, reference uuid not null,
 source text not null, destination text not null, paise bigint not null check(paise>0),
 posted_at timestamptz not null default clock_timestamp(),
 unique(owner,purpose,reference), check(source<>destination),
 foreign key(owner,source) references ledger_accounts,
 foreign key(owner,destination) references ledger_accounts
);
-- A transfer is indivisible. Both immutable legs are projections of one posted row.
create view ledger_entries as
 select id journal,owner,source bucket,-paise delta from ledger_journals
 union all select id,owner,destination,paise from ledger_journals;
create table offline_authorizations (
 id uuid primary key, device uuid not null references devices, paise bigint not null check(paise>0),
 remaining bigint not null check(remaining between 0 and paise), expires timestamptz not null
);
create index auth_by_device on offline_authorizations(device);
create table payment_intents (
 id uuid primary key, purchase uuid not null, owner uuid not null references users,
 terminal uuid not null references merchant_terminals, authorization_id uuid not null references offline_authorizations,
 paise bigint not null check(paise>0), state text not null check(state in
 ('TRANSMITTED','UNCERTAIN','ACKNOWLEDGED','SETTLED','REVERSED')),
 version int not null default 0, created_at timestamptz not null default now(), unique(owner,purchase)
);
create table payment_attempts (
 id uuid primary key, intent uuid unique not null references payment_intents, channel text not null check(channel in ('BLE','QR'))
);
create table payment_receipts (
 id uuid primary key, intent uuid unique not null references payment_intents,
 accepted_at timestamptz not null default clock_timestamp()
);
create table settlements (
 id uuid primary key, intent uuid unique not null references payment_intents, journal uuid unique not null references ledger_journals
);
create table audit_events (
 intent uuid references payment_intents, version int, event text not null, channel text,
 session_id uuid not null, occurred_at timestamptz not null default clock_timestamp(), primary key(intent,version)
);
create function forbid_change() returns trigger language plpgsql as $$
begin raise exception 'append only'; end $$;
create trigger posted before update or delete on ledger_journals for each row execute function forbid_change();
create trigger audited before update or delete on audit_events for each row execute function forbid_change();
create trigger accepted before update or delete on payment_receipts for each row execute function forbid_change();
create trigger settled before update or delete on settlements for each row execute function forbid_change();
