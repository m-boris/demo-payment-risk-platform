package com.boris.demo.paymentservice.api;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class OutboxTest extends ApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void aPaymentIsPublishedWithItsIdAsKey() throws Exception {
        UUID payment = pay(createUser(), createUser());

        ConsumerRecord<?, ?> message = awaitPaymentMessage(payment, Duration.ofSeconds(20));
        assertThat(message.key()).hasToString(payment.toString());
    }

    @Test
    void aPaymentIsStillPublishedWhenTheFirstSendFails() throws Exception {
        TestUser payer = createUser();
        TestUser payee = createUser();

        FailingSerializer.failNext(1);
        UUID payment = pay(payer, payee); // expects 200: the request must not depend on Kafka

        awaitPaymentMessage(payment, Duration.ofSeconds(20));
        getAs(payer.subject(), "/payments").andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void anOutboxMessageIsNotLockedWhileItIsBeingSent() throws Exception {
        TestUser payer = createUser();
        TestUser payee = createUser();

        FailingSerializer.stallNext(Duration.ofSeconds(3));
        UUID payment = pay(payer, payee);
        assertThat(FailingSerializer.awaitStallStarted(Duration.ofSeconds(10))).isTrue();

        // The publisher is now waiting on Kafka. Its row must not be locked by a transaction held open meanwhile.
        String lockedId = jdbc.queryForObject(
                "select message_key from outbox_message where message_key = ? for update nowait",
                String.class, payment.toString());
        assertThat(lockedId).isEqualTo(payment.toString());

        awaitPaymentMessage(payment, Duration.ofSeconds(20));
    }
}
