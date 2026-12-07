package com.boris.demo.paymentservice.api;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class IdempotencyTest extends ApiTestSupport {

    @Test
    void aRetryWithTheSameKeyReturnsTheSamePayment() throws Exception {
        TestUser payer = createUser();
        TestUser payee = createUser();
        String key = UUID.randomUUID().toString();

        String first = initPayment(payer.subject(), paymentBody(payer, payee), key)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String retry = initPayment(payer.subject(), paymentBody(payer, payee), key)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(retry).isEqualTo(first);
        getAs(payer.subject(), "/payments").andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void reusingAKeyForADifferentPaymentIsRejected() throws Exception {
        TestUser payer = createUser();
        TestUser payee = createUser();
        String key = UUID.randomUUID().toString();

        initPayment(payer.subject(), paymentBody(payer, payee), key).andExpect(status().isOk());
        initPayment(payer.subject(), paymentBody(payer, payee, payer.paymentMethod(), "99.00", "USD"), key)
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void keysAreScopedToTheCaller() throws Exception {
        TestUser alice = createUser();
        TestUser bob = createUser();
        String key = UUID.randomUUID().toString();

        String fromAlice = initPayment(alice.subject(), paymentBody(alice, bob), key)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String fromBob = initPayment(bob.subject(), paymentBody(bob, alice), key)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(fromBob).isNotEqualTo(fromAlice);
    }
}
