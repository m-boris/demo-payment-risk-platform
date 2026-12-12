package com.boris.demo.paymentservice.repository;

import com.boris.demo.paymentservice.entity.PaymentEntity;
import com.boris.demo.paymentservice.enums.PaymentStatusEnum;
import com.boris.demo.paymentservice.enums.PaymentStatusReasonEnum;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Date;
import java.util.Optional;
import java.util.UUID;

public interface JpaPaymentEntity extends JpaRepository<PaymentEntity, UUID> {

    Page<PaymentEntity> findByUser_IdOrPayee_Id(UUID userId, UUID payeeId, Pageable pageable);

    Optional<PaymentEntity> findByUser_IdAndIdempotencyKey(UUID userId, String idempotencyKey);

    /** Sets lastModifiedDate itself, because bulk updates bypass auditing. Needs a transaction. */
    @Modifying
    @Query("""
            update PaymentEntity p
            set p.paymentStatus    = :rejected,
                p.statusReason     = :reason,
                p.lastModifiedDate = :now
            where p.id = :id and p.paymentStatus = :pending
            """)
    int rejectIfPending(@Param("id") UUID id,
                        @Param("rejected") PaymentStatusEnum rejected,
                        @Param("pending") PaymentStatusEnum pending,
                        @Param("reason") PaymentStatusReasonEnum reason,
                        @Param("now") Date now);
}
