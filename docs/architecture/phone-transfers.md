# RELAY two-phone lab

Test a payment between **two distinct simulation accounts**. Each phone has its own signing key and independently verifies the other device. No Razorpay key, public host or payment-provider permission is used by this lab. The browser's local wallet, the single-device demo and the signed lab have separate state. The signed lab shares the simulation server's PostgreSQL accounts and the Operations console.

## Start on the development computer

On this Windows checkout, use PowerShell in the repository root. Stop any previous API on 8080 before replacing its JAR. If the project-local PostgreSQL cluster is already running, skip its start command. That cluster listens on 127.0.0.1 port 15432. The Docker alternative has its own port.

```powershell
./scripts/database.ps1
. ./scripts/local.ps1
Push-Location backend
mvn.cmd -o "-Dmaven.repo.local=$PWD/../.tools/m2" verify
Pop-Location
. ./scripts/peer-env.ps1
java.exe -jar backend/target/relay-0.1.0-SNAPSHOT.jar
```

Use a separate terminal without issuer credentials for `npm run dashboard`. The server only accepts loopback connections. The issuer requires explicit opt-in. The Windows script uses the current user's DPAPI protection for a random PKCS12 password. The local issuer key and encrypted password stay under ignored .tools. Keep both across restarts. Never copy them into an APK, browser, screenshot, repository or issue. Without an issuer the existing single-device simulation remains available.

On another machine provision a dedicated local simulation P-256 signing key in PKCS12 under the alias `peer` with keytool. Set RELAY_PEER_STORE to its absolute path and RELAY_PEER_PASSWORD to its private password of at least 20 characters in the backend process. Use a dedicated PostgreSQL database, the Maven wrapper and Java 21. The peer endpoints are absent in Razorpay Test Mode.

## Reproduce the software checks

With the API and dashboard running, open a PowerShell terminal at the project root. The opt-in tests create disposable simulation accounts on loopback. Use the local dependency cache after the first build.

```powershell
. ./scripts/local.ps1
./.tools/gradle-8.11.1/bin/gradle.bat -p android -Pcheckout -PpeerLab=true testDebugUnitTest assembleDebug :app:lintDebug :checkout:lintDebug --offline
$env:RELAY_PEER_LAB = 'true'
npm.cmd run e2e -- peer.spec.ts
Remove-Item Env:RELAY_PEER_LAB
$driver = Get-ChildItem .tools/m2/org/postgresql/postgresql -Recurse -Filter "postgresql-*.jar" | Select-Object -First 1
java.exe --class-path $driver.FullName scripts/AuditLedger.java
```

The JVM test uses separate software keys, generated QR images, a byte stream for the Bluetooth message format and encrypted snapshots in memory. Two clients contact the running API for setup and settlement only. The browser test enrolls a disposable device with a Node-generated signature and checks session revocation. The read-only ledger check reports aggregate counts across the whole test database. Counts increase as tests run. Physical camera scans, radios, Android lifecycle behavior, Room writes and hardware key protection need the separate test below.

## Prepare two phones

Use two trusted USB test phones with screen locks, Android 11 or later and disposable accounts. BLE sharing requires Android 12+, compatible hardware, Bluetooth enabled, Nearby Devices permission and support for secure LE L2CAP sockets and advertising. QR works independently of Bluetooth.

In a new PowerShell terminal at the root, build and check the device list. The first build needs access to official dependency repositories.

```powershell
. ./scripts/local.ps1
./.tools/gradle-8.11.1/bin/gradle.bat -p android :app:assembleDebug
./scripts/phones.ps1
```

Select only the intended device serials shown by the status command. Replace the two example values. On a separately provisioned workstation the Gradle wrapper in android can build the same target.

```powershell
$phones = @('sender-serial','receiver-serial')
./scripts/phones.ps1 connect -Serial $phones -Install
```

The helper installs the debug APK with app data retained and reverses the USB port for each device. It does not open a LAN port. Use trusted local machines only. The loopback HTTP connection relies on the USB debugging trust relationship. A compromised host or phone can intercept authentication. Do not use personal passwords, bank details or live credentials.

## Run a ₹150.75 transfer

1. On both phones choose **Two-phone transfer · Offline lab**. Create different disposable accounts using 3–40 lowercase letters, digits or underscores and 12–64 printable ASCII password characters. Compare the entire displayed issuer fingerprint on each phone with the server startup line. Stop if it differs. Enroll with screen lock or strong biometric confirmation.
2. On the sender choose **Reserve ₹500 offline**. Authorize the hold while connected. If interrupted, retry the saved reservation. The test authorization is single-use and expires within 24 hours. The sender's available amount falls from ₹5,000 to ₹4,500.
3. Unplug both devices. Disable mobile data and Wi-Fi. For the Bluetooth trial leave Bluetooth on. The phone lab does not use the browser connection toggle.
4. On the receiver enter 150.75 and create a signed request. On the sender scan that request. Check the signed receiver alias and amount, then confirm with the device credential. The request window is ten minutes.
5. Read the signed payment on the receiver. Confirm the payer and amount. The receiver stores an authenticated receipt before presenting it. This remains a pending claim.
6. To test a lost receipt, close and reopen the sender app before reading it. Use the original receipt on the receiver. Either scan the QR on the sender or select **Share nearby** on the receiver, enter the displayed five-character code on the sender and choose **Read nearby**. The code selects a device. Authentication comes from the signed frames and pinned root. Check the same purchase ID on both phones.
7. Reconnect the receiver alone with `./scripts/phones.ps1 connect -Serial $phones[1]`. Sign back in if necessary. Keep the lab open for automatic sync or choose **Sync this purchase**. Reconnect the sender and sync the same purchase. If the sender missed the receipt altogether, the app checks the server without creating a new payment. Use **Check server for receipt** for an immediate check.
8. Check the journal ID in each account in [Operations](http://127.0.0.1:5174). The expected balances are ₹4,849.25 for the sender and ₹5,150.75 for the receiver. The remaining ₹349.25 returns to available funds in the settlement transaction. One debit and one credit must share a journal ID. Repeat sync must leave these balances unchanged.
9. Remove the test reverse mappings with `./scripts/phones.ps1 disconnect -Serial $phones` and disable USB debugging after testing. Sign out of the server sessions. Use **Revoke device** in Operations only on a designated test account for the revocation test. Revoking ends its sessions and blocks unsettled evidence from that device.

Record device models, Android versions, transport direction, interruption point, purchase ID, journal ID and the before/after simulated balances privately. Keep identifiers and raw proofs out of public reports.

Automatic checks start after eight seconds with the lab in the foreground and an active session. Network failures and a missing receipt double the wait up to two minutes. Invalid evidence and conflicting claims stop retries. Starting a fresh session resumes checks with the same encrypted evidence. The app does not store a login token on disk or run unattended background reconciliation.

## State, accounting and API

|Stage|Durable evidence|Authority|
|---|---|---|
|Enroll|C1 certificate signed by the pinned lab issuer|Account, device ID, public key, expiry|
|Reserve|L1 device proof, G1 issuer grant and immutable hold journal|One device, one bounded purchase|
|Request|R1 signed invoice|Receiver, amount, purchase UUID, issue time|
|Pay|P1 signed payment|Original request digest, payer certificate and grant|
|Accept|A1 receipt|Receiver signature over payment digest and time|
|Settle|S1 confirmation and immutable posting|Issuer signature over both proof references and the journal|

Bearer authentication scopes all routes below. POST bodies have a 4 KiB bound and require Content-Length. Do not place bearer tokens in URLs.

|Method and path under /api|Use|
|---|---|
|GET peer/issuer|Obtain the public issuer key during enrollment|
|POST peer/devices|Verify signed enrollment and bind the account to the device|
|POST peer/holds|Reserve an exact amount in integer paise for a device with a signed hold ID|
|POST peer/sync|Submit purchase, signed request, payment and receipt as one bundle|
|GET peer/purchases/{purchase}|Recover a signed settlement as a participant|
|GET peer/state|Read the current owner's balances, devices and last 50 peer postings|
|POST peer/devices/{id}/revoke|Revoke an owned device and invalidate all owner sessions|
|POST logout|Invalidate only the caller's session|

PostgreSQL locks both account owners in UUID order, then locks the grant and rechecks revocation, expiry and reserved value. Unique constraints on purchase, grant and payment reject competing spends. Both sides of a peer journal are projections of one immutable row. Unused reserve is released within the same transaction. Controllers never post funds. The service signs a settlement response after commit. Duplicate evidence retrieves the original journal.

## Security boundaries

- The shared verifier uses SHA-256 and P-256 ECDSA through standard JCA APIs. The issuer signs both device certificates and spending grants. The phone requires a separate Android Keystore signature operation for each confirmation, gated by the system credential or a strong biometric. Hardware backing is device-dependent and has not been remotely attested. See [Android Keystore](https://developer.android.com/privacy-and-security/keystore) and [biometric authentication](https://developer.android.com/identity/sign-in/biometric-auth).
- Each phone has one active exchange. Room stores an AES-256-GCM encrypted snapshot with its revision authenticated. The version check rejects competing writes. The outgoing proof is displayed only after the database write succeeds. A history of completed IDs rejects local replay. A failed or partial read cannot authorize another payment.
- The same bounded payload travels by QR or [secure LE L2CAP](https://developer.android.com/reference/android/bluetooth/BluetoothDevice#createL2capChannel(int)). Sharing is user-initiated, foreground-only and times out after one minute. QR payloads are signed and visible to bystanders. Use disposable aliases. BLE link encryption does not make a compromised endpoint trustworthy.
- **Residual risk** A malicious or restored phone can present different claims against a copied authorization before either receiver reconnects. Only one settles. A receiver cannot safely treat offline acceptance as final credit. A valid signature proves control of a key, not the absence of a competing payment. Device clocks, enrollment identity, revocation freshness, backup rollback and key compromise require further work.
- Unresolved, expired, revoked or conflicting evidence stays on hold. There is no automatic expiry refund or manual adjudication tool yet. A phone with an unresolved transfer may be unable to initiate another one. Do not clear storage, replace the purchase ID or regenerate the issuer key to recover from a timeout. This lab cannot be used for live funds.
