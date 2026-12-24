-- Keep only revalidation facts. Certificates and device identifiers in extensions stay out of the log.
create table peer_assurance (
    device uuid primary key references peer_devices,
    app_digest text not null check(app_digest ~ '^[0-9a-f]{64}$'),
    root_digest text not null check(root_digest ~ '^[0-9a-f]{64}$'),
    serials text not null check(length(serials) between 1 and 1024),
    valid_until bigint not null
);
create trigger immutable_peer_assurance before update or delete on peer_assurance
    for each row execute function forbid_change();
