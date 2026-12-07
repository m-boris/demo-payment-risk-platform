package com.boris.demo.paymentservice.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CardDataTest extends ApiTestSupport {

    private static final String CARD = "4000 0566 5566 5556";
    private static final String CARD_DIGITS = "4000056655665556";

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void responsesShowOnlyTheLastFourDigits() throws Exception {
        String subject = newSubject();
        String created = postUser(subject, userBody(uniqueName(), CARD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentMethods[0].last4").value("5556"))
                .andReturn().getResponse().getContentAsString();
        assertThat(created).doesNotContain(CARD_DIGITS).doesNotContain(CARD);

        UUID id = UUID.fromString(JSON.readTree(created).get("id").asString());
        String fetched = getAs(subject, "/user/" + id).andReturn().getResponse().getContentAsString();
        assertThat(fetched).doesNotContain(CARD_DIGITS).doesNotContain(CARD);
    }

    @Test
    void theFullCardNumberIsNotStored() throws Exception {
        postUser(newSubject(), userBody(uniqueName(), CARD)).andExpect(status().isOk());

        List<Map<String, Object>> rows = jdbc.queryForList("select * from payment_methods");
        assertThat(rows.toString()).doesNotContain(CARD_DIGITS).doesNotContain(CARD);
    }
}
