package com.boris.demo.paymentservice.services;

import com.boris.demo.paymentservice.repository.OutboxRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Deletes outbox messages once they have been published for longer than the retention period,
 * so the table doesn't grow forever. Unpublished messages are never deleted.
 */
@Slf4j
@Component
public class OutboxCleanup {

    private final OutboxRepository outboxRepository;
    private final Duration retention;

    public OutboxCleanup(OutboxRepository outboxRepository,
                         @Value("${app.outbox.retention:7d}") Duration retention) {
        this.outboxRepository = outboxRepository;
        this.retention = retention;
    }

    @Scheduled(cron = "${app.outbox.cleanup-cron:0 0 * * * *}")
    public int deleteOldPublishedMessages() {
        int deleted = outboxRepository.deletePublishedBefore(Instant.now().minus(retention));
        if (deleted > 0) {
            log.info("Deleted {} outbox messages published more than {} ago", deleted, retention);
        }
        return deleted;
    }
}
