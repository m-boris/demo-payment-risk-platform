# payment-service

Users, payment methods and payments. A new payment is saved as `PENDING` and published to Kafka (`payment_topic`) for the risk service.

## Configuration

| Variable | Required | Purpose |
|---|---|---|
| `JWT_ISSUER_URI` | yes | OpenID Connect issuer whose JWTs callers send. The service doesn't start without it. |
| `PAYMENT_TOPIC_NAME` | no | Kafka topic for new payments (default `payment_topic`). |
| `app.outbox.retention` | no | How long published outbox messages are kept before deletion (default `7d`). Unpublished messages are never deleted. |
| `app.outbox.cleanup-cron` | no | When the cleanup runs (default `0 0 * * * *`, hourly). |

## API rules

- Every endpoint except `GET /currency/**` and the API docs (`/swagger-ui/index.html`) needs `Authorization: Bearer <jwt>`.
- The token's subject is the caller. `POST /user` creates the caller's user (one per subject). Payments are always made by the caller, from one of the caller's own payment methods.
- Callers only see payments they made or received.
- `POST /payment/init` accepts an optional `Idempotency-Key` header. A retry with the same key and body returns the original payment; the same key with a different body returns 422.
- Card and account numbers are exchanged for a provider token (`CardTokenizer`). Only the token and the last 4 digits are stored and returned. `LocalCardTokenizer` is a stand-in that discards the number; replace it with a real provider.
- Errors are `application/problem+json` (RFC 9457).

## Tests

`mvn test` starts Postgres and Kafka with Testcontainers, so Docker must be running.
