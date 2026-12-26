# Razorpay merchant test checkout

RELAY can create an INR order for a single Razorpay test merchant and check payment, refund and report evidence. A local operator owns the test order. The browser and a companion Android app can open the same purchase. This is a developer lab. It has no live mode, person-to-person transfer, bank withdrawal, stored-value issuance or CBDC integration.

![Test checkout with a mocked capture and report](../design/test-checkout.png)

The screenshot uses a Playwright fixture. [Phone-width view](../design/test-checkout-mobile.png).

## Start on the prepared Windows laptop

Use a fresh PowerShell terminal without database, issuer or provider secrets. Close the previous API and dashboard on ports 8080 and 5174. The helper expects the local Java 21, Maven cache, Node dependencies and PostgreSQL binaries described in the repository setup.

```powershell
Set-Location C:\Offline-CBDC
./scripts/razorpay-test.ps1
```

1. Sign in to the [Razorpay Dashboard](https://dashboard.razorpay.com/) in **Test Mode**. Follow the [test API key instructions](https://razorpay.com/docs/payments/dashboard/account-settings/api-keys/). Reuse an existing test key pair if you have both parts. Do not rotate a shared merchant key just to try this lab.
2. Enter the test Key ID and Key Secret at the two masked PowerShell prompts. Keep the window private. The launcher supplies these to the backend process. The browser receives the public test Key ID only. No webhook subscription is necessary for a manual status check.
3. Wait for **Razorpay Test Mode receipt lookup verified** and the API startup message. Verification uses the [orders lookup](https://razorpay.com/docs/api/orders/fetch-all/) with a fresh random receipt and expects an empty collection. No purchase, capture or refund is created by this check. If it fails, check connectivity, test mode and key pairing. A failed verification stops startup.
4. Open [Operations](http://127.0.0.1:5174/) after successful startup. Confirm **Razorpay Test Mode**, create a disposable local lab account, enter ₹10 and choose **Create test order**. Select **Pay in Test Mode** and use a [provider test instrument](https://razorpay.com/docs/payments/payments/test-card-details/). Refresh the same order until capture is confirmed. Compare it with the test dashboard, then use **Full refund** once and check for a processed refund. A matching test receipt never funds an offline wallet.
5. Stop with Ctrl+C. The helper stops its own dashboard and checkout database. If the window was forcibly closed, check the process first. Use `./scripts/database.ps1 stop -Checkout` to stop this dedicated cluster if necessary.

The helper uses a separate persistent cluster under ignored `.tools/checkout-postgres` on 127.0.0.1 port 15434. It is intended for one test merchant. Existing accounts and orders in other databases remain separate. Use `-UseBuiltJar` only with a backend already built from this revision or later. The lower-level launcher below supports `-VerifyAccess` for the same read-only check on a custom setup.

## Run with a test account

1. Complete the [local setup](../../README.md#local-setup) and run Maven verify against a dedicated local PostgreSQL database. Keep the API on 127.0.0.1. Stop any previous simulation API on port 8080 before switching modes.
2. In the [Razorpay dashboard](https://dashboard.razorpay.com/) choose Test Mode. Generate **test** credentials and use automatic capture for this exercise. The key ID must begin with `rzp_test_`. Keep the secret in a local secret store. Use only [Razorpay test instruments](https://razorpay.com/docs/payments/payments/test-card-details/).
3. On Windows, from the repository root with the local database running, use the commands below. The launcher prompts privately for missing keys, creates a temporary local webhook secret when none is configured and restores the previous shell environment on exit.

```powershell
. ./scripts/local.ps1
./scripts/checkout.ps1
```

Alternatively, set RELAY_MODE to RAZORPAY_TEST and supply RAZORPAY_KEY_ID, RAZORPAY_KEY_SECRET and a distinct RAZORPAY_WEBHOOK_SECRET in the **backend process environment**. Then run `./mvnw spring-boot:run` inside backend. The tracked .env.example lists variable names only. Spring does not automatically load a .env file here. Never paste credentials into GitHub, chat, source files, browser build variables or Android resources.

4. In a separate terminal without gateway credentials, run `npm run dashboard` at the root. Open [RELAY Operations](http://127.0.0.1:5174) and check the Test Mode label. Create a disposable, local account. Test accounts are separate from simulation users even when names match.
5. Enter an amount from ₹1 to ₹10,000 including optional paise. Choose **Create test order**. Pick **Pay in Test Mode** on one device. Use fictional test details only. RELAY disables automatic SDK retry. Use **Check status** to ask the server for current evidence. The checkout script loads only on an explicit payment action.
6. A lost response may leave a saved request. Use **Recover saved request**. Keep the purchase ID. A failed attempt may later be authorised. An authorised payment remains pending until Razorpay reports capture. If the provider cannot find the original receipt, leave the purchase unresolved for manual review.
7. Once captured, select **Full refund** and confirm the amount. Check status until processed. A lost refund response can be looked up and retried with the same idempotency key. Failed refunds, partial refunds and unexpected multiple captures require review.
8. Under **Check settlement report**, select a report date to match the original payment ID, currency and gross amount. A match displays the provider's net credit and settlement ID. Test reports may be unavailable or empty. A report match cannot establish a bank credit. This lookup excludes refund lines, fees reconciliation, disputes and bank statements.

To return to simulation, stop the test API and restart with RELAY_MODE set to SIMULATION. The browser demo at port 5173 always uses synthetic IndexedDB records.

## Android checkout

The separate RELAY Test app uses the [Razorpay Android SDK](https://razorpay.com/docs/payments/payment-gateway/android-integration/standard/integration-steps/). Its dependencies are opt-in. The offline app has a separate package and uses its own USB loopback client for the simulation issuer. Use Java 21, Android SDK 35 and a single trusted USB test device with debugging enabled. Run from android.

```powershell
.\gradlew.bat -Pcheckout :checkout:testDebugUnitTest :checkout:assembleDebug
adb reverse tcp:8080 tcp:8080
adb install -r checkout/build/outputs/apk/debug/checkout-debug.apk
```

Open RELAY Test and sign in with the same disposable operator account. Create an order in Operations, tap **Load orders**, compare the purchase ID and choose **Pay in Test Mode**. The app checks the order again before opening Checkout. Only the test key ID reaches the client. The API bearer token stays in memory. After process death, sign in and check the original purchase again. The SDK needs internet access. The merged checkout manifest also declares network state, NFC and basic phone state permissions. The app permits cleartext HTTP only for 127.0.0.1. Use `adb reverse --remove tcp:8080` after testing.

## API

Use [registration and bearer authentication](README.md). API routes below require the active test-mode account except for signed webhook delivery. Amounts are integer paise. The server stores an immutable receipt before calling the provider and uses a version check to prevent stale writes. Each accepted transition appends a history record. A test account has no ledger accounts or merchant balance.

|Method|Path under /api/checkout|Purpose|
|---|---|---|
|GET|/api/checkout (base path)|Return this operator's orders and the public test key ID|
|POST|/api/checkout (base path)|Create or recover by purchase UUID and paise|
|GET|/{purchase}/events|Read the ordered state history|
|POST|/{purchase}/verify|Send paymentId and signature. Server uses the stored order ID|
|POST|/{purchase}/refresh|Fetch attempts, or locate the original order by receipt, or check a pending refund|
|POST|/{purchase}/refund|Request the full captured amount. No client-specified refund amount|
|GET|/{purchase}/reconcile?day=YYYY-MM-DD|Look up one selected payment, scanning at most ten pages of 100 report items|
|POST|/webhook|Verify raw JSON with X-Razorpay-Signature and deduplicate x-razorpay-event-id|

Use HTTP 400 for invalid inputs, 401 for invalid proof or sign-in, 409 for state conflicts and 503 for inconclusive provider requests. Retry a read after a conflict. Do not replace the original purchase. Order creation is never automatically reissued after an ambiguous provider response. Use a dedicated test account and database for each merchant.

## Local verification

Run `./mvnw -Dtest=CheckoutTest test` in backend with PostgreSQL running. The harness generates disposable credentials. It starts the service on a random loopback port and intercepts outgoing Razorpay requests in Spring. It signs the original fixture bytes, alters whitespace, retries failed delivery, replays an event ID and presents an older failure after capture. The tests also exercise simultaneous creation, lost responses, a delayed order listing, mismatched amounts, refund errors and report matching. Use `npm run e2e -- checkout.spec.ts` at the root for a browser-only exercise with both the API and Checkout SDK intercepted. Neither command needs provider credentials or a public endpoint.

A real Razorpay delivery needs a separately approved, publicly reachable HTTPS endpoint and a matching webhook secret configured in the Razorpay test dashboard. This project exposes no tunnel. Keep the API and database private. Before any hosted test, arrange a narrow webhook receiver, body size limits, key rotation, durable receipt and retry handling and monitoring. Subscribe to payment.authorized, payment.captured, payment.failed, order.paid, refund.processed and refund.failed. The local handler waits for provider reads. A transient failure may require redelivery. Unrelated signed event IDs are acknowledged without changing an order. Manual refresh covers missed events and early deliveries before an order ID is bound.

## What a partner would need to review

Razorpay merchant payments have a different lifecycle from an offline issuer balance. The future [WalletIssuer contract](../../backend/src/main/java/dev/offlinecbdc/WalletIssuer.java) defines issuer-side reservation, lookup, redemption and release for one merchant. No issuer implementation is installed. Before any pilot, agree on merchant scope and limits, loss and dispute handling, offline authorisation, revocation, device security, reconciliation and settlement ownership with the provider. Obtain the required legal, merchant and provider approvals. Do not convert existing demo credits or test orders.

## Provider references

- [Test accounts and mode separation](https://razorpay.com/docs/payments/set-up/) and [web integration](https://razorpay.com/docs/payments/payment-gateway/web-integration/standard/integration-steps/) describe the checkout boundary and signature verification.
- [Order lookup](https://razorpay.com/docs/api/orders/fetch-all/) supports receipt-based recovery. [Order payments](https://razorpay.com/docs/api/orders/fetch-payments/) supply attempt evidence.
- [Webhook verification](https://razorpay.com/docs/webhooks/validate-test/) covers signatures, duplicates and delivery order.
- [Normal refunds](https://razorpay.com/docs/api/refunds/create-normal/) documents X-Refund-Idempotency. [Settlement reconciliation](https://razorpay.com/docs/api/settlements/fetch-recon/) defines the daily report.
