# Payment Approval Refactoring Plan

Replace the generic outbox (`OutboxPublisher`, `OutboxCleanup`, `outbox_message`) with a
**payment approval tracking** table. Each row follows one payment's approval from creation to a
final decision. Instances coordinate through **optimistic locking**: a `version` column and
conditional updates.

> **No backward compatibility.** The project is not in production yet, so the old outbox is
> removed outright. There is no data migration, dual-write period or compatibility layer. Local
> databases are recreated (or `outbox_message` is dropped by hand, because
> `ddl-auto=update` never drops tables).

---

## 1. Current state (what is being replaced)

| Piece | Today |
|---|---|
| `PaymentServiceImpl.initializePayment` | Saves the `PENDING` payment and an `OutboxMessageEntity` in one transaction. |
| `OutboxPublisher` | Every 10 s it reads up to 100 unpublished messages, sends each to Kafka and sets `published_at`. It takes no lock, so several instances can send the same message. It stops at the first failure. |
| `OutboxCleanup` | Each hour it deletes messages published more than 7 days ago. |
| `risk-service` `PaymentRiskService` | Consumes `payment_topic` and runs `UPDATE payment SET payment_status=? WHERE id=? AND payment_status='PENDING'`. |

Gaps:
- There is no record of who sent a payment, when it was sent or how many times.
- A payment is never retried once Kafka has accepted it, even if the risk engine never decides.
- A payment can stay `PENDING` forever.
- The payment record does not say why it was accepted or rejected.

---

## 2. Target design

### 2.1 New table `payment_approval`

| Column | Type | Notes |
|---|---|---|
| `id` | `uuid` PK | |
| `payment_id` | `uuid` FK → `payment.id`, **unique** | One approval row per payment. |
| `version` | `bigint not null` | Optimistic lock. **Starts at 1** and goes up by 1 on every change. |
| `status` | `varchar not null` | `ApprovalStatusEnum` (below). |
| `retry_count` | `int not null default 0` | Number of send attempts so far. |
| `instance_name` | `varchar null` | The instance that last claimed the row. |
| `sent_at` | `timestamptz null` | When the row was last claimed and sent. |
| `next_attempt_at` | `timestamptz not null` | Earliest time the row may be claimed again. Set to `created_at` on insert, then to `sent_at + delay` on each claim (see 3.3). |
| `payload` | `text not null` | The Kafka message, built in the same transaction as the payment. |
| `last_error` | `varchar null` | Last send error, for troubleshooting. |
| `created_at` | `timestamptz not null` | |
| `updated_at` | `timestamptz not null` | |

Indexes:
- `unique (payment_id)`
- `(status, next_attempt_at)`: used by the sender's candidate query.

### 2.2 `ApprovalStatusEnum`

| Status | Meaning |
|---|---|
| `WAITING_FOR_SENDING` | Created with the payment and not sent yet, or the last send failed. |
| `SENT_FOR_APPROVAL` | Claimed by an instance and sent to the risk engine. Waiting for a decision. |
| `APPROVED` | Final. The risk engine approved it. |
| `DENIED` | Final. The risk engine denied it. |
| `APPROVAL_FAILED` | Final. No decision after 6 sends. |

```
                       claim + send (version check)
 WAITING_FOR_SENDING ───────────────────────────────▶ SENT_FOR_APPROVAL
        ▲                                                │  │  │
        │ send failed (version check)                    │  │  │ next_attempt_at passed
        └────────────────────────────────────────────────┘  │  │ and retry_count < 6
                                                            │  └──▶ re-claimed + re-sent
           risk engine decision                             │
           ┌────────────────────────────────────────────────┤
           ▼                     ▼                          │ next_attempt_at passed
       APPROVED               DENIED                        │ and retry_count = 6
                                                            ▼
                                                     APPROVAL_FAILED
```

### 2.3 Changes to `payment`

- Add a `status_reason` column (`varchar null`), mapped to a new `PaymentStatusReasonEnum`:

  | Enum | Text | Set when |
  |---|---|---|
  | `APPROVED_BY_RISK_ENGINE` | "Approved by risk engine" | Payment → `ACCEPTED` after the risk engine approves. |
  | `DENIED_BY_RISK_ENGINE` | "Denied by risk engine" | Payment → `REJECTED` after the risk engine denies. |
  | `NO_DECISION_FROM_RISK_ENGINE` | "No decision from risk engine" | Payment → `REJECTED` after 6 sends with no decision. |

- `PaymentStatusEnum` stays `PENDING, ACCEPTED, REJECTED`.
- Expose `statusReason` in the `Payment` API model and in `PaymentMapper`.

---

## 3. Flows

### 3.1 Payment creation (`PaymentServiceImpl.initializePayment`)

In the **same transaction** as the `PENDING` payment, insert:

```
payment_approval(payment_id, version=1, status=WAITING_FOR_SENDING,
                 retry_count=0, next_attempt_at=now, payload=<PaymentRequest JSON>,
                 created_at=now, updated_at=now)
```

Either both rows exist or neither does, which is the guarantee the outbox gives today.

### 3.2 Sender (`ApprovalSender`, replaces `OutboxPublisher`)

It is scheduled with `fixedDelay = app.approval.poll-interval` (default `10s`) and runs on every
instance. All its database access goes through Spring Data JPA queries (JPQL `@Query`) in
`PaymentApprovalRepository`. There is no native SQL.

**How the JPQL is written:**
- **Enum values are passed as parameters**, for example `:sentForApproval`, not written as
  literals. A JPQL enum literal has to be the fully qualified class name.
- **`next_attempt_at` is computed in Java** (`now.plus(delay)`) and passed in, because JPQL has no
  portable timestamp arithmetic.
- **`version` is a plain `Long` column, without `@Version`.** Optimistic locking is done
  explicitly with `where a.version = :version` in each update. This keeps the starting value
  at 1. Hibernate would seed an `@Version` field itself, and bulk JPQL updates don't increment
  `@Version` anyway.
- **Every update is `@Modifying` and returns an `int` row count.** The count tells the caller
  whether its conditional update won.

**Step 1: read candidates** (no lock, no long transaction):

```java
@Query("""
       select a from PaymentApprovalEntity a
       where a.status in :statuses
         and a.nextAttemptAt <= :now
         and a.retryCount < :maxAttempts
       order by a.nextAttemptAt
       """)
List<PaymentApprovalEntity> findSendCandidates(@Param("statuses") Collection<ApprovalStatusEnum> statuses,
                                               @Param("now") Instant now,
                                               @Param("maxAttempts") int maxAttempts,
                                               Limit limit);
```

It is called with `EnumSet.of(WAITING_FOR_SENDING, SENT_FOR_APPROVAL)`, `clock.instant()`,
`maxAttempts` (6) and `Limit.of(batchSize)`.

**Step 2: claim each row with optimistic locking.** This is a short update in its own transaction:

```java
@Transactional
@Modifying
@Query("""
       update PaymentApprovalEntity a
       set a.status        = :sentForApproval,
           a.instanceName  = :instanceName,
           a.sentAt        = :now,
           a.retryCount    = a.retryCount + 1,
           a.nextAttemptAt = :nextAttemptAt,
           a.lastError     = null,
           a.version       = a.version + 1,
           a.updatedAt     = :now
       where a.id = :id and a.version = :version
       """)
int claim(@Param("id") UUID id, @Param("version") long version,
          @Param("sentForApproval") ApprovalStatusEnum sentForApproval,
          @Param("instanceName") String instanceName,
          @Param("now") Instant now, @Param("nextAttemptAt") Instant nextAttemptAt);
```

`nextAttemptAt` is `now` plus 3 minutes or 2 hours, chosen from the row's `retryCount + 1` (see
3.3). If the claim succeeds, the claimed version is `version + 1`.

- **1 row updated**: this instance owns the attempt and moves on to step 3.
- **0 rows updated**: another instance claimed the row first, or the risk engine has just
  decided. Skip it quietly. Nothing is sent.

**Step 3: send to Kafka** (`payment_topic`, key = payment id, payload from the row). No DB
transaction is open while the instance waits for Kafka. This keeps the guarantee that
`anOutboxMessageIsNotLockedWhileItIsBeingSent` checks today.

**Step 4: handle a failed send.** Mark the row as not delivered:

```java
@Transactional
@Modifying
@Query("""
       update PaymentApprovalEntity a
       set a.status    = :waitingForSending,
           a.lastError = :error,
           a.version   = a.version + 1,
           a.updatedAt = :now
       where a.id = :id and a.version = :claimedVersion
       """)
int releaseAfterFailure(@Param("id") UUID id, @Param("claimedVersion") long claimedVersion,
                        @Param("waitingForSending") ApprovalStatusEnum waitingForSending,
                        @Param("error") String error, @Param("now") Instant now);
```

If this updates 0 rows, the risk engine has already decided (it may have received an earlier
send). The failure is logged and nothing else happens.

`retry_count` keeps the increment from step 2, so a failed send uses up one of the 6 sends.
`next_attempt_at` keeps the value from step 2, so the next try follows the same schedule as a
send that got no answer: 3 minutes in the first phase, 2 hours in the second.

Unlike the current publisher, **a failure does not stop the batch.** Each payment's approval is
independent and keyed by its own id, so the order across payments does not matter.

### 3.3 Retry and failure (`ApprovalTimeoutHandler`, part of the same scheduled run)

**Retry schedule: 6 sends in total, in two phases.**

| Phase | Sends | Wait after each send before the next try |
|---|---|---|
| Fast | 1, 2, 3 | 3 minutes (`app.approval.fast-retry-delay=3m`) |
| Slow | 4, 5, 6 | 2 hours (`app.approval.slow-retry-delay=2h`) |

On each claim, the sender sets `next_attempt_at = now + delay`. The delay is 3 minutes when the
new `retry_count` is less than 3 (`app.approval.fast-attempts=3`), and 2 hours otherwise.

Timeline for a payment that never gets a decision (t = creation):

| t | Event |
|---|---|
| 0 | send 1 |
| 3 min | send 2 |
| 6 min | send 3 |
| 2 h 6 min | send 4 |
| 4 h 6 min | send 5 |
| 6 h 6 min | send 6 |
| 8 h 6 min | `APPROVAL_FAILED`, payment `REJECTED` |

- **Retry:** a row with `next_attempt_at <= now` and `retry_count < 6` is a candidate again in
  step 1. Claiming it again bumps `version` and `retry_count`, and records the new
  `instance_name`, `sent_at` and `next_attempt_at`.
- **Give up:** a row that has used all 6 sends and is still undecided once its last
  `next_attempt_at` has passed is failed.

  The rows to fail are read with the same kind of JPQL query as step 1, but with
  `a.retryCount >= :maxAttempts`:

  ```java
  @Query("""
         select a from PaymentApprovalEntity a
         where a.status in :statuses
           and a.nextAttemptAt <= :now
           and a.retryCount >= :maxAttempts
         order by a.nextAttemptAt
         """)
  List<PaymentApprovalEntity> findExhausted(@Param("statuses") Collection<ApprovalStatusEnum> statuses,
                                            @Param("now") Instant now,
                                            @Param("maxAttempts") int maxAttempts,
                                            Limit limit);
  ```

  Each row is then failed in its own transaction:
  `ApprovalTimeoutHandler.fail(approval)` is `@Transactional` and calls two repository methods.

  ```java
  // PaymentApprovalRepository: 1. finalize the approval (version check)
  @Modifying
  @Query("""
         update PaymentApprovalEntity a
         set a.status    = :approvalFailed,
             a.version   = a.version + 1,
             a.updatedAt = :now
         where a.id = :id and a.version = :version
         """)
  int markFailed(@Param("id") UUID id, @Param("version") long version,
                 @Param("approvalFailed") ApprovalStatusEnum approvalFailed, @Param("now") Instant now);

  // JpaPaymentEntity: 2. only if step 1 returned 1, reject the payment
  @Modifying
  @Query("""
         update PaymentEntity p
         set p.paymentStatus    = :rejected,
             p.statusReason     = :reason,
             p.lastModifiedDate = :now
         where p.id = :id and p.paymentStatus = :pending
         """)
  int rejectIfPending(@Param("id") UUID id,
                      @Param("rejected") PaymentStatusEnum rejected,
                      @Param("pending") PaymentStatusEnum pending,
                      @Param("reason") PaymentStatusReasonEnum reason,   // NO_DECISION_FROM_RISK_ENGINE
                      @Param("now") Date now);   // Auditable.lastModifiedDate is a java.util.Date
  ```

  `markFailed` checks only the version. Any change since the row was read, such as a decision
  or a new claim, increments the version, so a stale read can't fail an approval that has moved
  on. The status, retry and time conditions were already checked by `findExhausted`.

  `WAITING_FOR_SENDING` is in `statuses` so that a sixth send that fails outright is also failed.

  > A bulk JPQL update bypasses `@LastModifiedDate`, so `rejectIfPending` sets
  > `lastModifiedDate` itself. `GET /payments` sorts by that column. The risk-service update of
  > `payment` in 3.4 must also set `last_modified_date = now()`.

`app.approval.max-attempts=6` counts **every send, including the first**. The first send sets
`retry_count = 1`, and the sixth unanswered send leads to `APPROVAL_FAILED`.

### 3.4 Risk engine decision (`risk-service`)

`PaymentRiskService` keeps consuming `payment_topic`. After it decides, it updates **both tables
in one transaction**.

This part stays **SQL through `JdbcTemplate`**. `risk-service` has no JPA dependency and no
entities, and it writes to the payment-service tables through the shared DB. Bringing in JPA
here would mean duplicating `PaymentEntity` and `PaymentApprovalEntity` in a second service.

```sql
-- 1. finalize the approval if it is still open
UPDATE payment_approval
SET status = :APPROVED_or_DENIED, version = version + 1, updated_at = now()
WHERE payment_id = :paymentId
  AND status IN ('WAITING_FOR_SENDING', 'SENT_FOR_APPROVAL')

-- 2. only if step 1 updated 1 row
UPDATE payment
SET payment_status = :ACCEPTED_or_REJECTED,
    status_reason  = :APPROVED_BY_RISK_ENGINE_or_DENIED_BY_RISK_ENGINE,
    last_modified_date = now()
WHERE id = :paymentId AND payment_status = 'PENDING'
```

- This step checks `status`, not `version`. The risk engine does not read the row first, and only
  a final status matters here. `version` is still incremented, so a sender instance holding an
  old version fails its conditional update and backs off.
- `WAITING_FOR_SENDING` is accepted on purpose. A send can time out on our side after Kafka has
  actually delivered the message, so the decision may arrive while the row has been reset.
- If step 1 updates 0 rows, the message is a duplicate from a retry, or the row has already
  failed. The engine logs this and ignores the message. The first decision wins.
- `risk-service` gets a `PaymentStatusReasonEnum` and an `ApprovalStatusEnum`, or plain string
  constants.
- **Decided:** the risk service keeps writing to the shared database, as it does today, and
  updates both tables in **one transaction**. There is no reply topic for now.

### 3.5 Races (all resolved by conditional updates)

| Race | Outcome |
|---|---|
| Two instances claim the same row | Only one `UPDATE … WHERE version = ?` succeeds. The other skips the row. |
| The decision arrives while a retry is claiming the row | Whichever update commits first wins. If the decision wins, the claim updates 0 rows and nothing is sent. If the claim wins, the decision still applies, because `SENT_FOR_APPROVAL` is accepted. The extra message is ignored later as a duplicate. |
| The decision arrives as the row is being failed | The first commit wins. The other update matches 0 rows, so the payment table is not touched a second time. |
| Two decisions for the same payment (duplicate delivery) | The second one updates 0 rows and is ignored. |

---

## 4. Configuration

```properties
app.instance-name=${HOSTNAME:${random.uuid}}   # container hostname in Docker
app.approval.poll-interval=10s
app.approval.batch-size=100
app.approval.max-attempts=6
app.approval.fast-attempts=3
app.approval.fast-retry-delay=3m
app.approval.slow-retry-delay=2h
app.approval.send-timeout=10s
```

Remove `app.outbox.poll-interval`, `app.outbox.retention` and `app.outbox.cleanup-cron`.

Timestamps come from the application clock (`Instant.now()`, through an injectable `Clock` so
tests can control it). The shortest delay, 3 minutes, is much larger than any normal clock skew
between instances.

---

## 5. Code changes

### payment-service
**Add**
- `entity/PaymentApprovalEntity`
- `enums/ApprovalStatusEnum`
- `enums/PaymentStatusReasonEnum`
- `repository/PaymentApprovalRepository`: JPQL `@Query` methods `findSendCandidates`, `findExhausted`, `claim`, `releaseAfterFailure`, `markFailed`. The updates are `@Modifying` and return the row count.
- `services/ApprovalSender`: scheduled read, claim, send and release
- `services/ApprovalTimeoutHandler`: marks rows `APPROVAL_FAILED` and rejects the payment, in one `@Transactional` method
- `config/ClockConfig`: a `Clock` bean

**Modify**
- `PaymentEntity`: add `statusReason`
- `JpaPaymentEntity`: add the JPQL `@Modifying` method `rejectIfPending`
- `PaymentServiceImpl`: insert `PaymentApprovalEntity` instead of `OutboxMessageEntity`
- `model/Payment` and `PaymentMapper`: add `statusReason`
- `KafkaTopicConfig` javadoc: refer to the approval table instead of the outbox
- `application.properties`: replace the `app.outbox.*` settings with the `app.approval.*` settings
- `README.md`: describe the approval flow

**Delete**
- `entity/OutboxMessageEntity`, `repository/OutboxRepository`
- `services/OutboxPublisher`, `services/OutboxCleanup`
- `OutboxTest`, `OutboxCleanupTest` (replaced by the tests below)

### risk-service
- `PaymentRepository` / `PaymentRepositoryImpl`: replace `updatePayment` with
  `applyDecision(paymentId, approved)`, which runs the two conditional updates in 3.4 in one
  `@Transactional` method
- `PaymentRiskService`: call `applyDecision`, and log when the decision is applied and when a
  duplicate or late message is ignored
- `README.md`: describe the decision flow

### Cleanup policy
`OutboxCleanup` is removed and **not replaced**. Each approval row is the audit trail of its
payment's approval (attempts, instance, timestamps), so it is kept for as long as the payment
exists. If the table grows too large later, a retention job can archive final rows.

---

## 6. Tests (payment-service, Testcontainers)

| Test | Checks |
|---|---|
| `approvalRowIsCreatedWithPayment` | After `POST /payments`: one row with `version=1`, `WAITING_FOR_SENDING`, `retry_count=0`. |
| `approvalIsSentAndClaimed` | The message reaches Kafka. The row is `SENT_FOR_APPROVAL` with `instance_name` and `sent_at` set, `retry_count=1` and `version=2`. |
| `staleVersionClaimIsRejected` | A claim with an old version updates 0 rows and sends nothing. |
| `failedSendIsRetriedOnSchedule` | With `FailingSerializer.failNext(1)`, the row goes back to `WAITING_FOR_SENDING` with `last_error` set, and it is delivered once its `next_attempt_at` passes. |
| `fastPhaseResendsEvery3Minutes` | With the `Clock` moved forward 3 min after each send, sends 2 and 3 happen, and `retry_count` and `version` go up each time. |
| `slowPhaseWaits2Hours` | After send 3, nothing is sent at +3 min. Send 4 happens at +2 h, and sends 5 and 6 follow 2 h apart. |
| `sixSendsWithoutDecisionFailsApproval` | 2 h after send 6, the row is `APPROVAL_FAILED` and the payment is `REJECTED` with reason "No decision from risk engine". No 7th send happens. |
| `rowIsNotLockedWhileBeingSent` | Keeps the existing `for update nowait` check while the Kafka send is stalled. |
| `concurrentSendersSendOnce` | Two `ApprovalSender` runs at once produce one claim per attempt. |
| `riskDecisionFinalizesApproval` | The decision SQL from 3.4, run against the shared schema, gives `APPROVED`/`ACCEPTED` and `DENIED`/`REJECTED` with the right reasons. Running it a second time is a no-op. |
| `lateDecisionAfterFailureIsIgnored` | A decision that arrives after `APPROVAL_FAILED` leaves the payment `REJECTED` with reason "No decision from risk engine". |

The tests use a controllable `Clock` and a short `poll-interval`, so they do not wait minutes or
hours.

---

## 7. Implementation order

1. Enums, `PaymentApprovalEntity`, `status_reason` on `PaymentEntity` and the API model.
2. `PaymentServiceImpl` writes the approval row instead of the outbox row.
3. `PaymentApprovalRepository` and `ApprovalSender` (claim, send, release).
4. `ApprovalTimeoutHandler` (retry and failure).
5. `risk-service` `applyDecision`.
6. Delete the outbox classes, properties and tests. Update the javadoc and READMEs.
7. New tests. Run the full build: `mvn verify`.

---

## 8. Decisions and open points

**Decided**
- **6 sends in total:** 3 sends 3 minutes apart, then 3 sends 2 hours apart. A payment still
  undecided 2 hours after the 6th send is rejected with "No decision from risk engine".
- **Decision path:** the risk service updates `payment_approval` and `payment` in one
  transaction on the shared DB.

**Open**
- **A failed send uses up one of the 6 sends.** The alternative is to count only sends Kafka
  accepted, so that a long Kafka outage cannot fail payments.
- **Later:** a `payment_decision` reply topic consumed by payment-service, so that only
  payment-service writes payment tables. Not part of this refactoring.
