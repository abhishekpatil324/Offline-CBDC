# Design decisions
1. One Java 21 / Spring Boot process with one PostgreSQL write boundary. A broker or blockchain would add more recovery boundaries before we have evidence of a throughput problem. Flyway owns the schema. Use explicit SQL for balance locks and JPA for ordinary reads where useful.
2. Separate server settlement from phone evidence. A merchant can record an acceptance offline. Only a committed journal makes incoming funds spendable. Uncertain funds stay reserved.
3. A purchase maps to a durable intent. Transport sessions can change freely. A new financial attempt requires authoritative final failure with no possibility of late capture. A provider timeout or a single failed payment on a still-open order is insufficient.
4. Integer paise throughout. One transfer has two equal and opposite legs. Apply compensating transfers for corrections. Separate simulated money, gateway orders and any future issuer product.
5. Local simulation first. Hardware-backed enrollment, encrypted phone persistence and measured two-phone recovery require separate evidence. No legal equivalence to RBI, UPI or CBDC issuance.
6. Offline-CBDC is the repository and academic project name. RELAY is the product identity.
