package com.boris.demo.paymentservice.services.impl;

import com.boris.demo.paymentservice.entity.PaymentEntity;
import com.boris.demo.paymentservice.entity.PaymentMethodEntity;
import com.boris.demo.paymentservice.entity.UserEntity;
import com.boris.demo.paymentservice.enums.PaymentStatusEnum;
import com.boris.demo.paymentservice.exception.ApiException;
import com.boris.demo.paymentservice.idempotency.IdempotencyKeyEntity;
import com.boris.demo.paymentservice.idempotency.IdempotencyKeyRepository;
import com.boris.demo.paymentservice.mappers.PaymentMapper;
import com.boris.demo.paymentservice.model.InitPaymentRequest;
import com.boris.demo.paymentservice.model.PageDTO;
import com.boris.demo.paymentservice.model.Payment;
import com.boris.demo.paymentservice.model.PaymentRequest;
import com.boris.demo.paymentservice.outbox.OutboxMessageEntity;
import com.boris.demo.paymentservice.outbox.OutboxRepository;
import com.boris.demo.paymentservice.repository.JpaPaymentEntity;
import com.boris.demo.paymentservice.repository.JpaPaymentMethodRepository;
import com.boris.demo.paymentservice.repository.JpaUserRepository;
import com.boris.demo.paymentservice.services.CurrencyService;
import com.boris.demo.paymentservice.services.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Transactional
@Service
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService {

    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 255;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JpaUserRepository jpaUserRepository;
    private final JpaPaymentMethodRepository jpaPaymentMethodRepository;
    private final JpaPaymentEntity jpaPaymentEntity;
    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final OutboxRepository outboxRepository;
    private final CurrencyService currencyService;
    private final PaymentMapper paymentMapper;

    @Value("${PAYMENT_TOPIC_NAME:payment_topic}")
    private String paymentTopic;

    @Override
    public UUID initializePayment(String subject, InitPaymentRequest request, String idempotencyKey) {
        UserEntity payer = jpaUserRepository.findBySubject(subject)
                .orElseThrow(() -> ApiException.forbidden("Create your user before making payments"));

        String requestHash = hash(request);
        if (idempotencyKey != null) {
            Optional<UUID> previous = previousPayment(subject, idempotencyKey, requestHash);
            if (previous.isPresent()) {
                return previous.get();
            }
        }

        if (!currencyService.getSupportedCurrencyCodes().contains(request.currency().getCurrencyCode())) {
            throw ApiException.badRequest("Currency " + request.currency().getCurrencyCode() + " is not supported");
        }
        UserEntity payee = jpaUserRepository.findById(request.payeeId())
                .orElseThrow(() -> ApiException.notFound("Payee not found"));
        if (payee.getId().equals(payer.getId())) {
            throw ApiException.badRequest("You cannot pay yourself");
        }
        PaymentMethodEntity paymentMethod = payer.getPaymentMethods().stream()
                .filter(m -> m.getId().equals(request.paymentMethod()))
                .findFirst()
                .orElseThrow(() -> jpaPaymentMethodRepository.existsById(request.paymentMethod())
                        ? ApiException.forbidden("The payment method is not yours")
                        : ApiException.notFound("Payment method not found"));

        PaymentEntity payment = new PaymentEntity();
        payment.setAmount(request.amount());
        payment.setCurrency(request.currency());
        payment.setPaymentStatus(PaymentStatusEnum.PENDING);
        payment.setUser(payer);
        payment.setPayee(payee);
        payment.setPaymentMethod(paymentMethod);
        payment = jpaPaymentEntity.save(payment);

        // Same transaction as the payment: either both exist or neither does.
        outboxRepository.save(new OutboxMessageEntity(paymentTopic, payment.getId().toString(), paymentMessage(payment)));
        if (idempotencyKey != null) {
            // Flush now, so a concurrent request with the same key fails here (409) and rolls back.
            idempotencyKeyRepository.saveAndFlush(new IdempotencyKeyEntity(subject, idempotencyKey, requestHash, payment.getId()));
        }
        return payment.getId();
    }

    private Optional<UUID> previousPayment(String subject, String idempotencyKey, String requestHash) {
        if (idempotencyKey.isBlank() || idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH) {
            throw ApiException.badRequest("Idempotency-Key must be 1 to " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        return idempotencyKeyRepository.findBySubjectAndIdempotencyKey(subject, idempotencyKey)
                .map(previous -> {
                    if (!previous.getRequestHash().equals(requestHash)) {
                        throw ApiException.unprocessable("This Idempotency-Key was already used for a different payment");
                    }
                    return previous.getPaymentId();
                });
    }

    @Override
    @Transactional(readOnly = true)
    public PageDTO<Payment> getPayments(String subject, int page, int size) {
        PageDTO<Payment> pageDTO = new PageDTO<>();
        PageRequest pageRequest = PageRequest.of(page, size, Sort.Direction.DESC, "lastModifiedDate");
        Optional<UserEntity> caller = jpaUserRepository.findBySubject(subject);
        if (caller.isEmpty()) {
            pageDTO.setContent(java.util.List.of());
            return pageDTO;
        }
        UUID callerId = caller.get().getId();
        Page<PaymentEntity> pageEntity = jpaPaymentEntity.findByUser_IdOrPayee_Id(callerId, callerId, pageRequest);
        pageDTO.setPageNumber(pageEntity.getNumber());
        pageDTO.setTotalElements(pageEntity.getTotalElements());
        pageDTO.setTotalPages(pageEntity.getTotalPages());
        pageDTO.setContent(pageEntity.getContent().stream().map(paymentMapper::paymentEntityToPayment).toList());
        return pageDTO;
    }

    @Override
    @Transactional(readOnly = true)
    public Payment getPaymentById(String subject, UUID paymentId) {
        UUID callerId = jpaUserRepository.findBySubject(subject).map(UserEntity::getId).orElse(null);
        return jpaPaymentEntity.findById(paymentId)
                // Someone else's payment looks the same as a missing one.
                .filter(p -> p.getUser().getId().equals(callerId) || p.getPayee().getId().equals(callerId))
                .map(paymentMapper::paymentEntityToPayment)
                .orElseThrow(() -> ApiException.notFound("Payment not found"));
    }

    private static String paymentMessage(PaymentEntity payment) {
        PaymentRequest message = PaymentRequest.builder()
                .id(payment.getId())
                .amount(payment.getAmount())
                .currency(payment.getCurrency())
                .userId(payment.getUser().getId())
                .payeeId(payment.getPayee().getId())
                .paymentMethod(payment.getPaymentMethod().getId())
                .creationDate(payment.getCreationDate())
                .build();
        return JSON.writeValueAsString(message);
    }

    private static String hash(InitPaymentRequest request) {
        String canonical = String.join("|",
                request.amount().stripTrailingZeros().toPlainString(),
                request.currency().getCurrencyCode(),
                request.payeeId().toString(),
                request.paymentMethod().toString());
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }
}
