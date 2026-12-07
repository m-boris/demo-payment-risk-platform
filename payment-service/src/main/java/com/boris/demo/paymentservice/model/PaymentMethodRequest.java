package com.boris.demo.paymentservice.model;

import com.boris.demo.paymentservice.enums.PaymentMethodNameEnum;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** A card or bank account number to add. Only its provider token and last 4 digits are kept. */
public record PaymentMethodRequest(
        @NotNull PaymentMethodNameEnum paymentMethodName,
        @NotBlank
        @Pattern(regexp = "\\d[\\d -]{2,32}\\d", message = "must be 4 to 34 digits, optionally separated by spaces or dashes")
        String paymentData) {

    @Override
    public String toString() {
        return "PaymentMethodRequest[paymentMethodName=" + paymentMethodName + ", paymentData=<redacted>]";
    }
}
