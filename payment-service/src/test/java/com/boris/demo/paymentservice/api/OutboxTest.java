package com.boris.demo.paymentservice.api;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class OutboxTest extends ApiTestSupport {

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
}
