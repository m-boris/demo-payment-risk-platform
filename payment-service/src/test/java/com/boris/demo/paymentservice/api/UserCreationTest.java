package com.boris.demo.paymentservice.api;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UserCreationTest extends ApiTestSupport {

    @Test
    void clientSuppliedIdCannotOverwriteAnExistingUser() throws Exception {
        TestUser victim = createUser();

        Map<String, Object> attack = userBody(uniqueName(), "5500 0000 0000 0004");
        attack.put("id", victim.id());
        postUser(newSubject(), attack)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", not(equalTo(victim.id().toString()))));

        getAs(victim.subject(), "/user/" + victim.id())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value(victim.fullName()));
    }

    @Test
    void aSubjectCanRegisterOnlyOneUser() throws Exception {
        TestUser user = createUser();

        postUser(user.subject(), userBody(uniqueName(), "5500 0000 0000 0004"))
                .andExpect(status().isConflict());
    }
}
