package com.boris.demo.paymentservice.services;

import com.boris.demo.paymentservice.model.InitPaymentRequest;
import com.boris.demo.paymentservice.model.PageDTO;
import com.boris.demo.paymentservice.model.Payment;

import java.util.UUID;

public interface PaymentService {
    /** Creates a PENDING payment for the caller; a repeated idempotency key returns the original payment. */
    UUID initializePayment(String subject, InitPaymentRequest request, String idempotencyKey);

    PageDTO<Payment> getPayments(String subject, int page, int size);

    Payment getPaymentById(String subject, UUID paymentId);
}
