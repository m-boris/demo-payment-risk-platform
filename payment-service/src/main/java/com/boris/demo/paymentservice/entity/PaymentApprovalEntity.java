package com.boris.demo.paymentservice.entity;

import com.boris.demo.paymentservice.enums.ApprovalStatusEnum;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Tracks one payment's approval by the risk engine, from creation to a final status. It is written
 * in the same transaction as the payment and afterwards changed only by the conditional updates in
 * {@link com.boris.demo.paymentservice.repository.PaymentApprovalRepository} and the risk service.
 */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "payment_approval", indexes = @Index(columnList = "status, next_attempt_at"))
public class PaymentApprovalEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payment_id", nullable = false, unique = true, updatable = false)
    private PaymentEntity payment;

    /**
     * Optimistic lock: starts at 1 and goes up on every change. Deliberately not {@code @Version},
     * because the updates check and increment it themselves.
     */
    @Column(nullable = false)
    private long version;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ApprovalStatusEnum status;

    /** Sends so far. Incremented before each send and given back if Kafka fails. */
    @Column(nullable = false)
    private int retryCount;

    /** The service instance that last claimed the row. */
    private String instanceName;

    /** When the row was last claimed for sending. */
    private Instant sentAt;

    /** The row can't be claimed again before this time. */
    @Column(nullable = false)
    private Instant nextAttemptAt;

    /** The Kafka message. */
    @Column(nullable = false, updatable = false, columnDefinition = "text")
    private String payload;

    /** Why the last send failed, if it did. */
    @Column(columnDefinition = "text")
    private String lastError;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    public PaymentApprovalEntity(PaymentEntity payment, String payload, Instant now) {
        this.payment = payment;
        this.payload = payload;
        this.version = 1;
        this.status = ApprovalStatusEnum.WAITING_FOR_SENDING;
        this.nextAttemptAt = now;
        this.createdAt = now;
        this.updatedAt = now;
    }
}
