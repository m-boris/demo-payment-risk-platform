package com.boris.demo.paymentservice.services;

import com.boris.demo.paymentservice.enums.PaymentMethodNameEnum;

/**
 * Exchanges a card or account number for a payment provider's token. The service keeps only
 * the token and the last four digits; the full number must never be stored or logged.
 */
public interface CardTokenizer {

    TokenizedPaymentMethod tokenize(PaymentMethodNameEnum type, String number);

    record TokenizedPaymentMethod(String token, String last4) {
    }
}
