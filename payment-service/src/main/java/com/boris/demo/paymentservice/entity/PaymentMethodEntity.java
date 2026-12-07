package com.boris.demo.paymentservice.entity;

import com.boris.demo.paymentservice.enums.PaymentMethodNameEnum;
import lombok.Getter;
import lombok.Setter;

import jakarta.persistence.*;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table( name="payment_methods" )
public class PaymentMethodEntity extends Auditable{

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    private PaymentMethodNameEnum paymentMethodName;

    /** The payment provider's token for this card or account. The number itself is never stored. */
    @Column(nullable = false)
    private String providerToken;

    @Column(nullable = false, length = 4)
    private String last4;
}
