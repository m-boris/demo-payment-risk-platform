package com.boris.demo.paymentservice.idempotency;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** Remembers which payment a caller's Idempotency-Key created, and for which request. */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "idempotency_key",
        uniqueConstraints = @UniqueConstraint(columnNames = {"subject", "idempotency_key"}))
public class IdempotencyKeyEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private String subject;

    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    @Column(nullable = false)
    private String requestHash;

    @Column(nullable = false)
    private UUID paymentId;

    @Column(nullable = false)
    private Instant createdAt;

    public IdempotencyKeyEntity(String subject, String idempotencyKey, String requestHash, UUID paymentId) {
        this.subject = subject;
        this.idempotencyKey = idempotencyKey;
        this.requestHash = requestHash;
        this.paymentId = paymentId;
        this.createdAt = Instant.now();
    }
}
