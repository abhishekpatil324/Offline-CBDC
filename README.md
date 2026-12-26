# Offline-CBDC · RELAY

Payments that survive network failures.

[Download the 60-page RELAY semester handbook](docs/submission/RELAY-Handbook.pdf) for the project ratings, illustrated website and Android instructions, code walkthroughs, experiments, viva questions and remaining work. The handbook documents software revision `e54bde7`.

[Project guide and diagrams](docs/submission/README.md) · [Printable brief](docs/submission/RELAY.pdf) · [Research paper](docs/research/relay.pdf) · [LaTeX source](docs/research/relay.tex)

**Run the demonstration** on a prepared local workstation. Start `./scripts/defend.ps1 -Serve` in PowerShell. Once both API ports are ready, run `./scripts/defend.ps1 -Emulators` in a second fresh window. See the [setup and walkthrough](docs/submission/README.md#run-the-demonstration) and [measured results](docs/research/milestones.md#final-software-checks). Paired Bluetooth Classic and QR passed on two Android emulators. The separate Bluetooth LE test failed the required link authentication.

[Security review](docs/security/assessment.md) · [Experiments and results](docs/research/milestones.md) · [Research draft](docs/research/offline-acceptance.md) · [Docker and monitoring](docs/architecture/operations.md)

A local research prototype for adaptive offline authorization and transaction recovery. All amounts are synthetic. No affiliation with RBI, NPCI or any issuer. No live money.

**Academic title** — Design and Evaluation of a Fault-Tolerant Hybrid Digital Payment System with Adaptive Offline Authorization and Transaction Recovery.

Read [progress](PROJECT_STATUS.md), [decisions](DECISIONS.md), [reference implementations](docs/research/repositories.md) and the [literature matrix](docs/research/literature-review.md).

![RELAY interactive website](docs/design/website.png)

## Try the wallet first

With Node 24 and npm 11, run `npm ci --ignore-scripts` and `npm run website` at the root. For mobile accounts, start the [local simulation API and PostgreSQL](#local-setup) too. Use fictional details and a disposable test password.

### Sign in and send by mobile number

1. Open [the wallet](http://127.0.0.1:5173/#wallet) in two browser windows. In each, choose **Sign in → Create account**. Register two different test numbers. Each account receives ₹5,000 in simulated funds once.
2. Use a ten-digit Indian mobile number starting with 6–9. The website also accepts +91. Names support Unicode letters, spaces, hyphens, apostrophes and periods. Choose a 12–64 character printable ASCII password with a letter and digit, excluding your mobile number. The lab does not send SMS or verify ownership.
3. Enter the second user's number in the first window and choose **Check number**. Confirm their name, enter the amount, choose a balance and select **Review payment**. Only the final **Send** posts the transfer. Both users must have an unexpired session. An unregistered number and a signed-out recipient produce different messages.
4. Compare the journal ID in both users' activity. If the confirmation goes missing, choose **Retry original transfer** in the same tab. After reloading, sign in again. The account balance persists in PostgreSQL. **Sign out** ends that session. Other sessions remain valid until logout or the 30-minute expiry.

### Fund an offline wallet

Choose **Fund offline wallet**, enter an amount and confirm. The account decreases and the offline wallet increases by exactly that amount. **Balance details → Return to account** moves unreserved funds back. The wallet and existing reserves together can hold up to ₹2,000. The website needs a connection even when paying from the offline balance because it checks the recipient's session.

### Pay a nearby mobile number offline

1. On both [Android wallets](#signed-two-phone-transfers), sign in with the registered ten digits and password and enroll. Refresh both while connected. The sender reserves an allowance from their funded offline wallet. Web payments cannot use that reserve.
2. Pair the two phones in Android Settings for Bluetooth Classic. With internet off, the receiver enters the amount, signs **Receive · Create signed request** and taps **Share via Bluetooth**. The sender enters the receiver’s number and taps **Find via Bluetooth**. Both choose each other’s paired phone or use nearby Bluetooth LE. The sender checks the number and amount and confirms with the device lock.
3. Share the signed payment back. The receiver accepts it and returns the receipt. If Bluetooth fails at any step, stop Bluetooth and scan the QR already on the other screen. Keep the same purchase.
4. Reconnect and sync. Settlement credits the receiving account and returns unused change to the sender’s account. Until then the receipt is provisional.

Only nearby wallets can exchange data. The [offline number check](docs/architecture/phone-transfers.md#mobile-number-verification) uses the lab’s last signed registration. It cannot check a live session, SIM ownership or recent revocation. Use fictional data only.

### Guest demo

**Scan & Pay** and **UPI ID** in the guest wallet are browser-only demonstrations. The browser reads a UPI payment QR from a camera or image locally. It checks the format and saves a masked activity label. It does not verify a bank account or initiate UPI. **Mobile Number** opens sign-in.

The [interactive overview](http://127.0.0.1:5173/) opens on a spring pool. Tap the water for ripples. Drag, tap or use the arrow keys to turn the card. Pick a finish to change the wallet too. Scroll for two guided examples, or choose **Open wallet** at any point. Skip the intro with Escape, scrolling or the skip button. The circular arrow replays it. The overview respects reduced motion.

In the wallet, **Details** shows how much you can spend offline and what is on hold. Tap a held payment to open its receipt. **Count cash** lets you add demo notes and undo the last one. Choose **Use** to fill the amount. Only **Send** creates a payment.

To test guest recovery, switch **Payment method** to Bluetooth or QR code, enable **Simulate a lost receipt** and send. Reload, open recovery, use the other channel and reconnect. Check the purchase ID and the single debit in Activity. Guest activity stays in IndexedDB. Clearing site storage resets the guest demo.

![RELAY wallet](docs/design/wallet.png)

[Opening animation](docs/design/RELAY-spring.mp4) · [Mobile overview](docs/design/mobile.png) · [Mobile wallet](docs/design/wallet-mobile.png) · [Balance details](docs/design/balance.png) · [Cash counter](docs/design/cash.png) · [Receipt](docs/design/receipt.png) · [Design references and palette analysis](docs/design/system.md) · [Routing policy](docs/architecture/APRR.md)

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

After installing web dependencies as above, run `npm run dashboard` from the root. The [operations console](http://127.0.0.1:5174) uses the [Java API](docs/api/README.md) and a separate PostgreSQL simulation by default. Browser wallet payments do not appear in the console.

## Razorpay Test Mode

On the prepared Windows workstation use `./scripts/razorpay-test.ps1` in a fresh terminal. It starts a separate local checkout database and dashboard, prompts privately for test keys and verifies read-only Orders access before enabling checkout. Follow the [test procedure](docs/api/checkout.md#start-on-the-prepared-windows-laptop). Keep the Secret out of chat, terminal commands and Git.

Use the [checkout guide](docs/api/checkout.md) to create a merchant test order, pay through the browser or the separate Android checkout app, check the original purchase after an interruption and request a full test refund. On this Windows checkout, with the database running, the Java 21 environment loaded and the backend built, `./scripts/checkout.ps1` starts the API with masked test key prompts. Run the console in a separate terminal. No keys are required for the automated tests.

The two modes have separate users and sessions. RELAY never makes test orders spendable or sends money to a bank. Live mode, payouts and issuer access are disabled. The [desktop](docs/design/test-checkout.png) and [phone-width](docs/design/test-checkout-mobile.png) screenshots show the local Chrome test with fictional data.

## Operations demo

Create a disposable simulation account. Reserve ₹150, send via BLE, then choose **Accept and lose ACK**. Refresh, sign in again, recover via QR and sync the merchant twice. Inspect one settlement and a single SETTLE journal. Try a refund and inspect the compensating transfer. The channel labels simulate delivery. Running `npm run e2e` with Chrome installed and the API running exercises this sequence and regenerates screenshots.

![Simulation console](docs/design/dashboard.png)

Contributions should include a reproducible failure case and tests for balance and retry behavior. Never submit real financial records, keys or local configuration. See [third-party notes](THIRD_PARTY_NOTICES.md).

## Signed two-phone transfers

Open the [setup and acceptance guide](docs/architecture/phone-transfers.md) to enroll two Android phones, reserve a single-use allowance, exchange a signed request, payment and receipt, and sync the original evidence from either account. A signed payment can survive an interrupted connection. Only a server-confirmed journal makes pending simulated funds available to the recipient.

The peer lab requires Android 11+ for secure signing and Android 12+ with compatible hardware for Bluetooth LE. QR exchange is available independently. The phone uses loopback over an authorized USB debugging connection during enrollment and reconciliation. Keep live credentials off this machine. Hardware behavior requires a device run.

The lab can queue multiple payments with distinct grants. [Operations](http://127.0.0.1:5174) now shows outstanding allowances, device trust, review cases, ledger checks and processing times for your account. See the [pre-device experiments](docs/research/pre-device.md) for the reproducible recovery and load tests.

No physical phones are needed for the [two-emulator test](docs/architecture/phone-transfers.md#two-virtual-phones-without-hardware). The test exchanges QR images in airplane mode, stops the wallet process between stages and reconciles over certificate-verified loopback HTTPS. It uses disposable lab usernames by default. Set `$env:RELAY_MOBILE_LAB='true'` before running `./scripts/virtual-phones.ps1` to register synthetic mobile profiles, fund the wallet through the API and sign in on Android instead.

## Android demo

Open `android` in Android Studio with Java 21 and SDK 35. From that directory run `.\gradlew.bat testDebugUnitTest assembleDebug` or `./gradlew testDebugUnitTest assembleDebug`. The local debug APK is in `app/build/outputs/apk/debug/app-debug.apk`. Install on your own Android 8 or newer test phone using Android Studio Run or `adb install -r app/build/outputs/apk/debug/app-debug.apk` with one authorized device. The APK and debug signing key stay local.

The starting screen offers Scan & Pay, Mobile Number and UPI ID. It checks fictional details locally, including INR amounts to two decimal places. The single-device walkthrough uses preferences and simulated delivery. The separate **Two-phone transfer · Offline lab** action opens the signed flow with encrypted Room storage. Phone numbers and UPI IDs have no bank routing in this prototype. Never enter personal or payment information.

The Android demo retains the illustrated mountain pass. Regenerate its background from the original local SVG files using `node scripts/render-wallet.mjs` at the repository root after installing dependencies and Chrome.
