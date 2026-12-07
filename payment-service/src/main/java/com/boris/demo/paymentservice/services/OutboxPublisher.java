package com.boris.demo.paymentservice.services;

import com.boris.demo.paymentservice.entity.OutboxMessageEntity;
import com.boris.demo.paymentservice.repository.OutboxRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Limit;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.TimeUnit;

/**
 * Publishes outbox messages to Kafka until each one is acknowledged.
 * <p>
 * No transaction or row lock is held while waiting on Kafka: the batch is read, then each message
 * is sent and marked published in its own short update. Delivery is at least once. A message is
 * sent again if marking it fails, and when several instances run they may send the same message;
 * consumers must be idempotent (the risk service only moves a payment out of PENDING once).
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
    public void publishPending() {
        for (OutboxMessageEntity message : outboxRepository.findByPublishedAtIsNullOrderByCreatedAt(Limit.of(BATCH_SIZE))) {
            try {
                kafkaTemplate.send(message.getTopic(), message.getMessageKey(), message.getPayload())
                        .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                // Stop here to keep messages in order; this one and the rest are retried next run.
                log.warn("Could not publish outbox message {}, will retry: {}", message.getId(), e.toString());
                return;
            }
            outboxRepository.markPublished(message.getId(), Instant.now());
        }
    }
}
