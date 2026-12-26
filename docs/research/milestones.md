# RELAY experiment log

All measurements here use synthetic accounts and loopback services on one Windows workstation. The two Android guests execute the app in Android 12. The Node clients, database fixtures and finite model run separately. Each experiment has a different workload.

## Razorpay test launcher

Run the [checkout launcher](../api/checkout.md#start-on-the-prepared-windows-laptop) for a merchant-authorized Test Mode check. No live funds or credit to RELAY wallets. The following local checks did not use merchant credentials.

- With a disposable PostgreSQL 17 database on loopback and the environment in [reproducing the audit](#reproducing-the-audit), `mvn.cmd -o "-Dmaven.repo.local=$PWD/../.tools/m2" -B verify` from backend ran 13 checkout tests successfully. The provider was intercepted. Tests include an opt-in empty receipt lookup and rejection of both malformed success and HTTP error responses.
- `npm.cmd run e2e -- checkout.spec.ts` passed the Chrome checkout scenario with an intercepted API and SDK. It covers original purchase recovery, capture, report matching and a full refund.
- After `. ./scripts/local.ps1`, `./.tools/gradle-8.11.1/bin/gradle.bat -p android -Pcheckout :checkout:assembleDebug :checkout:testDebugUnitTest :checkout:lintDebug --max-workers=2 --offline` succeeded with up-to-date tasks. The existing unit test report contains two passes. This was a build and lint check without a phone.
- `./scripts/razorpay-test.ps1 -UseBuiltJar` with a deliberately invalid local key ID started the dashboard on 5174 and dedicated cluster on 15434, rejected the ID before contacting Razorpay and stopped both resources. Credentialed payment and refund verification remain separate.

## Final software checks

Run the [two-window demonstration](../submission/README.md#run-the-demonstration) after setup. Start `./scripts/defend.ps1 -Serve` and run `./scripts/defend.ps1 -Emulators` in a separate PowerShell process. These are local observations with synthetic funds. Historical experiments below used earlier builds.

| Check | Observation |
|---|---|
| `node.exe scripts/check-api.mjs` | 30 routes documented. Guest access to Operations rejected. |
| `node.exe scripts/exchange-drill.mjs` | Legacy and funded mobile runs each retried three signed transfers 1,000 times across 12 workers. Each recovered the three receipts, blocked two conflicts and posted zero extra debits. The integrated mobile run measured 1.16 seconds, p50 12.6 ms and p95 23.4 ms. These are loopback retry timings. |
| Paired Android 12 guests | Two AOSP API 31 emulators enrolled via the local code inbox. The test removed API forwarding, disabled data and Wi-Fi and used paired Bluetooth Classic for the signed request, payment and receipt. The received bytes drove wallet approval and acceptance. A repeated QR receipt after restart preserved the purchase. |
| Failure handling | Wrong number and a one-paisa change were refused. Cancelling approval preserved both grants. A second payment used QR with a lost receipt. The receiver reconnected first. Both wallets recovered two matching journals, INR 150.75 and 310.25. From INR 5,000 each, balances ended at INR 4,539 and 5,461. The host transported guest-generated QR images via ADB. |
| AuditLedger in the demo | Cumulative database with 1,377 journals, 343 peer transfers and 23 mobile postings. All anomaly counts and pending deliveries were zero. The totals include earlier runs. |
| PolicyStudy in the demo | 108 states, 510 transitions, negative control detected, 56 reservation cases. For an INR 500 grant, the sum of hourly caps fell from 12,000 to 8,400 over 24 samples. Mean usable cap INR 350. This measures eligibility only. |

**Separate paired Bluetooth LE test failed.** Reproduce with `./scripts/defend.ps1 -Emulators -RequireLowEnergy` using the same server. The recorded run used the underlying `./scripts/virtual-phones.ps1` with the demo inbox and `RELAY_MOBILE_LAB`, `RELAY_PAIR_LAB` and `RELAY_GATT_LAB` set to `true`. On the second payment the emulator reported `GATT_INSUF_AUTHENTICATION` with MITM protection required. The wallets recovered via QR and matched both journals. The strict test exited unsuccessfully because LE delivery was incomplete. No security setting was relaxed.

**Regression checks** used the [disposable database instructions](#reproducing-the-audit) and [Android setup](#security-and-android). Run these in fresh shells with the relevant lab services. Maven ran in `backend`. The other commands ran from the root.

- `mvn.cmd -o "-Dmaven.repo.local=$PWD/../.tools/m2" -B verify` passed 45 backend tests against an isolated PostgreSQL 17 database.
- `. ./scripts/local.ps1` followed by `./.tools/gradle-8.11.1/bin/gradle.bat -p android -PpeerLab=true :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug --max-workers=2 --offline` built both APKs, passed 23 JVM tests including loopback checks and reported zero lint errors and five warnings. The strict attestation tests used synthetic evidence.
- `npm.cmd test` passed nine tests. `npm.cmd run build` built both web apps with a bundle size warning. With `$env:RELAY_PEER_LAB='true'`, `npm.cmd run e2e -- mobile.spec.ts site.spec.ts peer.spec.ts console.spec.ts` passed all 14 browser scenarios.
- `./scripts/phones.ps1 preflight` found zero authorized physical phones. No camera, physical radio, hardware trust, real SMS or live provider result is claimed.

## Offline mobile transfers

The [disposable PostgreSQL verification](#reproducing-the-audit) passed 41 backend tests. A new case checks credential issuance to the correct owner, certificate substitution, one settlement, a competing spend and revocation. The [Android build](#security-and-android) passed 22 JVM tests with the local API, assembled both debug APKs and reported zero lint errors and five existing warnings. The tests switch from the Bluetooth byte stream to generated QR, reject an incorrect delivery echo or changed number, check credential expiry and prevent a second payment after restart even with a spare allowance.

Run the following against the signed loopback simulation.

```powershell
node.exe scripts/check-api.mjs
$env:RELAY_MOBILE_LAB='false'
node.exe scripts/exchange-drill.mjs
$env:RELAY_MOBILE_LAB='true'
node.exe scripts/exchange-drill.mjs
./scripts/virtual-phones.ps1
```

The API check found 30 routes and rejected guest Operations access. Each Node run used 12 workers and 1,000 duplicate submissions against three original settlements. Both recovered three receipts, rejected two competing claims and produced zero duplicate debits. The mobile run funded ₹850 and used signed R2 requests. The legacy run used R1. These are HTTP replay checks on this workstation.

The two Android 12 guests rejected a wrong number and a one-paisa change without a prompt. Canceling approval preserved both allowances. With airplane mode on, Wi-Fi and mobile data off, no default route and no reverse mappings, Bluetooth LE discovery reached the other guest but the secure LE socket failed to deliver. The same purchase remained available by QR. The driver copied the QR PNGs over ADB. The sender’s payment image was byte-identical after a forced process restart. The second receipt was withheld. The receiver reconnected first. Both histories matched on two journals for ₹150.75 and ₹310.25, leaving ₹4,539 and ₹5,461 of simulated funds.

### Paired Bluetooth and QR

```powershell
$env:RELAY_MOBILE_LAB='true'
$env:RELAY_PAIR_LAB='true'
./scripts/virtual-phones.ps1
```

An initial RFCOMM test connected but failed to deliver the request when the writer closed immediately. The sender now waits for the digest of the frame read by the other socket. This echo carries no payment authority. The paired test requires matching Android pairing codes and a successful transfer of each original frame over the emulated Bluetooth connection. The revised run verified all three hashes for the first purchase, including the signed receipt after a sender restart. The driver also supplied the same evidence by QR in separate wallet processes and checked that rereading the receipt left a single purchase. Approval and acceptance in this test use the QR copies. The second purchase uses QR alone.

After reconnecting, the paired run again returned the same two journals to both accounts and the expected balances of ₹4,539 and ₹5,461. The [read-only ledger audit](#fresh-requests-repeated-requests-and-accounting) across the whole local database checked 1,295 journals and 329 peer transfers. All inconsistency counts were zero.

These runs use emulated Bluetooth Classic and host-copied QR images. Physical pairing, camera recognition, hardware-backed keys and behavior on a compromised phone remain unverified.

## Mobile accounts

The version 9 migration ran against an empty PostgreSQL cluster during verification and the existing local simulation database at startup. The Maven command in [Reproducing the audit](#reproducing-the-audit) passed 40 tests. The tests include two concurrent attempts to spend ₹4,000 from the same ₹5,000 account, retries with identical or changed data, and rejection of stale sessions. A server integration test funded ₹250, reserved it with a signed lab device request, settled ₹150 and returned ₹100 to the account.

The [Android build commands](#security-and-android) produced both debug APKs and passed 19 JVM tests, including the optional loopback exchange. Use the following commands from the repository root with the simulation API running.

```powershell
npm.cmd test
npm.cmd run build -w website
node.exe scripts/check-api.mjs
$env:RELAY_PEER_LAB='true'
npm.cmd run e2e -- mobile.spec.ts site.spec.ts peer.spec.ts console.spec.ts
```

Nine web unit tests and 14 browser scenarios passed. The API schema contained 30 simulation routes. Two Chrome sessions registered synthetic users. The sender moved ₹500 into the wallet. A transfer after recipient logout was rejected without debit. After the recipient signed in, the test withheld the response to a committed ₹150.75 payment. Retrying returned the same purchase reference and both users saw the same journal. Returning the ₹500 wallet balance left ₹4,849.25 in the sender's account and ₹5,150.75 in the receiver's. Signing back in after a reload preserved the sender's balance.

The first emulator regression stopped at a cancellation when the instrumentation read the expected condition and the notice separately. The test now checks them together on the UI thread. The checks for unchanged grants and an empty payment still apply.

Rebuild the test APK and run the profile-based exchange on two Android 12 emulators with the signed API running.

```powershell
. ./scripts/local.ps1
./.tools/gradle-8.11.1/bin/gradle.bat -p android -PpeerLab=true :app:assembleDebugAndroidTest --max-workers=2 --offline
$env:RELAY_MOBILE_LAB='true'
./scripts/virtual-phones.ps1
```

All 16 stages passed. The test registered two fictional mobile accounts, funded the sender's offline wallet with ₹750 through the website API and logged out of the setup sessions. The Android clients signed in by number. The sender reserved ₹500 and ₹250. With guest networking disabled, the wallets exchanged QR images via the ADB test harness and completed purchases of ₹150.75 and ₹310.25. The two phones recovered the same journals after restarts and a dropped receipt. Final simulated balances were ₹4,539 and ₹5,461.

The [read-only ledger audit](#fresh-requests-repeated-requests-and-accounting) checked 1,189 cumulative local journals including nine mobile postings and 310 signed peer settlements. It found zero incorrect legs, unmatched offline wallets, unmatched reserves, negative balances or unbalanced journals. The web flows require server connectivity. No SMS provider, physical phone or bank participated.

## Settlement and wallet audit

These checks ran on Windows with Java 21, PostgreSQL 17 and disposable simulation users. The verification database used an empty PostgreSQL cluster bound to 127.0.0.1. The signed loopback API also upgraded an existing lab database from version 7 to version 8. Before migration, the read-only auditor found no exceptions in 858 journals and 181 peer transfers.

|Check|Observed result|
|---|---|
|Backend|35 tests passed in Maven verification. Six concurrent submissions raced for one grant in each of two cases, one with the same purchase ID and one with different IDs. In each case, three submissions recovered a single journal, three competing submissions failed and the database retained one reporting obligation.|
|Commit checks|PostgreSQL rejected unpaired holds, unsupported releases, a decision without a posting and missing or incorrect change. Tests forced deferred checks before rolling back synthetic data, including discrepancies of one paise in either direction. The original grant remained available for its valid settlement.|
|Signed API|Three original purchases recovered. Two competing claims were rejected. One changed receipt was rejected without freezing the payer. The 1,000 retries across 12 workers produced zero extra debits in 5.40 s, with p50 38.4 ms and p95 113.1 ms.|
|Fresh payments|120 unique journals in 2.007 s across 10 pairs. Sync p50 was 75.43 ms and p95 was 169.28 ms. All 20 accounts balanced with zero held funds.|
|Recovery drill|1,000 synthetic postings survived an immediate shutdown and cold restore. The interrupted write was absent. The named recovery point held 1,001 postings. The standby held 1,002 both before and after promotion.|
|Wallet|19 JVM tests passed including the opt-in loopback exchange. Tests covered clock skew across both spending limits, delayed revocation, missing wallet data, a stale queued grant and a competing purchase with no receipt. Both debug APKs built. Lint reported zero errors and five resource or Kotlin style warnings. The vault reads the result of synchronous preference writes.|
|Two Android 12 emulators|All 16 stages passed, including rejection of an altered amount, cancellation, process restarts and recovery of a missing receipt. Both wallets reported the same two journals and final simulated balances of ₹4,539 and ₹5,461. The host carried QR images over ADB with guest networking and API mappings disabled during the exchange. No physical camera, Bluetooth or hardware assurance was tested.|
|Final ledger check|1,149 cumulative journals including 307 peer transfers. Zero unbalanced journals, negative balances, incorrect releases, wrong counterparties, orphaned peer journals, unmatched reserves, terminal errors, cross-mode accounts, broken seals, inconsistent deliveries or pending deliveries.|
|Regression checks|25 documented API routes, unauthorized Operations access rejected, six web unit tests and two browser scenarios passed. OSV returned no matches for 217 resolved JVM packages at check time.|
|Bounded model|108 states, 510 transitions and 56 reservation scenarios. The deliberately weakened model produced competing winners as expected.|

The local timings include other work on the host. The replay loop measures repeated decisions. The fresh loop includes signing and reservations. Neither predicts processing capacity on a bank network. PostgreSQL recovery runs on one machine. The policy model covers only the enumerated states.

### Reproducing the audit

From `backend`, load the local environment, point `RELAY_DB_URL`, `RELAY_DB_USER` and `RELAY_DB_PASSWORD` at a disposable loopback cluster and run `mvn.cmd -o "-Dmaven.repo.local=$PWD/../.tools/m2" -B verify`. CI runs the read-only audit immediately after verification. Use the [lab setup](../architecture/phone-transfers.md) for the signed API. Use the [Android commands](#security-and-android) below with the API running. From the repository root, run the following checks and the [read-only ledger audit](#fresh-requests-repeated-requests-and-accounting).

```powershell
. ./scripts/local.ps1
node.exe scripts/check-api.mjs
node.exe scripts/exchange-drill.mjs
node.exe scripts/fresh-payments.mjs
./scripts/ledger-drill.ps1 -Transfers 1000 -Recovery
java.exe --class-path backend/target/classes scripts/PolicyStudy.java
./scripts/scan-jvm.ps1
npm.cmd test
$env:RELAY_PEER_LAB='true'
npm.cmd run e2e -- peer.spec.ts console.spec.ts
```

## Security and Android

Use Java 21, PostgreSQL 17 and the [lab setup guide](../architecture/phone-transfers.md). Run the backend verification against a disposable loopback PostgreSQL database before starting the signed simulation API. The default local settings are loaded by `scripts/local.ps1`. In a separate shell with the server running, use the commands below.

```powershell
. ./scripts/local.ps1
./.tools/gradle-8.11.1/bin/gradle.bat -p android -PpeerLab=true :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug --max-workers=2 --offline
./.tools/gradle-8.11.1/bin/gradle.bat -p android --stop
./scripts/virtual-phones.ps1
node.exe scripts/check-api.mjs
npm.cmd audit
npm.cmd test
```

The backend command from backend was `mvn.cmd -o "-Dmaven.repo.local=$PWD/../.tools/m2" -B verify`. All 30 backend tests and 16 Android wallet tests passed. Lint found zero errors and ten warnings. Both debug APKs passed v2 signature checks using the commands in [project status](../../PROJECT_STATUS.md). The browser workspaces passed six unit tests. npm reported zero known vulnerabilities in its dependency audit at the time of the run. This result does not cover the JVM dependencies or containers.

All 16 emulator stages passed. Two allowances of ₹500 and ₹250 funded purchases of ₹150.75 and ₹310.25. The sender rejected an altered amount, cancelled a prompt, then confirmed the correct request. The test withheld the first receipt, restarted the sender and verified byte-identical QR recovery. Both sides parked the exchange. The receiver signed the second receipt but the driver never sent it to the payer. Both wallets restarted, the receiver synced the newest purchase first, and both apps completed queued reconciliation in the background. Matching sets of two journal confirmations and final balances of ₹4,539 and ₹5,461 were required.

The Android lab passes only QR PNGs over ADB during exchange, with airplane mode enabled, network links disabled and no API port reverse mappings. The test signs through virtual Android credentials. Physical radio behavior, biometric sensors, hardware trust and live funds remain outside the test. Historical single-payment results are in the [first emulator report](virtual-phones.md).

## Fresh requests, repeated requests and accounting

Run these once with the signed simulation server active. They create 23 disposable users between them. The shared login/registration limit is 30 per minute. Wait for a new minute if other lab activity has consumed it.

```powershell
node.exe scripts/fresh-payments.mjs
node.exe scripts/exchange-drill.mjs
. ./scripts/local.ps1
$driver = Get-ChildItem .tools/m2/org/postgresql/postgresql -Recurse -Filter "postgresql-42.7.15.jar" | Select-Object -First 1
java.exe --class-path $driver.FullName scripts/AuditLedger.java
```

|Workload|Concurrency|Observed time|Checks|
|---|---:|---|---|
|120 fresh signed settlements|10 pairs|4.619 s for the transfer loop. Sync p50 126.42 ms, p95 410.14 ms|120 different journals. All 20 accounts returned to ₹5,000 with no open reserve.|
|1,000 repeated sync requests|12 workers|6.11 s. Sync p50 57.2 ms, p95 150.4 ms|Three original journals, no duplicate debit, one competing claim blocked.|

These are single local runs with other workloads present. Fresh loop timing includes authorizations and signatures but excludes account setup and final checks. The replay loop targets previously recorded decisions. Comparing their latencies does not establish a production throughput guarantee.

After these workloads and the emulator run, the read-only database check counted 826 journals and 176 peer transfers across repeated tests. It found zero broken audit seals, inconsistent deliveries, pending deliveries, unbalanced journals, negative balances, erroneous releases, wrong counterparties, terminal-state errors or cross-mode accounts. Counts change when the tests run again.

## Security update and regression checks

The measurements above record the initial five-phase build. A follow-up Java dependency review matched 12 packages to published advisories. The backend moved to Spring Boot 4.2.1, Jackson 3 and the JDBC starter. The previous application already used explicit JDBC transactions and no JPA entities. The standalone PostgreSQL drills now select driver 42.7.15. The commands below use PowerShell 7 and the project-local tool cache. Start with a disposable loopback database and stop the API before replacing its JAR.

```powershell
. ./scripts/local.ps1
Push-Location backend
mvn.cmd -ntp "-Dmaven.repo.local=$PWD/../.tools/m2" -B verify
Pop-Location
./.tools/gradle-8.11.1/bin/gradle.bat -p android :app:dependencies --configuration debugRuntimeClasspath --console=plain --max-workers=2 --offline --no-daemon *> .tools/phone-classpath.log
./scripts/scan-jvm.ps1
```

The scan reads resolved Maven test dependencies and the debug wallet runtime graph. It sends public package names and versions to the [OSV batch API](https://api.osv.dev/v1/querybatch). Only use it for public dependency coordinates. The updated build returned zero flagged packages among 117 backend and 100 Android coordinates. The scan does not cover the checkout APK, images, build tooling or vulnerabilities absent from that feed. The CI jobs check each graph independently. Advisory results can change over time.

The upgraded server passed 31 tests, including rollback assertions for fractional paise, duplicate amounts and trailing input. The same browser checks, OpenAPI export, isolated container test, PostgreSQL recovery drill and 1,000-request replay experiment passed again. Review the [Spring Boot migration notes](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide) and [springdoc compatibility table](https://springdoc.org/) when updating the framework.

Running `./scripts/virtual-phones.ps1` against the upgraded backend passed the same 16 stages and produced matching confirmations for both purchases. Rerunning the read-only audit above after the browser and Android checks counted 858 journals and 181 peer transfers across repeated local runs, with zero errors or outstanding deliveries.

## Recovery and standby promotion

```powershell
./scripts/ledger-drill.ps1 -Transfers 1000 -Recovery
```

The test creates a dedicated project-local cluster with a random port, random password and an explicit data-directory check. It loads the migrations and synthetic SQL fixtures, shuts the cluster down immediately, verifies the recovered state, and starts an independent cold copy. Both checks preserved 1,000 committed transfers. An uncommitted journal was absent.

Two additional cold bases copied from the stopped primary follow the same history. The primary posts one more transfer, creates a named restore point, posts another transfer and stops. The driver stages the retained WAL segments into the isolated copies. PostgreSQL stops at the named point with 1,001 transfers on one copy. The second copy replays through 1,002 transfers in standby mode. After promotion it still has 1,002 transfers. All checks include paired ledger entries and corresponding outbox obligations.

This is a scripted, fenced promotion on one workstation using a bounded WAL archive. It does not measure live replication, automated disaster detection, network partitions or failover between hosts. Earlier attempts combined the separately booted verification copy with the primary's WAL or recycled a necessary segment. The driver now retains WAL and takes both bases from the unmodified primary. See the [PostgreSQL recovery reference](https://www.postgresql.org/docs/17/continuous-archiving.html) and [standby documentation](https://www.postgresql.org/docs/17/warm-standby.html).

## Policy and state machine

Run `java.exe --class-path backend/target/classes scripts/PolicyStudy.java` after Maven verification with the local Java environment loaded. See the [research draft](offline-acceptance.md) for the policy experiment, model, negative control and limits.
