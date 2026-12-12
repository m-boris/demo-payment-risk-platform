package com.boris.demo.paymentservice.services;

import com.boris.demo.paymentservice.entity.PaymentApprovalEntity;
import com.boris.demo.paymentservice.enums.ApprovalStatusEnum;
import com.boris.demo.paymentservice.enums.PaymentStatusEnum;
import com.boris.demo.paymentservice.enums.PaymentStatusReasonEnum;
import com.boris.demo.paymentservice.repository.JpaPaymentEntity;
import com.boris.demo.paymentservice.repository.PaymentApprovalRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/** Gives up on an approval that never got a decision, and rejects its payment. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApprovalTimeoutHandler {

    private final PaymentApprovalRepository approvalRepository;
    private final JpaPaymentEntity paymentRepository;

    /** Both tables change in one transaction. Does nothing if the row changed since it was read. */
    @Transactional
    public void fail(PaymentApprovalEntity approval) {
        UUID paymentId = approval.getPayment().getId();
        Instant now = Instant.now();
        if (approvalRepository.markFailed(approval.getId(), approval.getVersion(),
                ApprovalStatusEnum.APPROVAL_FAILED, now) == 0) {
            log.info("Payment {} changed before its approval could be failed, skipping", paymentId);
            return;
        }
        paymentRepository.rejectIfPending(paymentId, PaymentStatusEnum.REJECTED, PaymentStatusEnum.PENDING,
                PaymentStatusReasonEnum.NO_DECISION_FROM_RISK_ENGINE, Date.from(now));
        log.warn("Rejected payment {}: no decision from the risk engine after {} sends",
                paymentId, approval.getRetryCount());
    }
}
