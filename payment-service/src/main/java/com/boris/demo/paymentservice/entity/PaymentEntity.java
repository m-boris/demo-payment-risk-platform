package com.boris.demo.paymentservice.entity;

import com.boris.demo.paymentservice.enums.PaymentStatusEnum;
import com.boris.demo.paymentservice.enums.PaymentStatusReasonEnum;
import lombok.*;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table( name="payment",
        // A payer's Idempotency-Key identifies one payment. Postgres allows many NULL keys.
        uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "idempotency_key"}) )
public class PaymentEntity extends Auditable {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column( precision=20, scale=2 )
    private BigDecimal amount;

    private Currency currency;

    @ManyToOne(cascade = CascadeType.REFRESH)
    @JoinColumn(name = "user_id", referencedColumnName = "id")
    private UserEntity user;

    @ManyToOne(cascade = CascadeType.REFRESH)
    @JoinColumn(name = "payee_id", referencedColumnName = "id")
    private UserEntity payee;

    @ManyToOne(cascade = CascadeType.REFRESH)
    @JoinColumn(name = "payment_method_id", referencedColumnName = "id")
    private PaymentMethodEntity paymentMethod;

    @Enumerated(EnumType.STRING)
    private PaymentStatusEnum paymentStatus;

    /** Why the payment was accepted or rejected. Null while it is pending. */
    @Enumerated(EnumType.STRING)
    private PaymentStatusReasonEnum statusReason;

    /** The Idempotency-Key the payer sent, if any. */
    @Column(name = "idempotency_key")
    private String idempotencyKey;

    /** SHA-256 of the request, to tell a retry from a different payment that reuses the key. */
    @Column(length = 64)
    private String requestHash;
}
