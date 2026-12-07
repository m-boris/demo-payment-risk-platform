package com.boris.demo.paymentservice.api;

import com.boris.demo.paymentservice.services.OutboxCleanup;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OutboxCleanupTest extends ApiTestSupport {

    private static final String TOPIC = "outbox_cleanup_test";

    @Autowired
    private OutboxCleanup outboxCleanup;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void publishedMessagesOlderThanTheRetentionAreDeleted() {
        String old = insert(daysAgo(30), daysAgo(8));

        outboxCleanup.deleteOldPublishedMessages();

        assertThat(exists(old)).isFalse();
    }

    @Test
    void recentlyPublishedMessagesAreKept() {
        String recent = insert(daysAgo(30), daysAgo(1));

        outboxCleanup.deleteOldPublishedMessages();

        assertThat(exists(recent)).isTrue();
    }

    @Test
    void unpublishedMessagesAreNeverDeleted() {
        String unpublished = insert(daysAgo(30), null);

        outboxCleanup.deleteOldPublishedMessages();

        assertThat(exists(unpublished)).isTrue();
    }

    private String insert(Instant createdAt, Instant publishedAt) {
        String key = UUID.randomUUID().toString();
        jdbc.update("""
                        insert into outbox_message (id, topic, message_key, payload, created_at, published_at)
                        values (?, ?, ?, '{}', ?, ?)""",
                UUID.randomUUID(), TOPIC, key, Timestamp.from(createdAt),
                publishedAt == null ? null : Timestamp.from(publishedAt));
        return key;
    }

    private boolean exists(String key) {
        return jdbc.queryForObject("select count(*) from outbox_message where message_key = ?", Integer.class, key) > 0;
    }

    private static Instant daysAgo(int days) {
        return Instant.now().minus(Duration.ofDays(days));
    }
}
