# APRR v0

Input is a constant-size evidence snapshot. Output is one action, a reason code and an offline cap. Prices are positive paise.

1. Unknown provider outcome → wait. Settled → fetch prior outcome. Previously sent or accepted → recover if a receipt and bearer exist, else hold. Do this before checking spending permission.
2. For new or definitively failed purchases, check device eligibility and customer confirmation. Prefer stable reachable online service at or below the latency budget.
3. Otherwise require at least one local bearer, a valid age, no conflict and fewer than eight pending intents.
4. Compute L = min(reserve, device remaining, terminal remaining, cap). In the demonstration policy cap is 50,000, halved after 12 hours or four pending purchases. Reject age ≥24 hours. Permit amount ≤ L. Prefer BLE if both are present.

Time and extra space are O(1) after evidence collection. Policy is a Java record. These are experiment parameters. Device history, clock confidence, revocation freshness, request velocity and additional authentication still need calibration. The simulation API takes offline paths with a fixed pre-authenticated context. Provider final failure must eventually come from a validated adapter.
