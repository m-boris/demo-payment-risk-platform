package com.boris.demo.paymentservice.outbox;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * Publishes outbox messages to Kafka until each one is acknowledged. Delivery is at least once:
 * if the commit after a successful send fails, the message is sent again, so consumers must be
 * idempotent (the risk service only moves a payment out of PENDING once).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxPublisher {

    private static final int BATCH_SIZE = 100;
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final OutboxRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval:500ms}")
    @Transactional
    public void publishPending() {
        for (OutboxMessageEntity message : outboxRepository.lockUnpublished(BATCH_SIZE)) {
            try {
                kafkaTemplate.send(message.getTopic(), message.getMessageKey(), message.getPayload())
                        .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                message.setPublishedAt(Instant.now());
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                // Stop here to keep messages in order; this one and the rest are retried next run.
                log.warn("Could not publish outbox message {}, will retry: {}", message.getId(), e.toString());
                return;
            }
        }
    }
}
