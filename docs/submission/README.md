# RELAY · Project defense guide

[Open the complete semester handbook](RELAY-Handbook.pdf) · [Rebuild the handbook](handbook/build.py)

The handbook covers software revision `e54bde7`. The page titles on page 2 are clickable. Start at page 31 for the web lab, page 40 for Android, page 53 for the presentation and page 56 for remaining verification. The ratings are an engineering assessment of this lab build.

**Design and Evaluation of a Fault-Tolerant Hybrid Digital Payment System with Adaptive Offline Authorization and Transaction Recovery**

[Printable brief](RELAY.pdf) · [Research paper](../research/relay.pdf) · [LaTeX](../research/relay.tex) · [Test evidence](../research/milestones.md#final-software-checks)

## Abstract and problem

A buyer hands over a signed payment just as connectivity fails. The seller may have accepted it even if the buyer sees no receipt. Starting again can produce a second purchase. RELAY gives each purchase a durable identity and keeps a signed copy on the phone. A receiver can accept provisionally during the outage. The issuer credits the receiving account when it can validate the evidence and commit one journal.

The experiment asks how much spending remains available as an allowance ages, and whether interruption, replay or a change of transport can change the financial outcome. The [literature matrix](../research/literature-review.md), [research gap](../research/research-gap.md) and [contribution assessment](../research/novelty-assessment.md) distinguish prior work from the experiments. RELAY combines established signatures, reservation accounting and retries. The implementation and reproducible tests of that combination are the project contribution.

## Run the demonstration

Use two fresh PowerShell windows from the repository root on the prepared Windows workstation. On a new checkout first follow the [local setup](../../README.md#local-setup) and [Android setup](../architecture/phone-transfers.md#two-virtual-phones-without-hardware). The defense script uses the local Maven and Gradle caches, project-local PostgreSQL, the signed lab identity and an AOSP API 31 image. It creates fresh synthetic accounts and keeps the resulting journal history.

**Window one** starts PostgreSQL if needed, packages the API and starts the signed localhost simulation with the local enrollment inbox enabled. Keep it running. Wait for both 8080 and 8443.

```powershell
./scripts/defend.ps1 -Serve
```

**Window two** runs the API contract, replay experiment, two emulator exchanges, read-only ledger audit and policy experiment. Leave the guest ports 5560 and 5562 free. Never install the test APK on a personal phone.

```powershell
./scripts/defend.ps1 -Emulators
```

For a shorter demonstration without guests, omit `-Emulators`. The command `./scripts/defend.ps1 -Emulators -RequireLowEnergy` adds a strict GATT test. It fails if the second exchange needs QR fallback. The tested image rejected the required link authentication. The standard demo deliberately tests paired Classic for the first payment and QR for the second.

To show the customer wallet and operations console separately, start `npm.cmd run website` and `npm.cmd run dashboard` in their own terminals. Open [Wallet](http://127.0.0.1:5173/#wallet) and [Operations](http://127.0.0.1:5174). Use disposable accounts. Guest animation and browser-only transfers are separate from the signed Android experiment. Emulator credentials are disposable and never printed. Use the runner's journal comparison for its accounts.

Stop the service with Ctrl+C. Stop the project-local database with `./scripts/database.ps1 stop` when no other work uses it. Keep private keys, inbox contents, device IDs and raw payment evidence out of reports and recordings.

## Five-minute presentation script

| Time | Show | Explain |
|---|---|---|
| 0:00 | Start the client command. | A missing receipt leaves the result unknown. The safest next action is to recover the purchase. |
| 0:30 | Architecture below. | The issuer reserves value before disconnection. A phone can spend a grant once. A receiver cannot spend pending credit. |
| 1:15 | Wrong number, altered amount, cancellation. | A typed mobile number selects an identity. A signed request proves which enrolled device requested the amount. The device lock authorizes one review. |
| 2:00 | Bluetooth results and restart. | Both phones retain signed evidence. An identical QR after restart identifies the same payment. A transport acknowledgement is distinct from acceptance. |
| 3:00 | The second receipt goes missing. | The receiver reconnects first. The sender queries the original purchase and verifies the signed settlement. No new payment is created. |
| 4:00 | Balances and replay results. | Two INR 5,000 accounts end at INR 4,539 and INR 5,461. The total stays INR 10,000. A separate test retries three original transfers 1,000 times. |
| 4:40 | Limits. | The demo cannot prove physical radio reliability, SIM ownership or finality on a compromised offline device. |

## Requirements and acceptance

| ID | Requirement | Observable check |
|---|---|---|
| F1 | Register, sign in and fund a mobile wallet. | Browser integration checks two sessions, validation, funding, withdrawal and signed-out refusal. |
| F2 | Bind a mobile profile to an enrolled device. | Enrollment requires a valid challenge code when enabled. A copied credential fails on a different certificate. |
| F3 | Exchange without the issuer. | Both guests have airplane mode on, no default route and no issuer port mapping during the exchange. |
| F4 | Recover without another debit. | Restart, switch channels, repeat a receipt and reconnect in receiver-first order. Compare journal references. |
| F5 | Preserve one terminal decision per grant. | Concurrent competing claims, immutable journal checks and repeat submissions exercise this invariant. |
| N1 | Bound offline exposure. | Up to three grants, declining limits, ten-minute requests and a 24-hour ceiling. A device cannot return its own hold. |
| N2 | Preserve confidentiality of account data. | Signed requests omit the plaintext number. Short mobile numbers remain guessable against a captured commitment. |
| N3 | Keep simulation local and observable. | Mode checks, loopback listeners, separate gateway accounts and the audit program. |

## Architecture and deployment

```mermaid
flowchart TB
  subgraph guestA["Android sender"]
    A[Wallet and device key] --- AS[(Encrypted Room snapshot)]
  end
  subgraph guestB["Android receiver"]
    B[Wallet and device key] --- BS[(Encrypted Room snapshot)]
  end
  A <-->|Signed evidence over paired Bluetooth or QR| B
  subgraph host["Windows workstation"]
    W[Website 5173] -->|Loopback API 8080| I[Spring Boot issuer]
    O[Operations 5174] -->|Loopback API 8080| I
    I -->|One transaction| DB[(PostgreSQL 15432)]
    I --> X[Local enrollment inbox]
    DB --> D[Read-only ledger audit]
  end
  A <-->|Setup and sync via HTTPS 8443| I
  B <-->|Setup and sync via HTTPS 8443| I
```

Only the horizontal phone exchange operates while disconnected. The separate [gateway test mode](../api/checkout.md) uses test orders and can never fund a simulated wallet.

## Use cases

```mermaid
flowchart LR
  Sender --> Fund([Fund and reserve])
  Sender --> Verify([Verify mobile and authorize])
  Receiver --> Invoice([Sign invoice])
  Receiver --> Accept([Verify and accept])
  Sender --> Recover([Recover original purchase])
  Receiver --> Recover
  Recover --> Reconcile([Reconcile evidence])
  Issuer --> Reconcile
  Operator --> Review([Review conflicts and audit])
```

## Database model and data dictionary

```mermaid
erDiagram
  USERS ||--o| MOBILE_PROFILES : identifies
  USERS ||--o{ SESSIONS : authenticates
  USERS ||--o{ PEER_DEVICES : owns
  USERS ||--o{ LEDGER_ACCOUNTS : holds
  PEER_DEVICES ||--o{ PEER_GRANTS : authorizes
  PEER_GRANTS ||--o| PEER_FINAL : resolves
  PEER_GRANTS ||--o| PEER_POSTINGS : funds
  PEER_DEVICES ||--o{ PEER_POSTINGS : receives
  LEDGER_JOURNALS ||--o| PEER_GRANTS : reserves
  PEER_FINAL ||--o| PEER_OUTBOX : reports
  USERS ||--o{ MOBILE_POSTINGS : pays
```

| Relation | Key or amount | Meaning |
|---|---|---|
| users, sessions | UUID, token hash, expiry | Mode-scoped identity and session lifetime. |
| mobile_profiles | owner, unique mobile | Immutable simulation profile with normalized digits and display name. |
| peer_devices | id, owner, public_key | Certificate, expiry and revocation status. |
| peer_grants | id, device, paise, journal | Reserved amount in integer paise and its authorizing device. |
| peer_postings | unique purchase, unique grant_id | Immutable evidence for a settled cross-account purchase. |
| peer_final | grant_id, outcome | Exclusive settlement or reviewed closure. |
| ledger_entries | journal, owner, bucket, delta | View of signed accounting legs. Group by journal to check that deltas sum to zero. |
| mobile_postings | payer and purchase | Online transfers and funding. The same purchase cannot describe a different debit. |
| peer_outbox | journal | Durable obligation to report an already decided outcome. |

The [Flyway migrations](../../backend/src/main/resources/db/migration) define the complete schema. See [API contracts](../api/README.md) and [phone routes](../architecture/phone-transfers.md). When running, the [OpenAPI document](http://127.0.0.1:8080/v3/api-docs) describes the enabled mode.

## Implementation structure

```mermaid
classDiagram
  PeerActivity --> PeerModel
  PeerModel --> PhoneState
  PeerModel --> PeerClient
  PeerModel --> Vault
  PeerActivity --> Nearby
  Nearby --> BondedGatt
  PhoneState --> PeerProof
  PeerClient ..> PeerApi : HTTPS
  PeerApi --> PeerTransfers
  PeerApi --> PeerControl
  PeerControl --> EnrollmentCodes
  PeerControl --> AndroidTrust
  PeerTransfers --> PeerProof
  PeerTransfers --> Simulation
  MobileWallet --> Simulation
```

## Payment activity and state

```mermaid
flowchart TD
  A[Read signed request] --> B{Mobile, amount, time and grant valid?}
  B -->|No| X[Decline with no debit]
  B -->|Yes| C{Device approval for unchanged review?}
  C -->|No| X
  C -->|Yes| D[Save payment and consume grant atomically]
  D --> E[Share signed payment]
  E --> F{Receipt available?}
  F -->|Yes| G[Verify and retain receipt]
  F -->|No| H[Restore saved evidence]
  G --> I[Sync on reconnect]
  H --> J[Look up original purchase]
  J --> K{Issuer confirms exact payment?}
  K -->|Yes| L[Show settled journal]
  K -->|No| M[Keep pending or escalate for review]
  I --> K
```

```mermaid
stateDiagram-v2
  [*] --> Reserved
  Reserved --> Signed : payer approves
  Signed --> Pending : receiver accepts
  Signed --> Uncertain : receipt missing
  Uncertain --> Pending : receipt recovered
  Uncertain --> Settled : issuer confirms original
  Pending --> Settled : issuer commits
  Pending --> Review : conflict
  Reserved --> Review : expired hold
  Review --> Closed : reviewed release of unused hold
  Settled --> [*]
  Closed --> [*]
```

A rejected competing claim cannot release a winning grant. Only an unused, expired grant can follow the reviewed release path.

## Recovery sequence

```mermaid
sequenceDiagram
  participant S as Sender
  participant R as Receiver
  participant I as Issuer
  participant D as PostgreSQL
  S->>I: Reserve funded value online
  I-->>S: Signed single-use grant
  R->>S: Request with mobile credential
  S->>S: Check and approve, then persist
  S->>R: Signed payment
  R->>R: Persist receipt and accepted grant
  R--xS: Receipt lost
  S->>S: Reload original purchase
  R->>I: Submit request, payment and receipt
  I->>D: Lock owners and grant, post one journal
  D-->>I: Commit
  S->>I: Query original purchase
  I-->>S: Signed settlement and receipt
  S->>S: Verify amount, evidence and journal
```

## Settlement pseudocode

```text
If this participant repeats identical posted evidence, return its journal.
Verify all signatures, times, participants, allowance and purchase.
Lock both owners in stable order and recheck for a concurrent winner.
Lock the grant and check its reserve, device trust and terminal state.
If another valid purchase won, preserve it and flag the signing key.
If the same intent has conflicting evidence, reject substitution.
Commit the payment, unused change and reporting obligation atomically.
Return a signed confirmation of the original payment and journal.
```

## Viva and interview preparation

**Why is a timeout dangerous?** It tells the sender that confirmation is missing. The receiver may already have accepted. A fresh purchase could pay twice.

**Where is the actual debit protected?** The sender consumes the grant when it saves the signed payment. PostgreSQL locks and unique purchase and grant constraints enforce the final decision when evidence arrives.

**Can two receivers both accept a cloned grant?** Yes. Disconnected receivers lack shared state. The issuer can settle one winner and quarantine the key. A provisional claim can fail.

**Why use an adaptive cap?** It bounds late-outage exposure. At 21 hours an initial ₹500 grant allows ₹100. The uniform experiment measures declined eligibility, without estimating fraud probability.

**Why integer paise?** All ledger deltas are exact. A ₹250 hold used for ₹150.75 returns ₹99.25 on settlement. The grant cannot be spent again locally.

**Does the enrollment code verify a SIM?** No. It exercises a one-time authorization path using a local test inbox. Real phone ownership requires a separate verified channel.

**What did the failure experiment reveal?** The Bluetooth sender could close before a complete read. A digest echo now confirms transport delivery. A separate receiver signature and issuer journal are still required.

**What would you tell a recruiter?** “I built a Kotlin and Spring Boot payment prototype with a PostgreSQL ledger. I tested offline recovery on two emulators and checked that 1,000 replayed submissions produced no additional debits. I also identified where two disconnected devices can still accept conflicting claims.”

**What remains outside the experiment?** Real device key enforcement, camera and radio behavior, independent review, production SMS, external provider credentials and authorization for live funds. See the [threat model](../security/assessment.md) and [hardware test instructions](../architecture/phone-transfers.md#prepare-two-phones).
