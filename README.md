# Offline-CBDC · RELAY

Payments that survive network failures.

A local research prototype for adaptive offline authorization and transaction recovery. All amounts are synthetic. No affiliation with RBI, NPCI or any issuer. No live money.

**Academic title** — Design and Evaluation of a Fault-Tolerant Hybrid Digital Payment System with Adaptive Offline Authorization and Transaction Recovery.

Read [progress](PROJECT_STATUS.md), [decisions](DECISIONS.md), [reference implementations](docs/research/repositories.md) and the [literature matrix](docs/research/literature-review.md).

![RELAY interactive website](docs/design/website.png)

## Local setup

Use Java 21, PostgreSQL 17, Node 24 and npm 11. Use a dedicated test database. On Windows with Docker Desktop running, set a random local database password in the current shell and start the loopback service.

```powershell
$env:RELAY_DB_PASSWORD = [guid]::NewGuid().ToString()
docker compose -f infrastructure/compose.yaml up -d --wait
cd backend
.\mvnw.cmd verify
.\mvnw.cmd spring-boot:run
```

Keep the password for that volume in an untracked secret store. Generate it only for a new volume. Alternatively use a local PostgreSQL database and set RELAY_DB_URL, RELAY_DB_USER and RELAY_DB_PASSWORD. On the original Windows checkout the local tools are already installed. Use `./scripts/database.ps1` then `. ./scripts/local.ps1` at the root before the backend commands. The latter loads the local cluster environment into that shell. Stop with `./scripts/database.ps1 stop`. This alternative uses the dedicated cluster's postgres database. Keep credentials private.

Run `npm ci --ignore-scripts` at the root, then `npm run website` and `npm run dashboard` in separate terminals. Open [the product site](http://127.0.0.1:5173) and [operations console](http://127.0.0.1:5174). The site is an illustrative state sequence. The console uses the Java API. [API guide](docs/api/README.md) · [Routing policy](docs/architecture/APRR.md).

## Demo

Create a disposable simulation account. Reserve ₹150, send via BLE, then choose **Accept and lose ACK**. Refresh, sign in again, recover via QR and sync the merchant twice. Inspect one settlement and a single SETTLE journal. Try a refund and inspect the compensating transfer. The channel labels simulate delivery. Running `npm run e2e` with Chrome installed and the API running exercises this sequence and regenerates screenshots.

![Simulation console](docs/design/dashboard.png)

Contributions should include a reproducible failure case and tests for balance and retry behavior. Never submit real financial records, keys or local configuration. See [third-party notes](THIRD_PARTY_NOTICES.md).
