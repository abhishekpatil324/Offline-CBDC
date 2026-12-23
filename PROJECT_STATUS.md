# Offline-CBDC progress
Phase 0 initial review complete. Empty Windows 11 workspace initialized. Nine reference snapshots inspected statically and 16 publications or institutional sources compared. Review depth varies. No priority claim.

Git 2.54, Node 24.14.1, npm 11.11, bundled Python 3.12.14, Chrome 159, Edge 159. System Java 8 runtime only. Maven, Gradle, adb, Android Studio, SDK and PostgreSQL absent from PATH or standard locations at inspection. Docker 29.6.1 and Compose 5.3.0 installed, engine unavailable. Project-local Temurin 21.0.13.1, Maven 3.9.11 and PostgreSQL 17.12 executables verified. Tool archives and source snapshots ignored.

Next verify a local simulation ledger and recovery workflow, then two-phone acceptance. No device, provider or production tests.

## Backend milestone
Spring Boot simulation, JWT-free opaque login sessions, simulated devices, reservations, APRR policy, merchant receipt, cross-channel state recovery, concurrent settlement and reversal implemented. Maven verify on local PostgreSQL 17.12 passed 7 tests. No transport encryption, real devices, multi-user merchant roles, provider, signed credentials or authorization reclamation yet. Keep tests isolated. Website and Android under development.

## Web milestone
Both builds pass. Chrome Playwright passed 2 scenarios including an API-backed lost receipt, reload, login, alternate recovery, sync retry and refund. Inspected desktop, mobile and dashboard screenshots. Three.js bundle size and a dependency clock deprecation warning remain. No real administrator role. No claim of hardware transfer. Android platform 35, build tools 35, ADB 37.0.3 and Gradle 8.11.1 installed under .tools.
