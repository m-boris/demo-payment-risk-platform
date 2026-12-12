package com.boris.demo.paymentservice.api;

import com.boris.demo.paymentservice.config.ApprovalProperties;
import com.boris.demo.paymentservice.entity.PaymentApprovalEntity;
import com.boris.demo.paymentservice.enums.ApprovalStatusEnum;
import com.boris.demo.paymentservice.repository.PaymentApprovalRepository;
import com.boris.demo.paymentservice.services.ApprovalSender;
import com.boris.demo.paymentservice.services.ApprovalTimeoutHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.AdditionalAnswers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.config.ScheduledTaskHolder;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import static com.boris.demo.paymentservice.enums.ApprovalStatusEnum.APPROVAL_FAILED;
import static com.boris.demo.paymentservice.enums.ApprovalStatusEnum.SENT_FOR_APPROVAL;
import static com.boris.demo.paymentservice.enums.ApprovalStatusEnum.WAITING_FOR_SENDING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class PaymentApprovalTest extends ApiTestSupport {

    private static final Duration FAST = Duration.ofMinutes(3);
    private static final Duration SLOW = Duration.ofHours(2);

    @Autowired
    private ApprovalSender sender;
    @Autowired
    private ApprovalTimeoutHandler timeoutHandler;
    @Autowired
    private PaymentApprovalRepository approvals;
    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    private ApprovalProperties properties;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ScheduledTaskHolder scheduledTasks;

    private TestUser payer;
    private TestUser payee;

    private record Row(ApprovalStatusEnum status, long version, int retryCount, String instanceName,
                       Instant sentAt, Instant nextAttemptAt, String lastError, Instant createdAt, Instant updatedAt) {
    }

    @BeforeEach
    void setUp() throws Exception {
        // Close the rows of other tests, so that the sender only sees this test's payments.
        jdbc.update("update payment_approval set status = 'APPROVED' where status in ('WAITING_FOR_SENDING', 'SENT_FOR_APPROVAL')");
        FailingSerializer.failNext(0);
        payer = createUser();
        payee = createUser();
    }

    @Test
    void theSenderIsScheduled() {
        assertThat(scheduledTasks.getScheduledTasks())
                .anyMatch(task -> task.toString().contains("ApprovalSender.processDueApprovals"));
    }

    @Test
    void approvalRowIsCreatedWithPayment() throws Exception {
        UUID payment = pay(payer, payee);

        Row created = row(payment);
        assertThat(created.status()).isEqualTo(WAITING_FOR_SENDING);
        assertThat(created.version()).isEqualTo(1);
        assertThat(created.retryCount()).isZero();
        assertThat(created.nextAttemptAt()).isEqualTo(created.createdAt());
    }

    @Test
    void approvalIsSentAndClaimed() throws Exception {
        UUID payment = pay(payer, payee);

        sender.processDueApprovals();

        Row sent = row(payment);
        assertThat(sent.status()).isEqualTo(SENT_FOR_APPROVAL);
        assertThat(sent.version()).isEqualTo(2);
        assertThat(sent.retryCount()).isEqualTo(1);
        assertThat(sent.instanceName()).isEqualTo("test-instance");
        assertThat(sent.nextAttemptAt()).isEqualTo(sent.sentAt().plus(FAST));
        assertThat(paymentMessages(payment)).singleElement()
                .satisfies(m -> assertThat(String.valueOf(m.value())).contains("\"id\":\"" + payment + "\""));
    }

    @Test
    void staleVersionClaimIsRejected() throws Exception {
        UUID payment = pay(payer, payee);
        PaymentApprovalEntity stale = approvals.findById(approvalId(payment)).orElseThrow();
        jdbc.update("update payment_approval set version = version + 1 where payment_id = ?", payment);

        assertThat(approvals.claim(stale.getId(), stale.getVersion(), SENT_FOR_APPROVAL, "other",
                Instant.now(), Instant.now())).isZero();
        assertThat(row(payment).status()).isEqualTo(WAITING_FOR_SENDING);
    }

    @Test
    void concurrentSendersSendOnce() throws Exception {
        UUID payment = pay(payer, payee);
        // Both senders read the row before either of them claims it.
        CyclicBarrier bothHaveRead = new CyclicBarrier(2);
        PaymentApprovalRepository repository = delegatingRepository();
        doAnswer(call -> {
            Object candidates = AdditionalAnswers.delegatesTo(approvals).answer(call);
            bothHaveRead.await(10, TimeUnit.SECONDS);
            return candidates;
        }).when(repository).findSendCandidates(any(), any(), anyInt(), any());

        CompletableFuture.allOf(
                CompletableFuture.runAsync(senderWith(repository, "one")::processDueApprovals),
                CompletableFuture.runAsync(senderWith(repository, "two")::processDueApprovals)
        ).get(30, TimeUnit.SECONDS);

        verify(repository, times(2)).claim(any(), anyLong(), any(), any(), any(), any());
        assertThat(row(payment).version()).isEqualTo(2);
        assertThat(row(payment).retryCount()).isEqualTo(1);
        assertThat(paymentMessages(payment)).hasSize(1);
    }

    @Test
    void rowIsClaimedButNotLockedWhileBeingSent() throws Exception {
        UUID payment = pay(payer, payee);
        FailingSerializer.stallNext(Duration.ofSeconds(3));

        CompletableFuture<Void> run = CompletableFuture.runAsync(sender::processDueApprovals);
        assertThat(FailingSerializer.awaitStallStarted(Duration.ofSeconds(10))).isTrue();

        // Fails if a transaction still holds the row.
        jdbc.queryForObject("select id from payment_approval where payment_id = ? for update nowait", UUID.class, payment);
        Row claimed = row(payment);
        assertThat(run).isNotDone();
        assertThat(claimed.status()).isEqualTo(SENT_FOR_APPROVAL);
        assertThat(claimed.version()).isEqualTo(2);
        assertThat(claimed.retryCount()).isEqualTo(1);

        run.get(30, TimeUnit.SECONDS);
        assertThat(paymentMessages(payment)).hasSize(1);
    }

    @Test
    void failedSendGivesAttemptBack() throws Exception {
        UUID payment = pay(payer, payee);
        FailingSerializer.failNext(1);

        sender.processDueApprovals();

        Row released = row(payment);
        assertThat(released.status()).isEqualTo(WAITING_FOR_SENDING);
        assertThat(released.version()).isEqualTo(3);
        assertThat(released.retryCount()).isZero();
        assertThat(released.nextAttemptAt()).isEqualTo(released.updatedAt().plus(FAST));
        assertThat(released.lastError()).contains("simulated Kafka failure");

        makeDue(payment);
        sender.processDueApprovals();

        assertThat(row(payment).status()).isEqualTo(SENT_FOR_APPROVAL);
        assertThat(row(payment).retryCount()).isEqualTo(1);
        assertThat(row(payment).lastError()).isNull();
        assertThat(paymentMessages(payment)).hasSize(1);
    }

    @Test
    void failedSendDoesNotStopTheBatch() throws Exception {
        UUID first = pay(payer, payee);
        UUID second = pay(payer, payee);
        FailingSerializer.failNext(1);

        sender.processDueApprovals();

        assertThat(row(first).status()).isEqualTo(WAITING_FOR_SENDING);
        assertThat(row(second).status()).isEqualTo(SENT_FOR_APPROVAL);
    }

    @Test
    void unansweredPaymentIsSentSixTimesOnScheduleThenRejected() throws Exception {
        UUID payment = pay(payer, payee);
        Duration[] waitAfterSend = {FAST, FAST, SLOW, SLOW, SLOW, SLOW};

        for (int send = 1; send <= waitAfterSend.length; send++) {
            makeDue(payment);
            sender.processDueApprovals();
            sender.processDueApprovals(); // not due again yet, so this does nothing

            Row sent = row(payment);
            assertThat(sent.status()).as("after send %d", send).isEqualTo(SENT_FOR_APPROVAL);
            assertThat(sent.retryCount()).isEqualTo(send);
            assertThat(sent.version()).isEqualTo(send + 1);
            assertThat(Duration.between(sent.sentAt(), sent.nextAttemptAt())).as("wait after send %d", send)
                    .isEqualTo(waitAfterSend[send - 1]);
        }
        getAs(payer.subject(), "/payment/" + payment)
                .andExpect(jsonPath("$.paymentStatus").value("PENDING"))
                .andExpect(jsonPath("$.statusReason").isEmpty());

        makeDue(payment);
        sender.processDueApprovals();
        assertThat(row(payment).status()).isEqualTo(APPROVAL_FAILED);
        getAs(payer.subject(), "/payment/" + payment)
                .andExpect(jsonPath("$.paymentStatus").value("REJECTED"))
                .andExpect(jsonPath("$.statusReason").value("No decision from risk engine"));

        makeDue(payment);
        sender.processDueApprovals();
        assertThat(paymentMessages(payment)).hasSize(6);
    }

    @Test
    void failedSendInSlowPhaseRetriesAfter3Minutes() throws Exception {
        UUID payment = payWithSendsUsed(3);
        FailingSerializer.failNext(1);

        sender.processDueApprovals();

        assertThat(row(payment).retryCount()).isEqualTo(3);
        assertThat(row(payment).nextAttemptAt()).isEqualTo(row(payment).updatedAt().plus(FAST));
    }

    @Test
    void failedSixthSendDoesNotRejectPayment() throws Exception {
        UUID payment = payWithSendsUsed(5);
        FailingSerializer.failNext(1);

        sender.processDueApprovals();
        makeDue(payment);
        sender.processDueApprovals();

        assertThat(row(payment).status()).isEqualTo(SENT_FOR_APPROVAL);
        assertThat(row(payment).retryCount()).isEqualTo(6);
        assertThat(paymentMessages(payment)).hasSize(1);
        getAs(payer.subject(), "/payment/" + payment).andExpect(jsonPath("$.paymentStatus").value("PENDING"));
    }

    @Test
    void failedReleaseIsRecovered() throws Exception {
        UUID first = pay(payer, payee);
        UUID second = pay(payer, payee);
        PaymentApprovalRepository repository = delegatingRepository();
        doThrow(new DataAccessResourceFailureException("simulated database failure"))
                .when(repository).releaseAfterFailure(any(), anyLong(), any(), any(), any(), any());
        FailingSerializer.failNext(1);

        senderWith(repository, "one").processDueApprovals();

        verify(repository, times(3)).releaseAfterFailure(any(), anyLong(), any(), any(), any(), any());
        assertThat(row(first).status()).isEqualTo(SENT_FOR_APPROVAL);
        assertThat(row(first).retryCount()).isEqualTo(1);
        assertThat(paymentMessages(first)).isEmpty();
        assertThat(paymentMessages(second)).hasSize(1);

        makeDue(first);
        sender.processDueApprovals();
        assertThat(paymentMessages(first)).hasSize(1);
    }

    @Test
    void aDecisionMadeSinceTheRowWasReadIsNotOverwrittenWhenGivingUp() throws Exception {
        UUID payment = payWithSendsUsed(6);
        PaymentApprovalEntity read = approvals.findById(approvalId(payment)).orElseThrow();
        // What the risk service does when it approves.
        jdbc.update("update payment_approval set status = 'APPROVED', version = version + 1 where payment_id = ?", payment);
        jdbc.update("update payment set payment_status = 'ACCEPTED', status_reason = 'APPROVED_BY_RISK_ENGINE' where id = ?", payment);

        timeoutHandler.fail(read);

        assertThat(row(payment).status()).isEqualTo(ApprovalStatusEnum.APPROVED);
        getAs(payer.subject(), "/payment/" + payment)
                .andExpect(jsonPath("$.paymentStatus").value("ACCEPTED"))
                .andExpect(jsonPath("$.statusReason").value("Approved by risk engine"));
    }

    /** Moves the row's next attempt into the past, so tests don't wait minutes or hours. */
    private void makeDue(UUID payment) {
        jdbc.update("update payment_approval set next_attempt_at = created_at where payment_id = ?", payment);
    }

    private UUID payWithSendsUsed(int sends) throws Exception {
        UUID payment = pay(payer, payee);
        jdbc.update("update payment_approval set status = 'SENT_FOR_APPROVAL', retry_count = ? where payment_id = ?",
                sends, payment);
        return payment;
    }

    private PaymentApprovalRepository delegatingRepository() {
        return mock(PaymentApprovalRepository.class, AdditionalAnswers.delegatesTo(approvals));
    }

    private ApprovalSender senderWith(PaymentApprovalRepository repository, String instanceName) {
        return new ApprovalSender(repository, timeoutHandler, kafkaTemplate, properties, instanceName, PAYMENT_TOPIC);
    }

    private UUID approvalId(UUID payment) {
        return jdbc.queryForObject("select id from payment_approval where payment_id = ?", UUID.class, payment);
    }

    private Row row(UUID payment) {
        PaymentApprovalEntity a = approvals.findById(approvalId(payment)).orElseThrow();
        return new Row(a.getStatus(), a.getVersion(), a.getRetryCount(), a.getInstanceName(),
                a.getSentAt(), a.getNextAttemptAt(), a.getLastError(), a.getCreatedAt(), a.getUpdatedAt());
    }
}
