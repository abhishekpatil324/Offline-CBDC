# RELAY security review

This is an engineering self-assessment for the local simulation. The review uses the [OWASP mobile control groups](https://mas.owasp.org/MASVS/) and [transaction authorization guidance](https://cheatsheetseries.owasp.org/cheatsheets/Transaction_Authorization_Cheat_Sheet.html) to organize controls and open questions. It carries no certification or independent penetration-test result.

## Trust boundaries

The enrolled sender and receiver each control a device key. The receiver cannot consult other wallets during an offline exchange. The issuer certifies devices and spending allowances. It never gives the app an issuer signing key. The settlement service alone can turn a valid claim into spendable simulated value. The local database enforces immutable entries and a single final outcome. The reporting worker receives journal identifiers and never posts money. Desktop HTTP, emulator debugging access and the database administrator belong to a trusted workstation. A compromised host is outside this experiment.

## Threats and controls

|Asset and risk|Control and evidence|Remaining exposure|
|---|---|---|
|Approval of the wrong transaction|The Android prompt binds wallet revision, exact candidate, displayed review, reservation limit and issuer. A changed or cancelled operation or one at least 90 seconds old fails. The signer must be the operation returned by the prompt. See `credentialApprovalIsSingleUseAndBindsTheReview`.|A compromised OS can misrepresent the display.|
|Copied authorizations|Each receiver checks its queue and encrypted grant history before acceptance. Recently accepted IDs survive reconciliation. A signed competing claim locks further issuance and renewal for the sender key. Acknowledgment cannot clear that lock. See `quarantinedKeyCannotObtainNewAllowanceAfterAcknowledgement`.|Two independent offline receivers can still both accept. Only the first eligible claim can settle. Already issued grants stay subject to settlement checks.|
|Device replacement|A unique registered public key, expiring challenge, enrolled successor, two signatures, no unresolved outgoing grant and owner lock gate rotation. Session invalidation and key retirement commit together.|The service cannot see unsent incoming claims. Drain both devices before rotation. An enrolled successor is already a device under the lab enrollment policy.|
|Rollback and interrupted refresh|The app rejects a missing revision floor on a noninitial snapshot, verifies encrypted state and invalidates its clock anchor until all grants refresh. Tests cover signed time boundaries and restart.|A complete restoration of all local state can evade the revision comparison. The app cannot guarantee hardware monotonicity.|
|Credential disclosure and transport|The app checks the provisioned loopback certificate, refuses redirects and bounds replies. The bearer remains in memory. Login attempts use a bounded body and perform a password hash comparison even for unknown aliases.|A local account or debugger can access the desktop. Request throttling is shared across the lab.|
|Stored data|Room snapshots use authenticated encryption. Receiver grant IDs expire after the grant window plus a clock margin. Updates fail closed above 4,096 recent IDs. The lab disables backup and protects the payment activity from screenshots.|The disk still contains encrypted records. The lab does not verify deletion from flash or malicious backups.|
|Missing or altered history|An immutable per-owner SHA-256 chain covers each security event, including its timestamp and review flag. The ledger auditor checks chain links, ordinal gaps and delivery records. Acknowledgment adds an event.|The initial migration seals the history as found. A privileged administrator who replaces all records and digests, or removes a complete suffix including events, cannot be detected without an independent anchor. Review rows are separately append-only.|
|Repeated or lost final notifications|A final-decision trigger creates one outbox entry. A worker claims up to 100 with row locks and skip-locked semantics. The projection and delivery marker commit together. A rollback reopens the work. See `committedDecisionDrainsOnceAndRollbackProducesNoMessage`.|Only local reporting is supported. External systems would need their own idempotent consumer.|
|Visibility and dependencies|Aggregate metrics omit tokens, identities and evidence. CI uses read-only permissions and pinned actions. The local build runs a dependency audit and Android lint.|Metrics are optional and available to local processes when enabled. A clean dependency scan is limited to its processed packages and available advisories.|

## Rotation and incident recovery

For planned rotation, finish or resolve incoming claims on both devices, settle or close outstanding holds and independently enroll the successor on the same account. Confirm the intended IDs and issuer fingerprint. Get a fresh challenge from `POST /api/peer/devices/{old}/challenge`. Both devices sign the identical ASCII body returned by `PeerProof.rotation(old,next,nonce,issuer)`. Submit the two signed frames as `retire` and `activate` with `successor` and `nonce` to `POST /api/peer/devices/{old}/rotate`. This lab API has no new screen. The signed request may be retried unchanged after a fresh login. The previous device is revoked and its key remains linked to history. The root issuer and TLS keys do not rotate with it.

For a lost key use revocation. Preserve the original purchase identities and evidence. Acknowledge alerts only after reviewing the underlying claim. There is no administrator shortcut that converts a disputed receipt into money. The strict hardware profile still needs real devices and an authenticated revocation-list distribution process.

## Reproduction

Run the tests and [engineering experiments](../research/milestones.md) on an isolated localhost database. Review the issuer fingerprint privately. Keep sensitive logs, test passwords, exported data, generated APKs and keys outside version control. The monitoring stack is a separate disposable simulation.
