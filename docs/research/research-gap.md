# A testable recovery question
Under identical failures after merchant persistence, does retransmitting a receipt over an alternate bearer reduce the fraction of purchases still uncertain at a fixed deadline, without increasing duplicate postings or outstanding exposure?

Separate delivery from settlement. A timeout can hide a successful commit. Compare same-channel retry against switching transports with identical budgets and retry windows, then vary the limit policy independently. Include purchases where neither channel returns. Treat late provider capture as a competing outcome. A protocol that simply declines more requests may appear safer. Report completion and rejection together.

The cited work covers offline trust and retry safety, and BeyondNet already stores and recovers receipts. This review does not establish absence of prior cross-channel designs.
