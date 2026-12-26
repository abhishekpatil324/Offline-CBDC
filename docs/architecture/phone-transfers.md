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

## Secure phone connection

The Windows startup script also provisions a separate PKCS12 server key for HTTPS on 127.0.0.1 port 8443. Keep `.tools/phone-tls.p12` and its DPAPI file private. Build the wallet after provisioning. Gradle embeds only the public certificate from `.tools/phone-tls.der`. A build without this file cannot log in to the phone lab. The local simulation API on 8080 remains available to the desktop console. The signed Android wallet uses only HTTPS and rejects redirects. Browser checkout is separate.

If provisioning manually, use a dedicated EC PKCS12 file with only the alias `phone`, a server authentication certificate with an IP subject alternative name of 127.0.0.1 and a private password of at least 20 characters. Set `RELAY_PHONE_STORE` and `RELAY_PHONE_PASSWORD` in the backend shell. Export the public X.509 certificate in DER format to the path above. After TLS certificate renewal, rebuild and reinstall with app data retained. Changing this key does not change the settlement issuer.

## Reproduce the software checks

With the API and dashboard running, open a PowerShell terminal at the project root. The opt-in tests create disposable simulation accounts on loopback. Use the local dependency cache after the first build.

```powershell
. ./scripts/local.ps1
./.tools/gradle-8.11.1/bin/gradle.bat -p android -Pcheckout -PpeerLab=true testDebugUnitTest assembleDebug :app:lintDebug :checkout:lintDebug --offline
$env:RELAY_PEER_LAB = 'true'
npm.cmd run e2e -- peer.spec.ts
Remove-Item Env:RELAY_PEER_LAB
$driver = Get-ChildItem .tools/m2/org/postgresql/postgresql -Recurse -Filter "postgresql-42.7.15.jar" | Select-Object -First 1
java.exe --class-path $driver.FullName scripts/AuditLedger.java
```

The JVM test uses separate software keys, generated QR images, a byte stream for the Bluetooth message format and encrypted snapshots in memory. Two clients contact the running API for setup and settlement only. The browser test enrolls a disposable device with a Node-generated signature and checks session revocation. The read-only ledger check reports aggregate counts across the whole test database. Counts increase as tests run. The [emulator experiment](../research/virtual-phones.md) also exercises Android process restarts and Room writes. Camera scans, radios and hardware key protection need physical phones.

## Two virtual phones without hardware

Use a Windows machine with Android emulator acceleration, the local SDK and Node 24. Run from the root in a fresh shell after starting the signed simulation API. Use the default lab trust profile. Check that the two emulator ports 5560 and 5562 are unused. On the first run install the emulator and AOSP API 31 system image locally if missing.

```powershell
. ./scripts/local.ps1
& "$env:ANDROID_HOME/cmdline-tools/19/bin/sdkmanager.bat" "--sdk_root=$env:ANDROID_HOME" emulator "system-images;android-31;default;x86_64"
./.tools/gradle-8.11.1/bin/gradle.bat -p android -PpeerLab=true :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug --max-workers=2 --offline
./scripts/virtual-phones.ps1 -Issuer "PUBLIC_FINGERPRINT_FROM_THIS_SERVER"
```

Replace the example with the public simulation issuer fingerprint printed on startup. The argument can be omitted for the local preview when its log is available. The runner starts two named read-only guests without snapshots, configures disposable screen locks and installs the wallet and separate instrumentation APK. Do not install the instrumentation APK on personal phones. Both accounts have disposable credentials. The runner shuts down its guests at the end. Disposable account and journal rows remain in the simulation database for audit.

The test runs the wallet activity, state machine, Android system credential prompt, Android Keystore, Room, QR encoding and decoding, and HTTPS reconciliation. The host copies PNGs between guests over ADB. It checks the QR bytes and purchase identity across process restarts. Airplane mode is enabled with Wi-Fi and mobile data disabled. The server port mappings are removed for the exchange. The host still has a debugging channel to each guest. This does not exercise a physical camera, a Bluetooth radio, a fingerprint sensor or hardware-backed key storage.

The [current acceptance run](../research/milestones.md) queues two purchases. It delays the first receipt, loses the second one, then verifies both journals and balances after reconnecting. The manual one-transfer procedure below is still useful for a first physical-device check.

For mobile accounts, set `$env:RELAY_MOBILE_LAB='true'` before running the script. The driver checks a wrong recipient before it attempts a secure BLE handoff of the request on guests reporting BLE support. The log distinguishes actual emulator delivery from unavailable Bluetooth. The driver then uses the original QR to exercise recovery. If several wallets are advertising, the first nearby request may belong to someone else. A failed number match cannot open the approval prompt. Scan the intended wallet’s QR instead.

For a separate paired Bluetooth Classic test, also set `$env:RELAY_PAIR_LAB='true'`. This mode targets the two disposable English AOSP 31 guests. Android Settings must show the same numeric code on both. The driver confirms the pair and checks that both guests saved the bond. Each phone selects the other bond. The test compares the hashes of the original request, payment and receipt against what actually crossed the socket. It reuses the same frames for QR checks and fails the paired run if any Bluetooth delivery is missing. Clear the flag to return to the LE probe.

## Enrollment in the demonstration

The [demo launcher](../submission/README.md#run-the-demonstration) sets `RELAY_ENROLLMENT_OTP_DIR` for a single local simulation process. Standard startup leaves this optional check off. Use a private, dedicated directory. On startup and during cleanup the service removes stale challenge files in that directory.

For manual enrollment of a new mobile device, compare the issuer fingerprint and check the matching file in `.tools/enrollment-inbox` privately. Each challenge file contains the last four mobile digits and the six-digit code. The emulator runner handles this automatically for disposable accounts. Do not record the screen, share the file or reuse real phone data. The code checks access to a lab inbox only.

A code applies to one owner, device and challenge. It expires after five minutes or five failed verification attempts. Issuance is limited to once per owner every 30 seconds. Success, replacement and service restart invalidate the previous code. After an interruption, recover a valid certificate with the same key or obtain a fresh enrollment challenge.

## Mobile number verification

Start with the [mobile account walkthrough](../../README.md#pay-a-nearby-mobile-number-offline). Existing mobile installations should refresh once while connected. Use the same local issuer on both phones. The receiver creates the invoice and the sender checks the requested amount before signing.

- On refresh, a successful clock checkpoint for an active enrolled device also returns M1. The simulation issuer signs the current certificate digest, a commitment to the registered number scoped to that certificate, and the issuance time. The server reads the number from its own profile table. The credential expires after 24 hours or sooner if the certificate expires. The wallet saves it inside the encrypted snapshot.
- The receiving device signs R2 over that proof, its certificate, the purchase ID, amount and time. The payer checks the issuer, certificate, device signature, expiry and typed number at review and again before signing. An approval is tied to the exact review, input and wallet revision. A mobile payer declines a plain R1. Legacy accounts and recovery of already signed evidence retain R1 support.
- For Bluetooth Classic, pair both phones in Settings. Compare the system pairing codes. In the wallet, choose the other phone on each side. The [secure RFCOMM socket](https://developer.android.com/reference/android/bluetooth/BluetoothDevice#createRfcommSocketToServiceRecord(java.util.UUID)) only sends to the selected bonded device. If using Bluetooth LE, select the nearby search on both. LE advertises a socket address with a generic request marker or a short reference to the preceding signed frame. The reference only selects a candidate.
- All transports use the same signed bytes. The original payment and grant consumption are saved together before sharing. A timeout leaves the saved frame available for QR or retry.
- The QR excludes plaintext phone numbers and names. A captured number commitment is susceptible to guessing. Use only disposable profiles. A match identifies the registered lab device at issuance. Offline wallets cannot establish current ownership, live sign-in or immediate revocation. A mismatch or timeout tells you nothing about whether the number is registered.
- The receiver records an accepted grant locally. Two isolated receivers cannot consult each other about a restored or compromised wallet. Reconciliation serializes competing claims for one allowance and quarantines the signing key on verified conflicts. Keep receipts until the issuer confirms the journal.

## Paired transport checks

On Android 12 or later, choose the matching paired device and **Classic** on both sides for the standard run. The sender approves the received request and the receiver accepts the received payment. A digest echo confirms delivery of a frame. Only a verified receipt establishes receiver acceptance.

**LE** beside a paired device uses GATT with [authenticated encryption](https://developer.android.com/reference/android/bluetooth/BluetoothGattCharacteristic#PERMISSION_READ_ENCRYPTED_MITM) and ordered chunks. **Search nearby with Bluetooth LE** uses the separate discovery and L2CAP path. If the paired link fails, switch to QR with the same saved evidence. The [strict LE experiment](../research/milestones.md#final-software-checks) remains open because the emulator rejected authentication.

## Prepare two phones

Run `./scripts/phones.ps1 preflight` to check the connected physical phones and reported capabilities before setup. This read-only check cannot verify radio performance or hardware key enforcement.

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

The helper installs the debug APK with app data retained and reverses only TCP port 8443 on each selected phone. It does not open a LAN port. It leaves other reverse mappings alone. Remove any previous test mapping to port 8080 before testing. Use trusted local machines only. Debugging access can compromise a device even when the app uses HTTPS. Do not use personal passwords, bank details or live credentials.

## Run a ₹150.75 transfer

1. On both phones choose **Two-phone transfer · Offline lab**. Create different disposable accounts using 3–40 lowercase letters, digits or underscores and 12–64 printable ASCII password characters. Compare the entire displayed issuer fingerprint on each phone with the server startup line. Stop if it differs. Enroll with screen lock or strong biometric confirmation.
2. On a fresh account choose **Reserve ₹500.00 offline**. Authorize the hold while connected. If interrupted, retry the saved reservation. Each authorization is single-use and expires within 24 hours. The sender's available amount falls from ₹5,000 to ₹4,500. For the first trial reserve only once. Later trials can use [several allowances](#multiple-payments-and-recovery).
3. Unplug both devices. Disable mobile data and Wi-Fi. For the Bluetooth trial leave Bluetooth on. The phone lab does not use the browser connection toggle.
4. On the receiver enter 150.75 and create a signed request. On the sender scan that request. Check the signed receiver alias and amount, then confirm with the device credential. The request window is ten minutes.
5. Read the signed payment on the receiver. Confirm the payer and amount. The receiver stores an authenticated receipt before presenting it. This remains a pending claim.
6. To test a lost receipt, close and reopen the sender app before reading it. Use the original receipt on the receiver. Either scan the QR on the sender or select **Share nearby** on the receiver, enter the displayed five-character code on the sender and choose **Read nearby**. The code selects a device. Authentication comes from the signed frames and pinned root. Check the same purchase ID on both phones.
7. Reconnect the receiver alone with `./scripts/phones.ps1 connect -Serial $phones[1]`. Sign back in if necessary. Keep the lab open for automatic sync or choose **Sync this purchase**. Reconnect the sender and sync the same purchase. If the sender missed the receipt altogether, the app checks the server without creating a new payment. Use **Check server for receipt** for an immediate check.
8. Check the journal ID in each account in [Operations](http://127.0.0.1:5174). The expected balances are ₹4,849.25 for the sender and ₹5,150.75 for the receiver. The remaining ₹349.25 returns to available funds in the settlement transaction. One debit and one credit must share a journal ID. Repeat sync must leave these balances unchanged.
9. Remove the test reverse mappings with `./scripts/phones.ps1 disconnect -Serial $phones` and disable USB debugging after testing. Sign out of the server sessions. Use **Revoke device** in Operations only on a designated test account for the revocation test. Revoking ends its sessions and blocks unsettled evidence from that device.

Record device models, Android versions, transport direction, interruption point, purchase ID, journal ID and the before/after simulated balances privately. Keep identifiers and raw proofs out of public reports.

Automatic checks start after eight seconds with the lab in the foreground and an active session. Network failures and a missing receipt double the wait up to two minutes. Invalid evidence and conflicting claims stop retries. If the activity moves to the background, an unlocked, signed-in app may continue checking existing signed evidence for up to two minutes while its process survives. It never signs new payments in the background or stores login tokens on disk. Reopen the app and sign in to resume after a process stop.

## Multiple payments and recovery

While connected, reserve up to three separate allowances. On a fresh account these are ₹500, ₹250 and ₹100. A payment consumes the smallest sufficient allowance. The app never splits a purchase between grants. Remaining change stays reserved until settlement. The maximum for each allowance drops to ₹250 after 12 hours and ₹100 after 20 hours. It never increases. These experimental thresholds are subject to the signed grant amount, balance and expiry. Six reservations in ten minutes pause issuance. A reported conflict or an expired open hold also pauses new reservations.

1. Unplug both phones. Complete the exchange through receipt acceptance. Use **Save pending and continue** on each. Repeat with different amounts. The receiver can queue up to ₹1,000 in total incoming claims. The combined queue holds eight signed exchanges per phone.
2. Select **Resume** on a queued entry to recover its original QR, payment or receipt. No new purchase ID is issued. Sync in a different order and compare each account's balance with Operations. A missing receipt permits a lookup only. Retry schedules are separate for each exchange.
3. If a request went unanswered for more than ten minutes, **Archive after expiry** preserves its ID and frees the screen. This is unavailable after signing or accepting a payment. The phone retains up to 50 recent history entries and 50 archived records.
4. In **Operations → Offline activity**, review open holds and security events. Flag a transfer or hold to open a case. Acknowledging a case records a review without posting money. Acknowledging a risk alert may resume issuance. This local owner interface does not provide independent adjudication.
5. After server expiry plus an hour for review, an eligible owner may explicitly close an unused grant. Check for a missing receipt and review the original evidence on both devices first. Open disputes block closure. A permanent decision and a new journal return the reserve together. The same grant can never both settle and close. The sender verifies a signed status before retiring an unresolved payment. The receiver must retain a rejected claim for review.

Use **Refresh balance** over USB after a reboot, a clock discrepancy or 24 hours. The server signs a fresh random challenge bound to the device, the time and any queried grant. New signatures require agreement with elapsed time and the boot counter. An older database revision than the separate local checkpoint stops the wallet. Restoring both copies together remains a risk. Never clear storage to recover from this condition.

## Device trust

Strict mode checks the [Android attestation schema](https://source.android.com/docs/security/features/keystore/attestation) for hardware-enforced origin tag 702 with [KeyMint GENERATED](https://android.googlesource.com/platform/hardware/interfaces/+/refs/heads/main/security/keymint/aidl/android/hardware/security/keymint/KeyOrigin.aidl) and rejects duplicate tags. The automated tests use synthetic certificate chains. A real device trust assessment remains necessary.

The default local lab accepts software keys and labels them **Unattested**. The optional strict profile requires three settings in the backend process.

- `RELAY_ATTESTATION_ROOTS` points to a trusted X.509 root bundle.
- `RELAY_ATTESTATION_STATUS` points to a local copy of the Android JSON revocation list updated within 24 hours. The lab does not fetch it. File age alone cannot authenticate a status list.
- `RELAY_ATTESTATION_SIGNER_SHA256` is the approved app signing certificate SHA-256 digest in hexadecimal. Use a trusted release record or a trusted local build verified with `apksigner verify --print-certs`. Do not obtain the expected digest from the enrolling phone.

Use separate simulation databases for the two trust profiles. Previously enrolled keys without matching evidence must enroll anew in the strict database. Software-only emulators should remain in the default lab.

During strict enrollment Android requests a certificate chain for the server's five-minute challenge. The backend checks the configured roots, serials, public key, nonce, hardware security levels, per-use authentication and locked verified boot. It expects one package named `dev.offlinecbdc.relay` with one approved signer and a direct attested leaf. Other layouts fail closed. The certificate serials, root digest, signer digest and earliest expiration support rechecking revocation and policy during renewal, grant issuance and new settlement. This does not measure the exact APK binary or continuously attest device state. The certificate tests use synthetic fixtures. See [Android attestation](https://developer.android.com/privacy-and-security/security-key-attestation) and the [key description format](https://source.android.com/docs/security/features/keystore/attestation).

**Renew certificate** requires the active device key and a one-time server nonce. **Prepare replacement key** is for a revoked device after resolving its outstanding evidence. Enroll a new test phone with the same disposable account if the old phone is lost. Revoke the lost device in Operations first. Keep the issuer private key safe. Issuer rollover requires a separate trust migration.

## State, accounting and API

|Stage|Durable evidence|Authority|
|---|---|---|
|Enroll|C1 certificate signed by the pinned lab issuer|Account, device ID, public key, expiry|
|Reserve|L1 device proof, G1 issuer grant and immutable hold journal|One device, one bounded purchase|
|Mobile credential|M1 signed by the issuer|Certificate digest, number commitment, issue time|
|Request|R1 signed invoice or R2 with M1|Receiver, amount, purchase UUID, issue time|
|Pay|P1 signed payment|Original request digest, payer certificate and grant|
|Accept|A1 receipt|Receiver signature over payment digest and time|
|Settle|S1 confirmation and immutable posting|Issuer signature over both proof references and the journal|

Bearer authentication scopes all routes below. POST bodies require Content-Length and have a 4 KiB bound except enrollment, which allows 32 KiB for the certificate chain. Do not place bearer tokens in URLs.

|Method and path under /api|Use|
|---|---|
|GET peer/issuer|Obtain the public issuer key during enrollment|
|POST peer/devices|Verify signed enrollment and bind the account to the device|
|POST peer/holds|Reserve an exact amount in integer paise for a device with a signed hold ID|
|POST peer/sync|Submit purchase, signed request, payment and receipt as one bundle|
|GET peer/purchases/{purchase}|Recover a signed settlement as a participant|
|GET peer/state|Read the current owner's balances, devices and last 50 peer postings|
|POST peer/devices/{id}/revoke|Revoke an owned device and invalidate all owner sessions|
|POST peer/devices/{id}/challenge|Obtain a one-time enrollment or renewal challenge|
|POST peer/devices/{id}/renew|Renew a device certificate using its current key|
|POST peer/devices/{id}/rotate|Retire an old key after dual approval by both enrolled keys. See the [review](../security/assessment.md).|
|POST peer/devices/{id}/checkpoint|Verify signed time, revocation and optional grant status|
|GET peer/operations|Read owner-scoped integrity checks, events, limits, holds and transfers|
|POST peer/disputes/{id}|Flag an owned hold or a confirmed purchase for review|
|POST peer/reviews/{event}/ack|Record an acknowledgment without moving funds|
|POST peer/holds/{id}/close|Close an expired grant after review and return its existing closure journal on retry|
|POST logout|Invalidate only the caller's session|

PostgreSQL locks both account owners in UUID order, then locks the grant and rechecks revocation, expiry and reserved value. Unique constraints on purchase, grant and payment reject competing spends. Both sides of a peer journal are projections of one immutable row. Unused reserve is released within the same transaction. Controllers never post funds. The service signs a settlement response after commit. Duplicate evidence retrieves the original journal.

## Security boundaries

- The shared verifier uses SHA-256 and P-256 ECDSA through standard JCA APIs. The issuer signs both device certificates and spending grants. The phone requires a separate Android Keystore signature operation for each confirmation, gated by the system credential or a strong biometric. Hardware backing is device-dependent and has not been remotely attested. See [Android Keystore](https://developer.android.com/privacy-and-security/keystore) and [biometric authentication](https://developer.android.com/identity/sign-in/biometric-auth).
- Each phone has one visible exchange and a durable queue. Room stores an AES-256-GCM encrypted snapshot with its revision authenticated. The version check rejects competing writes. The outgoing proof is displayed only after the database write succeeds. A history of completed IDs rejects local replay. A failed or partial read cannot authorize another payment.
- The same bounded payload travels by QR or [secure LE L2CAP](https://developer.android.com/reference/android/bluetooth/BluetoothDevice#createL2capChannel(int)). Sharing is user-initiated, foreground-only and times out after one minute. QR payloads are signed and visible to bystanders. Use disposable aliases. BLE link encryption does not make a compromised endpoint trustworthy.
- **Residual risk** A malicious or restored phone can present different claims against a copied authorization before either receiver reconnects. Only one settles. A receiver cannot safely treat offline acceptance as final credit. A valid signature proves control of a key, not the absence of a competing payment. Device clocks, enrollment identity, revocation freshness, backup rollback and key compromise require further work.
- Unresolved claims remain provisional. No local timeout releases money. Do not clear storage, replace the purchase ID or regenerate the issuer key to recover from a timeout. This lab cannot be used for live funds.
