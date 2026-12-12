# Demo Payment & Risk Platform

A small payment platform made of two Spring Boot microservices that talk through Kafka and share a PostgreSQL database. A user starts a payment, and a separate risk engine decides whether to accept or reject it.

## Background

I (Boris Freidberg) originally built this project in 2020 as part of Intuit's recruitment process. The assignment tested my ability to work with Spring Boot, Kafka and a SQL database. There were no LLM coding assistants back then, and it took me about five hours to build. Intuit approved publishing the project on GitHub.

In 2026 I used [Claude Code](https://claude.com/claude-code) to review and analyze the project. Together we brought it up to 2026 standards: a current platform, security fixes and automated tests. The review and the work that came out of it are tracked in [upgrade-project-from-2020-to-2026.md](upgrade-project-from-2020-to-2026.md).

## Architecture

```mermaid
flowchart LR
    client([API client])
    idp([OpenID Connect<br/>issuer])

    subgraph platform[Demo Payment & Risk Platform]
        payment[payment-service<br/>:8081]
        risk[risk-service]
        kafka[[Kafka<br/>payment_topic]]
        db[(PostgreSQL)]
    end

    client -- "REST + JWT" --> payment
    idp -. "signing keys" .-> payment
    payment -- "users, payments,<br/>approval tracking" --> db
    payment -- "publishes new payments" --> kafka
    kafka -- "consumes" --> risk
    risk -- "records the decision" --> db
```

| Service | Responsibility |
|---|---|
| **payment-service** | REST API for users, payment methods and payments. Saves each new payment as `PENDING`, sends it for approval through Kafka, and sends it again if no decision arrives. |
| **risk-service** | Listens on `payment_topic`, scores each payment, and moves it from `PENDING` to `ACCEPTED` or `REJECTED`. |

### Payment flow

```mermaid
sequenceDiagram
    actor Client
    participant P as payment-service
    participant DB as PostgreSQL
    participant K as Kafka
    participant R as risk-service

    Client->>P: POST /payment/init (JWT, optional Idempotency-Key)
    P->>P: validate request, check the payment method is the caller's
    P->>DB: one transaction: insert payment (PENDING) + approval (WAITING_FOR_SENDING)
    P-->>Client: payment id
    loop every 10 s
        P->>DB: read approvals that are due
        P->>DB: claim each one if its version is unchanged (SENT_FOR_APPROVAL)
        P->>K: send to payment_topic (key = payment id)
        opt Kafka failed
            P->>DB: give the attempt back (WAITING_FOR_SENDING)
        end
    end
    K->>R: payment message
    R->>R: calculate risk score
    R->>DB: one transaction: approval APPROVED or DENIED + payment ACCEPTED or REJECTED
    Client->>P: GET /payment/{id}
    P-->>Client: payment with its final status and reason
```

How the design handles failure:

- **Approval tracking:** the payment and its `payment_approval` row, which holds the Kafka message, are saved in the same database transaction. If Kafka is down, the message waits in the database and is sent once Kafka recovers. Failed sends don't count as attempts.
- **Optimistic locking:** an instance claims a row by updating it only if its `version` is unchanged, and commits that before sending. Several instances can run without sending the same attempt twice, and no lock is held while waiting on Kafka.
- **Retries:** a payment with no decision is sent 6 times in total: 3 sends 3 minutes apart, then 3 sends 2 hours apart. Two hours after the last one it is `REJECTED` with the reason "No decision from risk engine", so no payment stays `PENDING` because the risk service never answered.
- **At-least-once delivery:** a message can arrive twice. The risk service only applies a decision while the approval is still open, so the first decision wins.
- **Kafka retention:** the payment service creates `payment_topic` itself, with a 7-day retention (`app.kafka.payment-topic.retention`). Kafka isn't the system of record: payments live in PostgreSQL, and each approval row keeps its message. Retention only has to cover the longest time the risk service could be down.
- **Idempotent requests:** a client can retry `POST /payment/init` with the same `Idempotency-Key` and gets the original payment back instead of a second one.

## Tech stack

| Area | 2020 | 2026 |
|---|---|---|
| Language | Java 11 | Java 25 |
| Framework | Spring Boot 2.2 | Spring Boot 4.2 |
| Messaging | Kafka client 2.3; broker run by hand with ZooKeeper | Kafka client 4.4; Kafka 4 broker in Docker (KRaft, no ZooKeeper) |
| Database | PostgreSQL, Hibernate 5 | PostgreSQL 17, Hibernate 7 |
| API docs | Springfox | springdoc-openapi |
| Security | none | OAuth2 resource server (JWT) |
| Tests | manual tests against running servers | Testcontainers (PostgreSQL + Kafka) |

## Getting started

### Prerequisites

- Docker, to run the platform and for the tests
- Java 25 and Maven 3.9+, to build and test outside Docker

### Build and test

```bash
mvn clean verify
```

The root `pom.xml` builds both services. The tests start PostgreSQL and Kafka in Docker with Testcontainers, so Docker must be running.

### Run with Docker Compose

`compose.yaml` runs the whole platform: PostgreSQL, Kafka, both services, and a local token server.

```bash
docker compose up
```

The service images are rebuilt on every `up` (`pull_policy: build`), so code changes are always picked up.

| Container | Host port | Purpose |
|---|---|---|
| `payment-service` | 8081 | REST API |
| `risk-service` | none | Kafka consumer, no HTTP API |
| `postgres` | 5432 | Database (user `postgres`, password `admin`) |
| `kafka` | 9094 | Kafka 4 broker; containers use `kafka:9092` |
| `mock-oauth2` | 8090 | Local OpenID Connect token server ([mock-oauth2-server](https://github.com/navikt/mock-oauth2-server)) |

The token server gives a valid token to anyone who asks, and the `client_id` becomes the user's identity. **Use it only for local development.**

Try a payment:

```bash
# 1. Get a token for each user (the client_id is the user's identity)
token() {
  curl -s -X POST localhost:8090/default/token \
    -d "grant_type=client_credentials&client_id=$1&client_secret=x&scope=payments" \
    | tr -d '\n' | sed -E 's/.*"access_token" *: *"([^"]*)".*/\1/'
}
ALICE=$(token alice); BOB=$(token bob)

# 2. Create both users, each with a card
curl -s -H "Authorization: Bearer $ALICE" -H 'Content-Type: application/json' localhost:8081/user \
  -d '{"fullName":"Alice Smith","email":"alice@example.com","paymentMethods":[{"paymentMethodName":"VISA","paymentData":"4111 1111 1111 1111"}]}'
curl -s -H "Authorization: Bearer $BOB" -H 'Content-Type: application/json' localhost:8081/user \
  -d '{"fullName":"Bob Jones","email":"bob@example.com","paymentMethods":[{"paymentMethodName":"VISA","paymentData":"5500 0000 0000 0004"}]}'

# 3. Alice pays Bob: use Bob's user id and Alice's payment method id from the responses above
curl -s -H "Authorization: Bearer $ALICE" -H 'Content-Type: application/json' -H 'Idempotency-Key: first-payment' \
  localhost:8081/payment/init \
  -d '{"payeeId":"<bob-user-id>","paymentMethod":"<alice-payment-method-id>","amount":"70.50","currency":"USD"}'

# 4. A moment later the risk service has decided: ACCEPTED or REJECTED
curl -s -H "Authorization: Bearer $ALICE" localhost:8081/payment/<payment-id>
```

Stop everything with `docker compose down`. Add `-v` to also delete the database.

### Run the services from your IDE

Start only the infrastructure with `docker compose up postgres kafka mock-oauth2`, then run the services from your IDE or with `java -jar`. Set these environment variables for the payment service:

```bash
JWT_ISSUER_URI=http://localhost:8090/default
SPRING_KAFKA_BOOTSTRAP_SERVERS=localhost:9094
```

Set `SPRING_KAFKA_BOOTSTRAP_SERVERS=localhost:9094` for the risk service too.

### Debug the payment service in Docker

`compose.debug.yaml` opens a remote debug port (5005) on the payment service:

```bash
docker compose -f compose.yaml -f compose.debug.yaml up
```

In IntelliJ, run the shared **Debug payment-service in Docker** configuration (in `.run/`), or attach any debugger to `localhost:5005`. The container runs the code it was built from, so restart with the same command after changing code to keep breakpoints in line.

### API documentation

With the payment service running, open:

- Swagger UI: <http://localhost:8081/swagger-ui/index.html>
- OpenAPI spec: <http://localhost:8081/v3/api-docs>

To call the API from Swagger UI, click **Authorize** and paste a token. With Docker Compose, get one from the local token server and copy the `access_token` value:

```bash
curl -s -X POST localhost:8090/default/token \
  -d "grant_type=client_credentials&client_id=alice&client_secret=x&scope=payments"
```

The `client_id` becomes your identity, so use a different one for each user. The currency endpoints work without a token.

See [payment-service/README.md](payment-service/README.md) for configuration settings and API rules.

## Project structure

```text
.
├── pom.xml                                  # builds both services
├── Dockerfile                               # builds either service image
├── compose.yaml                             # runs the whole platform locally
├── compose.debug.yaml                       # adds a debug port to the payment service
├── payment-service/                         # REST API, payments, approval sender
├── risk-service/                            # Kafka consumer, risk decisions
└── upgrade-project-from-2020-to-2026.md     # 2026 review and upgrade plan
```

## Roadmap

From the [upgrade plan](upgrade-project-from-2020-to-2026.md):

- [x] Upgrade to Java 25 and Spring Boot 4.2
- [x] Fix security and correctness issues: authentication, card data, validation, outbox, idempotency, error responses
- [ ] The risk service publishes a `RiskAssessed` event instead of updating the payment table directly
- [ ] Rule-based risk scoring (amount, velocity, new payee) instead of a random score
- [ ] Flyway database migrations
- [x] Docker Compose with a local token issuer
- [ ] CI
- [ ] Observability with Actuator and OpenTelemetry
