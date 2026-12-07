# Upgrade plan: 2020 to 2026

Review date: 2026-12-07

## Summary

The design still holds up: save a `PENDING` payment, publish it to Kafka, let a risk service decide. The platform is out of date, and there are security and correctness problems to fix.

Neither service compiles on JDK 21, because the old Lombok from Spring Boot 2.2.4 can't run on it. The other findings come from reading the code, not from running the services.

## 1. Fix first

- [ ] `POST /user` accepts a client-supplied `id`, so a caller can overwrite an existing user. Use request DTOs without `id`.
- [ ] Responses include full card and account numbers. Store a provider token and last 4 digits only.
- [ ] No authentication, and no check that the payment method belongs to the payer. Add Spring Security (OAuth2/JWT) and an ownership check.
- [ ] No input validation (negative amounts, unsupported currencies, paying yourself). Add Bean Validation and domain checks.
- [ ] A failed Kafka send can leave a payment `PENDING` forever. Use a transactional outbox.
- [ ] A client retry creates a second payment. Support an `Idempotency-Key` header.
- [ ] `"NIS"` isn't an ISO 4217 code. Use `"ILS"`.
- [ ] Wrong status codes: duplicate user returns 208, missing payment 400, missing user 204. Return 409 and 404 with `ProblemDetail`.
- [ ] The catch-all handler exposes exception messages as 400. Return a generic 500.

## 2. Upgrade the platform

| Now | Move to |
|---|---|
| Java 11 | Java 25 (LTS) |
| Spring Boot 2.2.4 | 4.2.0 |
| Springfox | springdoc-openapi 3.x (delete `SwaggerConfig`) |
| MapStruct 1.3.1 | 1.6.3, or records with hand-written mapping |
| `javax.*` | `jakarta.*` |
| Kafka with ZooKeeper | Kafka 4.x |

Watch for:

- Change `@OneToOne` to `@ManyToOne` in `PaymentEntity`. Newer Hibernate adds unique constraints for one-to-one.
- `PagingAndSortingRepository` no longer includes `save` or `findById`. Use `JpaRepository`.
- Remove `PostgreSQL9Dialect`, and expect changes from Jackson 3.
- Drop `spring-rabbit-test` and the pinned `jackson-databind` and `commons-lang3` versions.

## 3. Modernize the design

- **Service boundary:** the risk service should publish a `RiskAssessed` event instead of updating the payment table.
- **Messaging:** add retries and a dead-letter topic, and key messages by payment ID.
- **Risk logic:** replace the random score with rules (amount, velocity, new payee) and store the reason.
- **Database:** replace `ddl-auto=update` with Flyway.
- **Tests:** use Testcontainers and Awaitility instead of a hand-started server and `Thread.sleep`.
- **Tooling:** add Docker Compose, CI and a real README.
- **Observability:** add Actuator and OpenTelemetry.
- **Style:** constructor injection, records for DTOs, `Instant` instead of `Date`.
- **Build:** give each POM its own artifact ID, and add the Spring Boot Maven plugin to the risk service.

## Suggested order

1. Add Testcontainers tests for current behavior, on a temporary JDK 11.
2. Upgrade to Spring Boot 3.5, then to 4.2 and Java 25.
3. Fix section 1. If the app is reachable by others, do this first.
4. Add the outbox, events and risk rules.
5. Finish the README and CI.
