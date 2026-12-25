# Two Android emulator acceptance test

This report records the original one-purchase trial. The [latest runner](milestones.md) adds a second purchase, a permanently missing receipt and background recovery.

The test uses two independent AOSP Android 12 x86_64 guests on Windows with WHPX. Each runs the debug wallet and a separate test APK. The Android environments use their own Keystore and Room database. The API uses PostgreSQL, the default simulation issuer and loopback HTTPS. Every account and amount is synthetic.

## Repeat the experiment

Use the [project-local startup and emulator commands](../architecture/phone-transfers.md#two-virtual-phones-without-hardware). Run the wallet and instrumentation builds after starting the issuer. The test expects its public fingerprint. Keep test passwords, PINs, images, device IDs and keys private. The browser and Razorpay SDK are outside this flow.

|Step|Evidence checked|
|---|---|
|Provision|Fresh guest identity, disposable lock and distinct enrollment on each side. The Android prompt authorizes enrollment and a sender reservation of ₹500.|
|Disconnect|The driver enables airplane mode, disables Wi-Fi and mobile data, removes the API reverse mappings and checks the guests have no default route.|
|Request|The receiver signs a ₹150.75 request. The Android test renders a QR PNG and the host transfers those bytes to the sender.|
|Tamper|The driver changes the decoded signed amount from ₹150.75 to ₹150.76. The wallet rejects the request without starting approval or changing the sender's state.|
|Cancel|The app cancels the system signing prompt using Android's cancellation signal. The test requires a cancellation callback, no payment and an intact allowance.|
|Send|The sender decodes the original PNG, verifies the receiver and amount, confirms with Android and consumes one authorization.|
|Accept|The other guest reads the payment and signs a pending receipt.|
|Lose receipt|The driver withholds the receipt, stops the sender process and starts a fresh process. The restored payment PNG matches the original byte for byte.|
|Restore receipt|The sender reads the original receipt. All exchanges retain the same purchase reference.|
|Settle|The receiver regains its loopback mapping before the sender. Each reads the same journal. Final available balances are ₹4,849.25 and ₹5,150.75.|

## Generated QR regression

A randomized signed transfer test intermittently failed to locate a QR code on an exact square raster. To isolate image detection from signing and recovery, run this after Gradle has populated the local cache.

```powershell
. ./scripts/local.ps1
$zxing = (Get-ChildItem -Recurse .tools/gradle/caches/modules-2/files-2.1/com.google.zxing/core -Filter core-3.5.3.jar | Select-Object -First 1).FullName
java.exe -XX:ActiveProcessorCount=2 -Xmx144m --class-path "$zxing" scripts/CheckGeneratedQr.java
```

With ZXing 3.5.3, the default finder missed one of 120 deterministic 900 × 900 images at seed 58. Reading the same images with `PURE_BARCODE` recovered all 120 strings exactly. The JVM and instrumentation tests use this hint only for square computer-generated images. The Android camera scanner remains unchanged. This measurement says nothing about scanning speed or reliability in real lighting.

## Boundaries

This exercises the Android payment model through instrumentation on a real Android runtime. It automates the Android screen-lock prompt using disposable emulator PINs. The ADB connection supplies the test controls and the image transport. The host never sends a new payment on the sender's behalf during the disconnected interval. This is neither an optical QR scan nor a test of BLE, physical secure hardware, fingerprint sensors or resistance to a fully compromised Android system.

The test APK is separate from the customer application. The emulator script shuts down the guests after the run. A failed run can leave a synthetic reservation or case visible to that test account. Use the same review and expiry rules as other simulated transfers. Never change a purchase ID to retry.
