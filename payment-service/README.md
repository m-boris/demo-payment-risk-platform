# payment-service

Users, payment methods and payments. A new payment is saved as `PENDING` and sent to the risk service through Kafka (`payment_topic`).

## Configuration

| Variable | Required | Purpose |
|---|---|---|
| `JWT_ISSUER_URI` | yes | OpenID Connect issuer whose JWTs callers send. The service doesn't start without it. |
| `PAYMENT_TOPIC_NAME` | no | Kafka topic for new payments (default `payment_topic`). |
| `app.instance-name` | no | Recorded on the approvals this instance sends (default: the hostname in Docker, otherwise a random UUID). |
| `app.approval.poll-interval` | no | How often due approvals are processed (default `10s`). |
| `app.approval.batch-size` | no | The most approvals read per run (default `100`). |
| `app.approval.max-attempts` | no | Sends before giving up, including the first (default `6`). |
| `app.approval.fast-attempts` | no | How many of those sends belong to the fast phase (default `3`). |
| `app.approval.fast-retry-delay` | no | Wait between fast sends, and after a failed send (default `3m`). |
| `app.approval.slow-retry-delay` | no | Wait after the last fast send and after each later one (default `2h`). |
| `app.approval.send-timeout` | no | How long to wait for Kafka to accept a message (default `10s`). |
| `app.approval.release-max-tries` | no | Tries to record a failed send (default `3`). |
| `app.approval.stuck-alert-after` | no | A failed send of a payment older than this is logged as an error (default `24h`). |

## Approval flow

Each payment has one `payment_approval` row, created in the same transaction.

| Status | Meaning |
|---|---|
| `WAITING_FOR_SENDING` | Not sent yet, or the last send failed. |
| `SENT_FOR_APPROVAL` | Claimed for sending, then waiting for a decision. |
| `APPROVED`, `DENIED` | Final: the risk service decided. |
| `APPROVAL_FAILED` | Final: no decision after all sends. The payment is `REJECTED`. |

`ApprovalSender` claims a row with a version check, commits, and then sends the message. If Kafka fails, it gives the attempt back and tries again 3 minutes later. If that update fails too, the attempt stays counted, and the row is sent again when its next attempt is due. Rows are never deleted: they record how each payment was approved.

## API rules

- Every endpoint except `GET /currency/**` and the API docs (`/swagger-ui/index.html`) needs `Authorization: Bearer <jwt>`.
- The token's subject is the caller. `POST /user` creates the caller's user (one per subject). Payments are always made by the caller, from one of the caller's own payment methods.
- Callers only see payments they made or received.
- `statusReason` says why a payment was accepted or rejected. It is null while the payment is `PENDING`.
- `POST /payment/init` accepts an optional `Idempotency-Key` header. A retry with the same key and body returns the original payment; the same key with a different body returns 422.
- Card and account numbers are exchanged for a provider token (`CardTokenizer`). Only the token and the last 4 digits are stored and returned. `LocalCardTokenizer` is a stand-in that discards the number; replace it with a real provider.
- Errors are `application/problem+json` (RFC 9457).

## Tests

`mvn test` starts Postgres and Kafka with Testcontainers, so Docker must be running.
