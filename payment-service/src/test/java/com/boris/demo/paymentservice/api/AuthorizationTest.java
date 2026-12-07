package com.boris.demo.paymentservice.api;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthorizationTest extends ApiTestSupport {

    @Test
    void requestsWithoutATokenAreRejected() throws Exception {
        mvc.perform(get("/payments")).andExpect(status().isUnauthorized());
        postJson(post("/user"), userBody(uniqueName(), "4111 1111 1111 1111")).andExpect(status().isUnauthorized());
    }

    @Test
    void currencyCodesArePublic() throws Exception {
        mvc.perform(get("/currency/supported/codes")).andExpect(status().isOk());
    }

    @Test
    void thePayerIsTheAuthenticatedUserNotTheRequestBody() throws Exception {
        TestUser alice = createUser();
        TestUser bob = createUser();
        TestUser carol = createUser();

        // Bob claims to be Alice in the body but pays with his own card.
        var body = paymentBody(alice, carol, bob.paymentMethod(), "10.00", "USD");
        String id = initPayment(bob.subject(), body).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        getAs(bob.subject(), "/payment/" + JSON.readValue(id, String.class))
                .andExpect(jsonPath("$.user.id").value(bob.id().toString()));
    }

    @Test
    void cannotPayWithSomeoneElsesPaymentMethod() throws Exception {
        TestUser alice = createUser();
        TestUser bob = createUser();

        initPayment(bob.subject(), paymentBody(bob, alice, alice.paymentMethod(), "10.00", "USD"))
                .andExpect(status().isForbidden());
    }

    @Test
    void cannotAddAPaymentMethodToSomeoneElse() throws Exception {
        TestUser alice = createUser();
        TestUser bob = createUser();

        var method = java.util.Map.of("paymentMethodName", "VISA", "paymentData", "5500 0000 0000 0004");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/user/" + alice.id() + "/add-payment-method").with(as(bob.subject()))
                        .contentType("application/json").content(JSON.writeValueAsString(method)))
                .andExpect(status().isForbidden());
    }

    @Test
    void aPaymentIsVisibleOnlyToPayerAndPayee() throws Exception {
        TestUser alice = createUser();
        TestUser bob = createUser();
        TestUser eve = createUser();
        UUID payment = pay(alice, bob);

        getAs(alice.subject(), "/payment/" + payment).andExpect(status().isOk());
        getAs(bob.subject(), "/payment/" + payment).andExpect(status().isOk());
        getAs(eve.subject(), "/payment/" + payment).andExpect(status().isNotFound());
    }

    @Test
    void thePaymentListShowsOnlyTheCallersPayments() throws Exception {
        TestUser alice = createUser();
        TestUser bob = createUser();
        TestUser eve = createUser();
        pay(alice, bob);

        getAs(alice.subject(), "/payments").andExpect(jsonPath("$.totalElements").value(1));
        getAs(eve.subject(), "/payments").andExpect(jsonPath("$.totalElements").value(0));
    }
}
