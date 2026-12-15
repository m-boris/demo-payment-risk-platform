package com.boris.demo.riskengine.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** payment-service owns the schema, so this creates only the columns the risk service uses. */
@SpringBootTest(properties = "spring.kafka.listener.auto-startup=false")
class PaymentRepositoryTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:17");
        }
    }

    @Autowired
    private PaymentRepository repository;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void createTables() {
        jdbc.execute("drop table if exists payment_approval, payment");
        jdbc.execute("""
                create table payment (id uuid primary key, payment_status varchar(255),
                                      status_reason varchar(255), last_modified_date timestamp(6))""");
        jdbc.execute("""
                create table payment_approval (payment_id uuid unique references payment, status varchar(255) not null,
                                               version bigint not null, updated_at timestamptz)""");
    }

    @ParameterizedTest
    @CsvSource({
            "true,  SENT_FOR_APPROVAL,   APPROVED, ACCEPTED, APPROVED_BY_RISK_ENGINE",
            "false, SENT_FOR_APPROVAL,   DENIED,   REJECTED, DENIED_BY_RISK_ENGINE",
            "true,  WAITING_FOR_SENDING, APPROVED, ACCEPTED, APPROVED_BY_RISK_ENGINE",
    })
    void aDecisionFinalizesTheApprovalAndThePayment(boolean approved, String from, String approvalStatus,
                                                    String paymentStatus, String reason) {
        UUID payment = insert("PENDING", from);

        assertThat(repository.applyDecision(payment, approved)).isTrue();

        assertThat(approval(payment)).containsEntry("status", approvalStatus).containsEntry("version", 3L);
        assertThat(payment(payment)).containsEntry("payment_status", paymentStatus).containsEntry("status_reason", reason);
        assertThat(payment(payment).get("last_modified_date")).isNotNull();
    }

    @Test
    void theFirstDecisionWins() {
        UUID payment = insert("PENDING", "SENT_FOR_APPROVAL");
        repository.applyDecision(payment, true);

        assertThat(repository.applyDecision(payment, false)).isFalse();

        assertThat(approval(payment)).containsEntry("status", "APPROVED").containsEntry("version", 3L);
        assertThat(payment(payment)).containsEntry("payment_status", "ACCEPTED");
    }

    @Test
    void lateDecisionAfterFailureIsIgnored() {
        UUID payment = insert("REJECTED", "APPROVAL_FAILED");
        jdbc.update("update payment set status_reason = 'NO_DECISION_FROM_RISK_ENGINE'");

        assertThat(repository.applyDecision(payment, true)).isFalse();

        assertThat(approval(payment)).containsEntry("status", "APPROVAL_FAILED").containsEntry("version", 2L);
        assertThat(payment(payment)).containsEntry("payment_status", "REJECTED")
                .containsEntry("status_reason", "NO_DECISION_FROM_RISK_ENGINE");
    }

    @Test
    void bothTablesChangeOrNeitherDoes() {
        UUID payment = insert("PENDING", "SENT_FOR_APPROVAL");
        jdbc.execute("alter table payment add check (payment_status = 'PENDING')"); // makes the second update fail

        assertThatThrownBy(() -> repository.applyDecision(payment, true)).isInstanceOf(DataAccessException.class);

        assertThat(approval(payment)).containsEntry("status", "SENT_FOR_APPROVAL").containsEntry("version", 2L);
    }

    private UUID insert(String paymentStatus, String approvalStatus) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into payment (id, payment_status) values (?, ?)", id, paymentStatus);
        jdbc.update("insert into payment_approval (payment_id, status, version) values (?, ?, 2)", id, approvalStatus);
        return id;
    }

    private Map<String, Object> approval(UUID payment) {
        return jdbc.queryForMap("select * from payment_approval where payment_id = ?", payment);
    }

    private Map<String, Object> payment(UUID payment) {
        return jdbc.queryForMap("select * from payment where id = ?", payment);
    }
}
