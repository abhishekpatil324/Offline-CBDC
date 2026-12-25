# Deferred settlement under intermittent connectivity
## A bounded study of RELAY's offline payment protocol

**Working paper · Reproducible simulation · December 2026**

### Abstract

RELAY separates the exchange of signed payment evidence from final ledger credit. This study asks how reducing an offline allowance over time affects payment availability and whether transaction recovery can preserve a single financial outcome under competing claims. In a uniform simulation, the mean usable limit of a ₹500 allowance was ₹350. A finite two-recipient model admitted no double decision across 108 reachable states. In Android emulation, two payments survived process restarts and different receipt-loss patterns. These observations concern synthetic balances. They establish neither field reliability nor a realized reduction in fraud.

### Context and questions

Disconnected recipients have no shared view of recent spends. The design therefore limits exposure at reservation, preserves evidence during interruptions, and treats an offline receipt as provisional. The [project literature review](literature-review.md) and [bibliography](references.bib) discuss earlier approaches including [PayOff](https://arxiv.org/abs/2408.06956) and [a risk framework for offline payments](https://doi.org/10.17016/FEDS.2025.105). This study evaluates one implementation. It does not compare against a running bank system or claim priority.

1. How many requests stay eligible if an outstanding allowance shrinks with age?
2. Can the abstract protocol reach two terminal decisions for a single allowance?
3. After interruption, can the sender learn the committed journal without recreating a purchase?

### Method

The [reproduction log](milestones.md) links the code, commands and test boundaries. The policy experiment uses the same Java limits as the Android and Spring implementations. An ordinal score takes the larger of 35 times open allowances and 17 times recent reservations, capped at 99. A blocking event, three open allowances or six recent reservations yields 100. Scores below 34, below 68, below 100 and at 100 allow at most ₹500, ₹250, ₹100 and ₹0 respectively. The score represents exposure tiers. It is not a calibrated probability. All 56 combinations of zero through three open grants, zero through six recent reservations and the blocking flag were checked for monotonicity.

For each initial amount, a fixed baseline retained that amount for 24 hours. The adaptive rule reduced the upper bound to ₹250 at hour 12 and ₹100 at hour 20 without increasing any smaller grant. Both rules expired at hour 24. Each whole hour from 0 to 23 used the same 500 synthetic requests of ₹1 through ₹500 in ₹1 steps. Each request was evaluated independently against an unspent grant. An additional expiry check used hour 24.

|Initial grant|Fixed eligible requests|Adaptive eligible requests|Mean hourly adaptive cap|Loss of eligibility relative to fixed|
|---|---:|---:|---:|---:|
|₹500|12,000|8,400|₹350|30%|
|₹250|6,000|5,400|₹225|10%|
|₹100|2,400|2,400|₹100|0%|

The largest grant loses 3,600 eligible amount-hour combinations. This quantifies a user cost alongside the lower ceiling. It cannot predict real declines or fraud losses. The grid gives equal weight to every amount and hour. A maliciously restored clock or key can also undermine an offline policy.

### Finite-state safety check

The [executable model](../../scripts/PolicyStudy.java) tracks two competing recipients, local acceptance, delivered receipts, confirmed outcomes, sender knowledge and three grant phases. It explores the reachable graph to a fixed point. Timeouts, restarts and exact replays preserve financial state. Both recipients may accept. Only a server decision creates credit. Expiry can lead to reviewed closure if neither recipient won.

The model checks that a grant has at most one winning recipient or one closure, that a winner has accepted evidence, that confirmed knowledge refers to an actual winner, and that a terminal outcome cannot disappear. It also checks that a lookup transition exists after settlement. The run visited 108 distinct states and 510 transitions including repeats. A negative control relaxed the winner exclusion and was rejected for multiple decisions.

This is an exhaustive check of the defined small model. A transition that permits recovery does not guarantee eventual delivery. The model abstracts away signatures, malicious key use, storage corruption, network schedules and database implementation. The competing-claim, rollback and revocation integration tests exercise those boundaries separately with selected fixtures.

### Implementation evidence

|Condition|Observable result|
|---|---|
|Signed exchange with a temporarily missing receipt|The sender reproduced the same QR after restart.|
|Second exchange with no receipt delivered to the sender|An authenticated lookup recovered the receiver's settlement after reconnection.|
|Simultaneous competing claims|The server committed one winner. A confirmed conflict disabled new issuance for that key.|
|Reporting worker rollback|A later worker delivered one local projection without changing the journal.|
|Point-in-time restore and standby promotion|The named target retained 1,001 simulated transfers. The promoted copy retained 1,002.|

The [fresh and repeated request tests](milestones.md) cover separate workloads. Repeat processing avoids some work required on first settlement. The test data do not warrant a speed claim about an alternative payment network.

### Limits and next experiments

The untested conditions include real cameras and radios, hardware attestation, physical device rollback, battery restrictions, multi-host failures and regulated funds. A copied grant can still mislead two disconnected recipients. Compare the policy against consented transaction distributions, vary the interval before synchronization, repeat each workload on independent machines and measure the fraction of accepted claims that later enter review. Report confidence intervals and the cost of declined valid purchases before reconsidering the policy thresholds.
