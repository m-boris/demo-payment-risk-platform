package com.boris.demo.paymentservice.model;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.UUID;

/** Body of POST /payment/init. The payer is the authenticated caller, never a field in the body. */
public record InitPaymentRequest(
        @NotNull @Positive @Digits(integer = 18, fraction = 2) BigDecimal amount,
        @NotNull Currency currency,
        @NotNull UUID payeeId,
        @NotNull UUID paymentMethod) {
}
