package com.boris.demo.paymentservice.entity;

import com.boris.demo.paymentservice.enums.PaymentStatusEnum;
import lombok.*;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.Currency;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table( name="payment" )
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
}
