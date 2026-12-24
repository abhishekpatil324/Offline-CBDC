# RELAY recovery and load experiments

These measurements come from the Windows development machine with PostgreSQL 17.12 and Java 21. Use synthetic data only. The local simulation, Android JVM clients, database fixture and provider test checkout have distinct test boundaries.

## Signed exchange

Start the loopback simulation issuer and Operations console per the [two-phone guide](../architecture/phone-transfers.md). Use the default lab trust profile. Run `node.exe scripts/exchange-drill.mjs` from the repository root. The script creates three disposable accounts. Credentials and signing keys stay in memory.

The sender obtains three independent grants worth ₹500, ₹250 and ₹100. A Node client signs distinct requests and receipts for ₹320, ₹150.75 and ₹50 without contacting the API during the exchange. Serialized copies represent interrupted handoffs. The script checks a missing receipt, altered evidence, repeated reservations and a competing claim from a second recipient. The receiver syncs in reverse order. The script discards each first settlement response and recovers the original journal. Both sides then repeat sync.

|Check|Observed result|
|---|---|
|Final sender and receiver balances|₹4,479.25 and ₹5,520.75|
|Sender still reserved|₹0|
|Successful recoveries|3 of 3|
|Conflicting claim|Rejected, no credit to the other receiver|
|Replay workload|1,000 requests using 12 concurrent workers, three original journals, zero duplicate debits|

Two local runs varied with machine load. The initial run overlapped other work. Its median was 115.3 ms and p95 was 198.9 ms. The final run after rebuilding the server measured 10.5 ms and 18.8 ms respectively. The script times HTTP calls for repeat submissions. These figures cannot predict new payment throughput, Bluetooth speed or mobile latency.

## Database crash and restore

Run `./scripts/ledger-drill.ps1 -Transfers 100000` from the repository root after provisioning the project-local PostgreSQL tools, Java and Maven cache. The script creates its own loopback cluster in a fresh ignored directory, checks the connected database path, and applies the SQL migrations. It never stops the application database. The drill directories contain disposable synthetic database files and are left under .tools for inspection.

The workload consists of 100 batches of 1,000 synthetic peer postings with paired holds, 1,000 senders and 1,000 receivers. SQL fixture strings stand in for protocol signatures. One local run inserted 100,000 transfers in 124.987 seconds, about 800.1 per second. Median batch latency was 1,142 ms and p95 was 2,363 ms. This measures database batch inserts including indexes, constraints, triggers and commits. It excludes device signing, HTTP, the Spring service and concurrent request processing.

The duplicate insert failed on a uniqueness constraint. Closing a connection without commit left an interrupted journal absent. An immediate PostgreSQL shutdown followed by WAL recovery preserved all 100,000 committed transfers. After a clean shutdown the script copied the cluster to a new directory and started the restored copy. Both validations found all settlements, zero open peer allowances, zero unbalanced journals and zero negative customer balances. This covers local recovery and cold backup restoration only.

## Verification boundaries

The [acceptance guide](../architecture/phone-transfers.md) includes commands for the Android, API, browser and ledger checks. The Java tests cover simultaneous competing submissions, owner isolation, immutable journals, certificate renewal, challenge replay, hold closure and review gating. Synthetic X.509 fixtures exercise the optional attestation verifier. Android tests use QR pixels, byte streams and software keys. True radio loss, secure hardware, real Android process death, independently compromised participants and provider processing remain unmeasured.
