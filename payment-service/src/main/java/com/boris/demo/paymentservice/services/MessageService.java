package com.boris.demo.paymentservice.services;

import com.boris.demo.paymentservice.model.PaymentRequest;

public interface MessageService {
    void sendPaymentRequest(PaymentRequest paymentRequest);
}
