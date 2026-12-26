# Offline-CBDC progress

## Current software baseline

The [defense guide](docs/submission/README.md) covers setup, diagrams, a five-minute presentation and viva questions. The [latest run](docs/research/milestones.md#final-software-checks) passed paired Bluetooth Classic, QR, receipt loss, restart, replay and issuer reconciliation on the local lab. The mobile wallet uses signed frames received via the paired connection for approval and acceptance. The web design remains unchanged.

The separate strict paired Bluetooth LE run failed on the emulator. QR recovered the original purchase. Physical radio, camera and hardware trust checks remain open. The opt-in code inbox is local and cannot verify SIM ownership. Offline acceptance remains provisional. No live funds or external delivery service are enabled.

The sections below record earlier milestones.

## Nearby mobile transfers

Follow the [Android walkthrough](README.md#pay-a-nearby-mobile-number-offline). Register two fictional mobile accounts, fund the sender and refresh both phones online before disconnecting. The receiver signs a request and the sender checks the mobile number locally. Secure Bluetooth and QR carry the same signed evidence. Pending payments become final only on reconciliation. The website is unchanged.

See [mobile verification and recovery](docs/architecture/phone-transfers.md#mobile-number-verification) and the [test record](docs/research/milestones.md#offline-mobile-transfers). Live funds, number ownership, physical radio and camera behavior remain outside the verified scope.

## Mobile accounts and wallet funding

Start the local simulation API and open the [wallet](http://127.0.0.1:5173/#wallet). Choose **Sign in → Create account** with a fictional name, Indian mobile number and disposable password. See the [two-account walkthrough](README.md#sign-in-and-send-by-mobile-number). An online mobile payment requires both users to have valid sessions at posting. Each user sees the same journal ID. Funding transfers value from the account to the offline wallet. Android can turn funded value into a signed allowance while connected.

The web, API and Android checks are recorded in the [experiment log](docs/research/milestones.md#mobile-accounts). These features are local simulations. Number ownership, real bank funding and physical phone behavior remain unverified.

## Initial setup
Phase 0 initial review complete. Empty Windows 11 workspace initialized. Nine reference snapshots inspected statically and 16 publications or institutional sources compared. Review depth varies. No priority claim.

Git 2.54, Node 24.14.1, npm 11.11, bundled Python 3.12.14, Chrome 159, Edge 159. System Java 8 runtime only. Maven, Gradle, adb, Android Studio, SDK and PostgreSQL absent from PATH or standard locations at inspection. Docker 29.6.1 and Compose 5.3.0 installed, engine unavailable. Project-local Temurin 21.0.13.1, Maven 3.9.11 and PostgreSQL 17.12 executables verified. Tool archives and source snapshots ignored.

Next verify a local simulation ledger and recovery workflow, then two-phone acceptance. No device, provider or production tests.

## Backend milestone
Spring Boot simulation, JWT-free opaque login sessions, simulated devices, reservations, APRR policy, merchant receipt, cross-channel state recovery, concurrent settlement and reversal implemented. Maven verify on local PostgreSQL 17.12 passed 7 tests. No transport encryption, real devices, multi-user merchant roles, provider, signed credentials or authorization reclamation yet. Keep tests isolated. Website and Android under development.

## Wallet-first redesign
Reviewed three images and sampled four videos locally. The separate Instagram reel could not be opened. See docs/design/system.md. Removed the chrome shader, Three.js and React Three Fiber. Original SVG artwork, receipt recovery, exact paise entry, custom demo recipients, offline caps and cross-tab updates are implemented. Browser simulation uses IndexedDB. The operations console uses its own Spring/PostgreSQL ledger. No administrative role or live payments.

Verified npm run build for both workspaces, npm test (4 Vitest cases) and npm run e2e (6 Chrome tests with the local API). Inspected desktop, phone-width and console screenshots. Checks cover recovery in both directions after reload, offline submission in an already loaded tab, cross-tab balances, sync retry and refund. Browser dimensions are not physical phone measurements. The command npm run e2e regenerates public screenshots using synthetic data.

Android platform 35, build tools 35, ADB 37.0.3 and Gradle 8.11.1 installed under .tools.

## Native simulation
The Android demo shares the illustrated card and payment-first layout. It includes tap-to-hide, tilt by dragging, demo recipients, one active purchase, simulated BLE/QR recovery, simulated immediate online settlement and idempotent sync. The Android simulation is separate from the web wallet and server. No real credentials or hardware transport.

Ran Gradle 8.11.1 testDebugUnitTest assembleDebug --offline with Java 21 and API 35. Two JVM tests passed. apksigner verify --verbose confirmed APK v2 signing and aapt confirmed the launcher. adb devices reported zero authorized phones. No emulator, visual Android or physical device acceptance testing performed. Do not claim two-phone delivery.

Next verify layout and state restoration on devices, then design the API-backed enrollment and reservation flow. Replace the single synthetic preferences snapshot with an encrypted Room outbox before moving to signed transfer evidence. Keep the no-credential simulation available.

## Interactive website
The root URL opens a scrollable overview with a reversible metal card, four finishes and direct access to the wallet. The browser loads Three.js only for this overview, with a CSS fallback and support for reduced motion. The transfer form at /#wallet and activity at /#activity share the finish, IndexedDB wallet and receipt recovery workflow. The Android demo keeps the illustrated mountain pass. The new reference review and visual choices are in [the design notes](docs/design/system.md).

Both workspaces passed `npm run build`. Vite reported a size warning for the lazy 3D module at 567.16 kB minified, 142.68 kB gzip. `npm test` passed four wallet cases. Browser screenshots use local demo records. Layout checks in Chrome are viewport simulations, with no physical device, radio, live payments or public hosting involved.

With the loopback API and PostgreSQL running, `npm run e2e` passed all nine Chrome tests. Coverage includes card drag and keyboard control, finish persistence, guided recovery with the original purchase ID, direct send, no WebGL, reduced motion, offline submission, alternate channel recovery, cross-tab updates and the separate console settlement flow.

## Spring scene and payment interactions
The browser now uses a pond, river stones and cherry blossoms, including a separate phone composition. Skip, replay, direct wallet access and reduced motion are supported. The wallet pocket opens a balance breakdown with links to held purchases. An optional demo note counter fills the amount, with a separate Send action. Receipt progress follows the original purchase in the browser simulation.

`npm run build` passed for both workspaces with the same lazy Three.js size warning. `npm test` passed four unit tests. With the loopback API and PostgreSQL, `npm run e2e` passed all eleven Chrome tests. These include a simulated ₹250 offline purchase assembled from notes, hidden balances, receipt recovery from the wallet, a single debit and an unchanged purchase ID. The preview is a frame-by-frame Chrome rendering with a controlled clock, not a hardware performance test. No physical phone or real money was involved. The server and native app are unchanged.

## Online merchant test checkout

RELAY now has separate SIMULATION and RAZORPAY_TEST accounts, sessions and API routes. The server rejects live keys and non-loopback binding. Test orders use a durable purchase ID and recover the original order by receipt after a lost response. The checkout includes signed callback verification, provider reads, signed webhook delivery deduplication, failed and late payment handling, idempotent full refunds and a date-specific settlement report lookup. No gateway result changes a wallet balance. A future single-merchant issuer contract is defined without a connected adapter. See the [checkout runbook](docs/api/checkout.md).

Local PostgreSQL 17.12 and Java 21 passed 18 tests with Maven 3.9.11 using `mvn -o "-Dmaven.repo.local=../.tools/m2" verify` from backend with the local tool cache. The tests include HTTP on a random loopback port. Outbound provider requests used Spring HTTP fixtures and disposable credentials. Six concurrent local claim requests yielded one creator. The Windows launcher rejected an invalid key prefix and restored the shell mode.

Gradle 8.11.1 with `-p android -Pcheckout testDebugUnitTest assembleDebug --offline` passed both debug modules, including two checkout JVM tests and two existing wallet JVM tests. `apksigner verify --verbose` confirmed APK v2 signing and `aapt dump badging` confirmed the checkout launcher. `aapt dump permissions` confirmed the offline app lacks internet permission. `adb devices` listed no phone.

Open checks include a real Razorpay Test Mode account and auto-capture configuration, provider delivery to an approved endpoint, test report availability and Android device acceptance. No physical phone, issuer, bank, payout, live merchant or public webhook was used. QR and BLE on the offline demo remain simulated. The next device milestone is authenticated two-phone transfer and recovery with a durable outbox.

Both TypeScript workspaces passed `npm run build` with the existing 567.16 kB lazy Three.js chunk warning. `npm test` passed four wallet units. `npm run e2e` passed twelve Chrome tests, including the simulation API and a separate browser checkout with intercepted provider and API responses. Desktop and 375 px screenshots were inspected. The checkout recovered the same ₹150.75 request across reload, then matched a synthetic report and submitted one confirmed refund.

## Wallet recipient selection

Scan & Pay, Mobile Number and UPI ID replace the preset recipients. Camera and image scanning decode UPI QR details locally, never open a supplied URL and require a separate Send action. The browser saves masked recipient labels only for new transfers. These are unverified simulation destinations. No bank lookup, account discovery or UPI transaction occurs.

Both workspaces passed `npm run build`, `npm test` passed six tests and `npm run e2e` passed 13 Chrome scenarios. Inspected desktop and phone-width renders. The QR image test ran offline in a browser with generated data. No camera hardware was exercised.

## Signed Android exchanges and cross-account settlement

The [two-phone guide](docs/architecture/phone-transfers.md) covers setup, the protocol, test commands and hardware acceptance. The new lab uses distinct simulation accounts, one signed allowance up to ₹500 per device and a pending receipt. Android saves the signed exchange in encrypted Room storage before sharing it. A signed-in foreground lab checks for settlement over USB loopback and retries temporary failures with the same purchase ID. The wallet now has internet permission for loopback HTTP, camera and nearby device permissions. The local PostgreSQL scripts use port 15432 because Windows reserved the old port. Docker settings are unchanged.

### Software checks on Windows

- With `. ./scripts/local.ps1` loaded, Java 21 and PostgreSQL 17 passed 22 backend tests using `mvn.cmd -o "-Dmaven.repo.local=$PWD/../.tools/m2" verify` from backend. Six concurrent submissions of two competing signed claims produced one journal. Three submissions recovered the winning result and the other three were rejected. Other checks cover revocation, unauthorized access, modified proofs, wrong issuer, expiry, duplicate settlement, immutable records and missing acknowledgements.
- With the signed simulation API running, `./.tools/gradle-8.11.1/bin/gradle.bat -p android -Pcheckout -PpeerLab=true testDebugUnitTest assembleDebug :app:lintDebug :checkout:lintDebug --offline` passed 10 JVM tests. Two Kotlin clients exchanged ₹150.75 without API calls during the signed exchange. They used generated QR images, software keys, encrypted in-memory restarts and byte streams for Bluetooth framing. The sender checked for a missing receipt before settlement. The receiver then synced, discarded the response and retried the stored evidence. Both clients recovered one journal. The balances were ₹4,849.25 and ₹5,150.75 with no remaining hold.
- Both debug APKs passed `apksigner verify --verbose` with v2 signatures. `aapt dump badging` confirmed both launcher activities. Lint reported zero errors and 13 warnings across both modules for dependency updates, resources and preferences.
- `npm.cmd run build` passed both workspaces with the existing 567.16 kB lazy Three.js warning. `npm.cmd test` passed six units and `npm.cmd run e2e` passed 13 Chrome scenarios. With `RELAY_PEER_LAB=true`, `npm.cmd run e2e -- peer.spec.ts` passed a separate enrollment and revocation test. Cancelling left the original session active. Confirming revoked the device and invalidated the other session.
- `java.exe --class-path $driver.FullName scripts/AuditLedger.java` with the PostgreSQL JDBC driver selected as in the guide checked a read-only snapshot of 244 local journals including 14 peer transfers across repeated runs. Zero unbalanced journals, negative non-issuer balances, incorrect hold releases, incorrect counterparties or cross-mode ledger accounts were found.

Physical phone testing was deferred. The Android camera, Bluetooth radio, biometric prompts, Keystore, Room restart behavior and foreground retry timing still require device evidence. A copied authorization may fool multiple disconnected receivers. Only one conflicting claim can settle, and the others require review. There is no automatic release for an unresolved hold. The browser demo, signed phone lab and provider test checkout remain separate. There is no live payment or bank routing.

## Pre-device hardening and recovery

The [device guide](docs/architecture/phone-transfers.md) supersedes the earlier single-exchange limitation. Android now retains a queue of signed exchanges and multiple single-use grants. The app checks signed time, clock drift and a separate revision checkpoint. The backend adds an optional hardware evidence profile, one-time certificate renewal challenges, adaptive reservations and a terminal decision per grant. Operations adds account-scoped review, integrity checks, payment timing and manual release after server expiry plus a one-hour review window. Customer website files are unchanged.

The final affected suites passed 27 backend tests, 14 Android JVM tests and three Chrome scenarios. With the local environment loaded, run `mvn.cmd -o "-Dmaven.repo.local=$PWD/../.tools/m2" -B verify` from backend while its JAR is stopped. Start the signed simulation API, then run the [Gradle command](docs/architecture/phone-transfers.md#reproduce-the-software-checks) with `-PpeerLab=true`. The two APKs passed v2 signature checks. Lint reported zero errors and 14 warnings. Run `npm.cmd run build -w dashboard` and, with RELAY_PEER_LAB set to true, `npm.cmd run e2e -- peer.spec.ts console.spec.ts checkout.spec.ts`. The guide's read-only ledger audit counted 448 journals and 37 peer transfers across repeated runs with zero exceptions.

The [failure and recovery results](docs/research/pre-device.md) cover 1,000 replay requests and a separate 100,000-transfer SQL fixture, including a forced database shutdown and cold restore. No physical phones, live provider or real funds were used. Attestation is optional and defaults to unattested lab keys. Reconciliation still requires a signed-in foreground app. Partial rollback checks cannot prevent a full device rollback. Only the server makes a claim final.

## Android security and virtual phone milestone

The signed wallet connects only to the provisioned loopback HTTPS server. The separate strict profile checks app identity, per-operation authentication and verified boot. It stores evidence for revocation and expiry checks before renewal, reserving funds or settling a new purchase. Strict profile tests use synthetic certificates. The emulator experiment uses the default unattested lab profile.

The affected suites passed 27 backend tests, 13 Android wallet tests and the browser test for session invalidation after device revocation. Run the [software checks](docs/architecture/phone-transfers.md#reproduce-the-software-checks) with the simulation API, using the wallet-only Gradle command in the [emulator guide](docs/architecture/phone-transfers.md#two-virtual-phones-without-hardware). Run `mvn.cmd -o "-Dmaven.repo.local=$PWD/../.tools/m2" -B verify` in backend before starting that API. Both APKs passed v2 verification. Wallet lint reported zero errors and ten warnings. Run the following from the repository root after building.

```powershell
. ./scripts/local.ps1
foreach ($path in @("debug/app-debug.apk","androidTest/debug/app-debug-androidTest.apk")) {
    & "$env:ANDROID_HOME/build-tools/35.0.0/apksigner.bat" verify --verbose "android/app/build/outputs/apk/$path"
}
```

All 11 stages of `./scripts/virtual-phones.ps1` passed on two Android 12 emulators. The signed ₹150.75 exchange ran in airplane mode without API port mappings. The sender rejected a one-paisa alteration and retained the allowance after cancellation via Android's cancellation signal. With the receipt withheld, the sender process restarted and reproduced the identical payment QR. The receiver reconnected first. Both wallets reported one matching journal and final simulated balances of ₹4,849.25 and ₹5,150.75. The guide's read-only `scripts/AuditLedger.java` check found no discrepancies across 528 journals and 47 peer transfers accumulated over repeated runs.

The [test report](docs/research/virtual-phones.md) includes the 120-image regression check. ADB carried the QR images. Physical cameras, BLE radios, biometrics and hardware-backed keys remain untested. The customer website is unchanged. No live funds or external payment service participated.

## Five-phase software milestone

The [experiment log](docs/research/milestones.md) records the commands, test boundaries and results. The [security assessment](docs/security/assessment.md) covers transaction-specific approval, local duplicate-grant checks, key rotation, quarantine and audit integrity. A short background reconciliation window uses existing signatures only. The [research draft](docs/research/offline-acceptance.md) covers policy comparisons and exhaustive exploration of a bounded model.

All 30 backend tests, 16 Android wallet tests, six web unit tests and two browser scenarios passed locally. With the preview servers running, set RELAY_PEER_LAB to true and run `npm.cmd run e2e -- peer.spec.ts console.spec.ts`. The emulator accepted two provisional transfers and recovered both journals in 16 stages. The signed API handled 120 new transfers and a separate 1,000-request replay drill. The disposable PostgreSQL experiment verified a named recovery point and standby promotion. The [container check](docs/architecture/operations.md) verified PostgreSQL, Spring, Prometheus and Grafana on isolated loopback. No customer frontend changes, physical phones or live funds.

## Follow-up dependency hardening

The [JVM scan and upgrade](docs/research/milestones.md#security-update-and-regression-checks) moved the backend to Spring Boot 4.2.1 and updated the PostgreSQL tools. The API rejects duplicate amounts, fractional paise and trailing JSON before a reservation can be posted. Maven verification passed 31 tests. The updated public dependency check returned no matches across 217 Java and Android coordinates at test time. This is an advisory check, with the hardware and external payment limitations unchanged.

## Settlement and wallet audit

The [engineering audit](docs/research/milestones.md#settlement-and-wallet-audit) covers competing signed payments, stale allowances, rollback indicators, incorrect change and lost receipts. PostgreSQL now checks reserve journals at commit. The payer key is quarantined on a verified competing spend even when the purchase ID is repeated. A fresh signature on the same intent alone cannot trigger quarantine. The read-only ledger audit also runs in CI.

Local verification passed 35 backend tests, 19 wallet tests, six web unit tests, two browser scenarios and all 16 stages on two emulators. The 1,000 replay requests produced zero duplicate debits. The final audit found no discrepancies across 1,149 cumulative journals. The [remaining risks](docs/security/assessment.md#settlement-and-wallet-audit) include provisional acceptance by separate receivers and complete local rollback. Physical phone testing, hardware assurance and independent review remain outstanding. The system uses simulated funds only.
