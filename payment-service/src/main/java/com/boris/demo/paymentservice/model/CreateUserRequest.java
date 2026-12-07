package com.boris.demo.paymentservice.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/** Body of POST /user. Has no id: the server assigns it. */
public record CreateUserRequest(
        @NotBlank @Size(max = 200) String fullName,
        @NotBlank @Email @Size(max = 320) String email,
        List<@Valid PaymentMethodRequest> paymentMethods) {

    public List<PaymentMethodRequest> paymentMethods() {
        return paymentMethods == null ? List.of() : paymentMethods;
    }
}
