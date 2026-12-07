package com.boris.demo.paymentservice.services.impl;

import com.boris.demo.paymentservice.services.CardTokenizer;
import com.boris.demo.paymentservice.enums.PaymentMethodNameEnum;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Stand-in until a real payment provider is integrated: issues a random token and discards the
 * number, so nothing can be charged with it. Replace with the provider's tokenization API.
 */
@Component
public class LocalCardTokenizer implements CardTokenizer {

    @Override
    public TokenizedPaymentMethod tokenize(PaymentMethodNameEnum type, String number) {
        String digits = number.replaceAll("\\D", "");
        return new TokenizedPaymentMethod("local_" + UUID.randomUUID(), digits.substring(digits.length() - 4));
    }
}
