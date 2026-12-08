package com.boris.demo.paymentservice.api;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.Config;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.config.TopicConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaAdmin;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaTopicTest extends ApiTestSupport {

    @Autowired
    private KafkaAdmin kafkaAdmin;

    @Test
    void thePaymentTopicKeepsMessagesForSevenDays() throws Exception {
        Config config = paymentTopicConfig();

        assertThat(config.get(TopicConfig.RETENTION_MS_CONFIG).value())
                .isEqualTo(String.valueOf(Duration.ofDays(7).toMillis()));
        assertThat(config.get(TopicConfig.CLEANUP_POLICY_CONFIG).value())
                .isEqualTo(TopicConfig.CLEANUP_POLICY_DELETE);
    }

    private Config paymentTopicConfig() throws Exception {
        ConfigResource topic = new ConfigResource(ConfigResource.Type.TOPIC, PAYMENT_TOPIC);
        try (AdminClient admin = AdminClient.create(kafkaAdmin.getConfigurationProperties())) {
            return admin.describeConfigs(List.of(topic)).all().get(30, TimeUnit.SECONDS).get(topic);
        }
    }
}
