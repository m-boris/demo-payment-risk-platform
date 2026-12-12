package com.boris.demo.paymentservice.services;

import com.boris.demo.paymentservice.config.ApprovalProperties;
import com.boris.demo.paymentservice.entity.PaymentApprovalEntity;
import com.boris.demo.paymentservice.enums.ApprovalStatusEnum;
import com.boris.demo.paymentservice.repository.PaymentApprovalRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.data.domain.Limit;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Sends payments to the risk engine, and sends them again until it decides or the attempts run out.
 * <p>
 * Each row is claimed with a version check that commits before the send, so instances running at the
 * same time don't send the same attempt twice. No transaction or row lock is held while waiting on
 * Kafka. If Kafka fails, a second update gives the attempt back.
 * <p>
 * A message can still be delivered more than once, so consumers must be idempotent (the risk
 * service only applies the first decision).
 */
@Slf4j
@Component
public class ApprovalSender {

    private static final Set<ApprovalStatusEnum> OPEN =
            EnumSet.of(ApprovalStatusEnum.WAITING_FOR_SENDING, ApprovalStatusEnum.SENT_FOR_APPROVAL);
    private static final Set<ApprovalStatusEnum> SENT = EnumSet.of(ApprovalStatusEnum.SENT_FOR_APPROVAL);
    private static final Duration RELEASE_PAUSE = Duration.ofMillis(200);

    private final PaymentApprovalRepository approvalRepository;
    private final ApprovalTimeoutHandler timeoutHandler;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ApprovalProperties properties;
    private final String instanceName;
    private final String topic;

    public ApprovalSender(PaymentApprovalRepository approvalRepository,
                          ApprovalTimeoutHandler timeoutHandler,
                          KafkaTemplate<String, String> kafkaTemplate,
                          ApprovalProperties properties,
                          @Value("${app.instance-name}") String instanceName,
                          @Value("${PAYMENT_TOPIC_NAME:payment_topic}") String topic) {
        this.approvalRepository = approvalRepository;
        this.timeoutHandler = timeoutHandler;
        this.kafkaTemplate = kafkaTemplate;
        this.properties = properties;
        this.instanceName = instanceName;
        this.topic = topic;
    }

    @Scheduled(fixedDelayString = "${app.approval.poll-interval:10s}")
    public void processDueApprovals() {
        sendDue();
        failExhausted();
    }

    private void sendDue() {
        for (PaymentApprovalEntity approval : approvalRepository.findSendCandidates(
                OPEN, Instant.now(), properties.maxAttempts(), Limit.of(properties.batchSize()))) {
            // A database error here ends the run: nothing was sent, and the next run starts over.
            if (!claim(approval)) {
                continue;
            }
            try {
                kafkaTemplate.send(topic, approval.getPayment().getId().toString(), approval.getPayload())
                        .get(properties.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                // Shutting down. Release first: database calls fail while the interrupt flag is set.
                release(approval, e);
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                release(approval, e);
            }
        }
    }

    private boolean claim(PaymentApprovalEntity approval) {
        Instant now = Instant.now();
        Duration delay = properties.delayAfterSend(approval.getRetryCount() + 1);
        return approvalRepository.claim(approval.getId(), approval.getVersion(),
                ApprovalStatusEnum.SENT_FOR_APPROVAL, instanceName, now, now.plus(delay)) == 1;
    }

    /**
     * Gives a failed send back. If the database fails too, the row stays counted and claimed, and is
     * sent again once its next attempt is due. Retrying is safe, because the version is checked.
     */
    private void release(PaymentApprovalEntity approval, Exception cause) {
        UUID paymentId = approval.getPayment().getId();
        Instant now = Instant.now();
        // The outer exception often only says "Send failed".
        String error = NestedExceptionUtils.getMostSpecificCause(cause).toString();
        if (approval.getCreatedAt().plus(properties.stuckAlertAfter()).isBefore(now)) {
            log.error("Payment {} is still not sent for approval, {} after it was created: {}",
                    paymentId, Duration.between(approval.getCreatedAt(), now), error);
        } else {
            log.warn("Could not send payment {} for approval, will retry: {}", paymentId, error);
        }

        long claimedVersion = approval.getVersion() + 1;
        for (int attempt = 1; ; attempt++) {
            try {
                if (approvalRepository.releaseAfterFailure(approval.getId(), claimedVersion,
                        ApprovalStatusEnum.WAITING_FOR_SENDING, now.plus(properties.fastRetryDelay()),
                        error, now) == 0) {
                    log.info("The approval of payment {} changed after it was claimed, not releasing it", paymentId);
                }
                return;
            } catch (RuntimeException e) {
                if (attempt >= properties.releaseMaxTries() || !pause()) {
                    log.error("Could not give back the failed send of payment {}, it stays counted", paymentId, e);
                    return;
                }
            }
        }
    }

    /** Returns false if the thread was interrupted. */
    private static boolean pause() {
        try {
            Thread.sleep(RELEASE_PAUSE);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private void failExhausted() {
        for (PaymentApprovalEntity approval : approvalRepository.findExhausted(
                SENT, Instant.now(), properties.maxAttempts(), Limit.of(properties.batchSize()))) {
            try {
                timeoutHandler.fail(approval);
            } catch (RuntimeException e) {
                log.error("Could not fail the approval of payment {}, will retry", approval.getPayment().getId(), e);
            }
        }
    }
}
