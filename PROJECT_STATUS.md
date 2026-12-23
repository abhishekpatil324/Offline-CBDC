# Offline-CBDC progress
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
