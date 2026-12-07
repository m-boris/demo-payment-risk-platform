package com.boris.demo.paymentservice.api;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ErrorResponseTest extends ApiTestSupport {

    private static final String PROBLEM_JSON = "application/problem+json";

    @Test
    void supportedCurrenciesUseIsoCodes() throws Exception {
        mvc.perform(get("/currency/supported/codes"))
                .andExpect(jsonPath("$", hasItem("ILS")))
                .andExpect(jsonPath("$", not(hasItem("NIS"))));
    }

    @Test
    void aDuplicateUserIsAConflict() throws Exception {
        TestUser existing = createUser();

        postUser(newSubject(), userBody(existing.fullName(), "5500 0000 0000 0004"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON));
    }

    @Test
    void aMissingPaymentIsNotFound() throws Exception {
        getAs(newSubject(), "/payment/" + UUID.randomUUID())
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON));
    }

    @Test
    void aMissingUserIsNotFound() throws Exception {
        getAs(newSubject(), "/user/" + UUID.randomUUID())
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON));
    }

    @Test
    void payingAMissingPayeeIsNotFound() throws Exception {
        TestUser payer = createUser();
        TestUser ghost = new TestUser(newSubject(), UUID.randomUUID(), "ghost", java.util.List.of());

        initPayment(payer.subject(), paymentBody(payer, ghost))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON));
    }

    @Test
    void anUnexpectedErrorIsAGeneric500() throws Exception {
        getAs(newSubject(), "/test/unexpected-failure")
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(content().string(not(containsString(FailingTestController.INTERNAL_DETAIL))));
    }
}
