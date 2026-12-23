alter table users add column mode text not null default 'SIMULATION'
    check (mode in ('SIMULATION','RAZORPAY_TEST'));
alter table users drop constraint users_username_key;
alter table users add unique(mode,username);
alter table users add unique(mode,id);

-- No ledger foreign keys or monetary postings. A receipt exists before the first network call.
create table test_orders (
    receipt uuid primary key, owner uuid not null, purchase uuid not null,
    mode text not null default 'RAZORPAY_TEST' check (mode='RAZORPAY_TEST'),
    foreign key (mode,owner) references users(mode,id), unique(owner,purchase),
    paise bigint not null check (paise between 100 and 1000000),
    order_id text unique, payment_id text unique, refund_id text unique,
    state text not null default 'CREATING' check(state in
        ('CREATING','READY','ATTEMPTED','FAILED','AUTHORIZED','CAPTURED','REFUND_PENDING','REFUND_FAILED','REFUNDED','REVIEW')),
    version int not null default 0, created_at timestamptz not null default now()
);
create index test_orders_by_owner on test_orders(owner,created_at desc);
create table test_events (
    receipt uuid references test_orders, version int, state text not null,
    recorded_at timestamptz not null default clock_timestamp(), primary key(receipt,version)
);
create trigger test_history before update or delete on test_events for each row execute function forbid_change();
create table test_webhooks (
    event_id text primary key, body_hash text not null, received_at timestamptz not null default now()
);
create trigger test_deliveries before update or delete on test_webhooks for each row execute function forbid_change();
