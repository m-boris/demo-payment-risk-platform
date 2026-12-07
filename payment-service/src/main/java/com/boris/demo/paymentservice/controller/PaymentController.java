package com.boris.demo.paymentservice.controller;

import com.boris.demo.paymentservice.model.InitPaymentRequest;
import com.boris.demo.paymentservice.model.PageDTO;
import com.boris.demo.paymentservice.model.Payment;
import com.boris.demo.paymentservice.services.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@Slf4j
@RestController
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping( "/payment/init" )
    public UUID doPay(@AuthenticationPrincipal Jwt jwt,
                      @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
                      @Valid @RequestBody InitPaymentRequest paymentRequest){
        UUID paymentId = paymentService.initializePayment( jwt.getSubject(), paymentRequest, idempotencyKey );
        log.info( "Payment {} initialized: {} {} to {}", paymentId, paymentRequest.amount(), paymentRequest.currency(), paymentRequest.payeeId() );
        return paymentId;
    }

    @GetMapping( "/payments" )
    public PageDTO<Payment> getPayments(@AuthenticationPrincipal Jwt jwt,
                                        @RequestParam(required = false, defaultValue = "0") int page,
                                        @RequestParam(required = false, defaultValue = "10") int size){
        return paymentService.getPayments( jwt.getSubject(), page, size );
    }

    @GetMapping( "/payment/{paymentId}" )
    public Payment getPayment( @AuthenticationPrincipal Jwt jwt, @PathVariable UUID paymentId ){
        return paymentService.getPaymentById( jwt.getSubject(), paymentId );
    }
}
