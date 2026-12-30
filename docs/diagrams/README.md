# Offline-CBDC diagrams

**Black-and-white edition** · [Four-page PDF](black-and-white/Offline-CBDC-Diagrams-BW.pdf) · [Editable source](black-and-white/Offline-CBDC-BW.drawio) · [PNG and SVG files](black-and-white/)

[Four-page PDF](Offline-CBDC-Diagrams.pdf) · [Editable diagrams.net file](Offline-CBDC.drawio)

Open the source in [diagrams.net](https://app.diagrams.net/) using **File → Open From → Device**. Choose a tab for each figure. The text, shapes and connectors are editable. Use the 3200 × 2000 PNGs for presentations or the vector SVGs for scalable figures.

| Figure | What to explain | Exports |
|---|---|---|
| 01 · Block diagram | How the website, local issuer, two phones and ledger work together. | [PNG](01-block.png) · [SVG](01-block.svg) |
| 02 · Workflow | Enrollment, authorization, signed handoff, missing receipt and reconciliation. | [PNG](02-workflow.png) · [SVG](02-workflow.svg) |
| 03 · Use cases | The shared wallet user role and the actions specific to each participant. | [PNG](03-use-cases.png) · [SVG](03-use-cases.svg) |
| 04 · Architecture | Browser and Android clients, local API ports, service responsibilities and PostgreSQL persistence. | [PNG](04-architecture.png) · [SVG](04-architecture.svg) |

## Scope and evidence

The figures cover the signed, nearby mobile-number payment in the local simulation at revision `011bc94`. A payer matches the entered digits against a recent signed credential. This check cannot prove SIM ownership or current online presence. The receiver signs the request (R2), the payer signs the payment (P1) and the receiver signs the receipt (A1). QR can carry the same saved evidence if the paired Bluetooth connection fails.

The workflow follows an accepted payment with two possible receipt outcomes. Invalid evidence cannot authorize receipt creation. A payer missing a receipt can retrieve the issuer-confirmed result once the receiver has synchronized. The issuer can commit only one winning claim per grant. The receiver’s offline acceptance remains provisional until then.

Bluetooth Classic and QR were exercised on two Android emulators. Physical radio and camera behavior remain unverified. The separate paired Bluetooth LE test did not pass authentication. The diagrams show the demonstrated paths. All funds are simulated.

## Visual references

The original figures use stage labels and functional grouping informed by public SIH submissions, including [Cannon Crew, 2024](https://github.com/Vaibhav77r/SIH-PPT-S/blob/main/SIH-2024-Winning-PPT.pdf) and [AlgoSapiens, 2025](https://github.com/Vaibhav77r/SIH-PPT-S/blob/main/SIH2025%20Winning%20Presentation%20_%20AlgoSapiens.pdf). The use cases follow [diagrams.net UML notation](https://www.drawio.com/docs/diagram-types/uml/use-case-diagrams/). The architecture groups software by responsibility and labels connections, following the [C4 container view](https://c4model.com/diagrams/container) as a reference.
