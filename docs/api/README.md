# Local simulation API

For a new mobile device, call authenticated `POST /api/peer/devices/{id}/challenge`. The response contains `nonce`, `strict` and `codeRequired`. When `codeRequired` is true, include that UUID as `nonce` and the six-digit string as `code` with the signed `proof` in `POST /api/peer/devices`. Keep leading zeros. The [lab inbox](../architecture/phone-transfers.md#enrollment-in-the-demonstration) delivers the code outside HTTP. When `strict` is true, include the nonce and attestation `chain` even if no code is required. A retry for an existing valid device with the same key can recover its certificate.

GET /api/mode identifies the active service. SIMULATION provides the routes below. See [merchant test checkout](checkout.md) for RAZORPAY_TEST. Each mode has separate account and session access.

The [two-phone lab](../architecture/phone-transfers.md) adds issuer-backed simulation certificates, single-use reservations and cross-account posting under /api/peer. POST /api/logout invalidates the current bearer session in either mode.

Start with a fresh isolated database. [Swagger UI](http://127.0.0.1:8080/swagger-ui.html) and [OpenAPI](http://127.0.0.1:8080/v3/api-docs) describe the JSON schema. POST /api/register or /api/login with username (3–40 lowercase letters, digits or underscores) and a throwaway password (12–64 printable ASCII). Both return a token. Send Authorization with Bearer followed by that token. Sessions last 30 minutes. Local login and registration share a 30 per minute limit.

|Method and route|Body / result|
|---|---|
|POST /api/devices/{uuid}|Record simulated device for the current account|
|POST /api/reserve|id and device UUIDs, paise. Retain id across retries|
|POST /api/payments|purchase and authorization UUIDs, integer paise, channel BLE or QR. Returns persistent intent UUID|
|POST /api/payments/{intent}|operation ACCEPT, ACCEPT_LOSE_ACK, RECOVER, SYNC or REFUND plus channel. Returns current row. SYNC after acceptance is allowed without payer ACK|
|GET /api/state|Consistent snapshot including balances, grants, terminal, payments, audit events and journals|

400 invalid request, 401 authentication required, 409 state or policy conflict, 429 login throttled. Check X-Request-Id. The channel is a simulation label. The authenticated owner controls both actors. Treat state as sensitive. No bearer credentials in URLs.
