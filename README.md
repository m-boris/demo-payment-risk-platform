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
    payment -- "users, payments,<br/>outbox messages" --> db
    payment -- "publishes new payments" --> kafka
    kafka -- "consumes" --> risk
    risk -- "sets ACCEPTED / REJECTED" --> db
```

| Service | Responsibility |
|---|---|
| **payment-service** | REST API for users, payment methods and payments. Saves each new payment as `PENDING` and publishes it to Kafka. |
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
    P->>DB: one transaction: insert payment (PENDING) + outbox message
    P-->>Client: payment id
    loop every 500 ms
        P->>DB: read unpublished outbox messages
        P->>K: publish to payment_topic (key = payment id)
        P->>DB: mark message published
    end
    K->>R: payment message
    R->>R: calculate risk score
    R->>DB: UPDATE payment SET status = ACCEPTED or REJECTED WHERE status = PENDING
    Client->>P: GET /payment/{id}
    P-->>Client: payment with its final status
```

How the design handles failure:

- **Transactional outbox:** the payment and its Kafka message are saved in the same database transaction. If Kafka is down, the message waits in the database and is sent once Kafka recovers, so no payment is stuck in `PENDING`.
- **At-least-once delivery:** a message can arrive twice. The risk service only changes payments that are still `PENDING`, so a duplicate has no effect.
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

- Java 25
- Maven 3.9+
- Docker, for local PostgreSQL and Kafka, and for the tests

### Build and test

```bash
mvn clean verify
```

The root `pom.xml` builds both services. The tests start PostgreSQL and Kafka in Docker with Testcontainers, so Docker must be running.

### Run locally

1. Start PostgreSQL and Kafka:

   ```bash
   docker run -d --name payments-postgres -e POSTGRES_PASSWORD=admin -p 5432:5432 postgres:17
   docker run -d --name payments-kafka -p 9092:9092 apache/kafka:4.4.0
   ```

2. Build the services:

   ```bash
   mvn clean package -DskipTests
   ```

3. Start the risk service:

   ```bash
   java -jar risk-service/target/risk-service-0.0.1-SNAPSHOT.jar
   ```

4. Start the payment service. It needs an OpenID Connect issuer for its JWTs, such as Keycloak or Auth0:

   ```bash
   JWT_ISSUER_URI=https://your-issuer.example.com/realms/demo \
     java -jar payment-service/target/paymentRequest-service-0.0.1-SNAPSHOT.jar
   ```

The repository doesn't include a local token issuer yet, so calling the API by hand needs one of your own. The tests don't need one, because they create their own tokens.

### API documentation

With the payment service running, open:

- Swagger UI: <http://localhost:8081/swagger-ui/index.html>
- OpenAPI spec: <http://localhost:8081/v3/api-docs>

See [payment-service/README.md](payment-service/README.md) for configuration settings and API rules.

## Project structure

```text
.
├── pom.xml                                  # builds both services
├── payment-service/                         # REST API, payments, outbox publisher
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
- [ ] Docker Compose, CI and a local token issuer
- [ ] Observability with Actuator and OpenTelemetry
