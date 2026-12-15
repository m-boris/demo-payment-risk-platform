package com.boris.demo.paymentservice.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

import java.time.Duration;

/**
 * Creates payment_topic with an explicit retention policy instead of relying on broker defaults.
 * <p>
 * Kafka is not the system of record: every payment is in PostgreSQL, and its approval row keeps
 * the message and sends it again if no decision arrives. Retention only has to cover the longest time the
 * risk service may be down or behind. A consumer that falls further behind than that loses
 * messages, so alert on consumer lag well before it gets close.
 */
@Configuration
public class KafkaTopicConfig {

    @Bean
    NewTopic paymentTopic(@Value("${PAYMENT_TOPIC_NAME:payment_topic}") String name,
                          @Value("${app.kafka.payment-topic.partitions:1}") int partitions,
                          @Value("${app.kafka.payment-topic.replicas:1}") int replicas,
                          @Value("${app.kafka.payment-topic.retention:7d}") Duration retention) {
        return TopicBuilder.name(name)
                .partitions(partitions)
                .replicas(replicas)
                // Delete old segments (not compaction): each payment message is a one-off event.
                .config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(retention.toMillis()))
                .build();
    }
}
