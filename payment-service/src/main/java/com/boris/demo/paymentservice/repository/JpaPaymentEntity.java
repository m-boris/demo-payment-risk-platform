package com.boris.demo.paymentservice.repository;

import com.boris.demo.paymentservice.entity.PaymentEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface JpaPaymentEntity extends JpaRepository<PaymentEntity, UUID> {

    Page<PaymentEntity> findByUser_IdOrPayee_Id(UUID userId, UUID payeeId, Pageable pageable);

    Optional<PaymentEntity> findByUser_IdAndIdempotencyKey(UUID userId, String idempotencyKey);
}
