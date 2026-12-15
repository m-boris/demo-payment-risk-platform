package com.boris.demo.paymentservice.api;

import com.boris.demo.paymentservice.TestcontainersConfiguration;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Shared setup for API tests: real Postgres and Kafka (Testcontainers), MockMvc, and JWTs
 * minted by spring-security-test. Every test class extending this shares one Spring context.
 */
@SpringBootTest(properties = {
        "JWT_ISSUER_URI=https://issuer.test",
        // Fail fast when the broker is unreachable, so approval tests don't wait minutes.
        "spring.kafka.producer.properties.max.block.ms=2000",
        "spring.kafka.producer.properties.request.timeout.ms=2000",
        "spring.kafka.producer.properties.delivery.timeout.ms=3000",
        // Tests run the sender themselves, so that a background run can't interfere.
        "app.approval.poll-interval=1h",
        "app.instance-name=test-instance",
        "spring.kafka.producer.value-serializer=com.boris.demo.paymentservice.api.FailingSerializer",
})
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FailingTestController.class})
public abstract class ApiTestSupport {

    protected static final String PAYMENT_TOPIC = "payment_topic";
    protected static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    protected MockMvc mvc;

    @Autowired
    private ConsumerFactory<?, ?> consumerFactory;

    protected record TestUser(String subject, UUID id, String fullName, List<UUID> paymentMethodIds) {
        UUID paymentMethod() {
            return paymentMethodIds.getFirst();
        }
    }

    protected static String newSubject() {
        return "subject-" + UUID.randomUUID();
    }

    protected static RequestPostProcessor as(String subject) {
        return jwt().jwt(j -> j.subject(subject));
    }

    protected static String uniqueName() {
        return "Test User " + UUID.randomUUID().toString().substring(0, 8);
    }

    protected static Map<String, Object> userBody(String fullName, String cardNumber) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fullName", fullName);
        body.put("email", "test.user@example.com");
        body.put("paymentMethods", List.of(Map.of("paymentMethodName", "VISA", "paymentData", cardNumber)));
        return body;
    }

    protected ResultActions postJson(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body)));
    }

    protected ResultActions postUser(String subject, Object body) throws Exception {
        return postJson(post("/user").with(as(subject)), body);
    }

    protected TestUser createUser() throws Exception {
        return createUser(newSubject());
    }

    protected TestUser createUser(String subject) throws Exception {
        String name = uniqueName();
        String response = postUser(subject, userBody(name, "4111 1111 1111 1111"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode node = JSON.readTree(response);
        List<UUID> methods = new ArrayList<>();
        node.get("paymentMethods").forEach(m -> methods.add(UUID.fromString(m.get("id").asString())));
        return new TestUser(subject, UUID.fromString(node.get("id").asString()), name, methods);
    }

    protected static Map<String, Object> paymentBody(TestUser payer, TestUser payee, UUID paymentMethod,
                                                     String amount, String currency) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", payer.id()); // ignored by the server: the payer comes from the token
        body.put("payeeId", payee.id());
        body.put("paymentMethod", paymentMethod);
        body.put("amount", amount);
        body.put("currency", currency);
        return body;
    }

    protected static Map<String, Object> paymentBody(TestUser payer, TestUser payee) {
        return paymentBody(payer, payee, payer.paymentMethod(), "70.50", "USD");
    }

    protected ResultActions initPayment(String subject, Object body) throws Exception {
        return postJson(post("/payment/init").with(as(subject)), body);
    }

    protected ResultActions initPayment(String subject, Object body, String idempotencyKey) throws Exception {
        return postJson(post("/payment/init").with(as(subject)).header("Idempotency-Key", idempotencyKey), body);
    }

    protected UUID pay(TestUser payer, TestUser payee) throws Exception {
        String response = initPayment(payer.subject(), paymentBody(payer, payee))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JSON.readValue(response, String.class));
    }

    protected ResultActions getAs(String subject, String path) throws Exception {
        return mvc.perform(get(path).with(as(subject)));
    }

    /** Every message sent so far for the payment. */
    protected List<ConsumerRecord<?, ?>> paymentMessages(UUID paymentId) {
        Properties props = new Properties();
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<?, ?> consumer = consumerFactory.createConsumer("test-" + UUID.randomUUID(), null, null, props)) {
            List<TopicPartition> partitions = consumer.partitionsFor(PAYMENT_TOPIC).stream()
                    .map(p -> new TopicPartition(p.topic(), p.partition())).toList();
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            Map<TopicPartition, Long> end = consumer.endOffsets(partitions);
            List<ConsumerRecord<?, ?>> found = new ArrayList<>();
            while (partitions.stream().anyMatch(p -> consumer.position(p) < end.get(p))) {
                consumer.poll(Duration.ofMillis(200)).forEach(r -> {
                    if (paymentId.toString().equals(r.key())) {
                        found.add(r);
                    }
                });
            }
            return found;
        }
    }
}
