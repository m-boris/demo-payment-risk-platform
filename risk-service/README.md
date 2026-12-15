# risk-service

Consumes new payments from Kafka (`payment_topic`), scores each one, and records the decision in the database it shares with payment-service.

## Decision flow

A decision updates two tables in one transaction:

1. `payment_approval` becomes `APPROVED` or `DENIED`, but only if it is still open (`WAITING_FOR_SENDING` or `SENT_FOR_APPROVAL`).
2. `payment` becomes `ACCEPTED` ("Approved by risk engine") or `REJECTED` ("Denied by risk engine").

payment-service sends a payment again if it gets no decision, so the same payment can arrive more than once. The first decision wins. Duplicates, and decisions that arrive after payment-service has given up, are logged and ignored.

payment-service owns the tables and creates them, so start it first on an empty database.

## Tests

`mvn test` starts Postgres with Testcontainers, so Docker must be running.
