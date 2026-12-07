package com.boris.demo.paymentservice.repository;

import com.boris.demo.paymentservice.entity.PaymentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JpaPaymentEntity extends JpaRepository<PaymentEntity, UUID> {
}
