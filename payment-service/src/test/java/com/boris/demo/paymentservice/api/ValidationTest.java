package com.boris.demo.paymentservice.api;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Map;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ValidationTest extends ApiTestSupport {

    @ParameterizedTest(name = "amount {0} {1} is rejected")
    @CsvSource({
            "-5.00, USD",   // negative
            "0, USD",       // zero
            "10.001, USD",  // more decimals than the currency allows
            "10.00, JPY",   // real currency we don't support
            "10.00, XYZ",   // not an ISO 4217 code
    })
    void invalidPaymentsAreRejected(String amount, String currency) throws Exception {
        TestUser payer = createUser();
        TestUser payee = createUser();

        initPayment(payer.subject(), paymentBody(payer, payee, payer.paymentMethod(), amount, currency))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void cannotPayYourself() throws Exception {
        TestUser payer = createUser();

        initPayment(payer.subject(), paymentBody(payer, payer))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @Test
    void aPaymentNeedsAPayeeAndAPaymentMethod() throws Exception {
        TestUser payer = createUser();

        initPayment(payer.subject(), Map.of("amount", "10.00", "currency", "USD"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }

    @ParameterizedTest(name = "user with name ''{0}'', email ''{1}'', card ''{2}'' is rejected")
    @CsvSource({
            "'', a@example.com, 4111 1111 1111 1111",
            "Valid Name, not-an-email, 4111 1111 1111 1111",
            "Valid Name, a@example.com, ''",
            "Valid Name, a@example.com, card-number",
    })
    void invalidUsersAreRejected(String name, String email, String card) throws Exception {
        Map<String, Object> body = userBody(name.isEmpty() ? "" : uniqueName(), card);
        body.put("email", email);

        postUser(newSubject(), body)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    }
}
