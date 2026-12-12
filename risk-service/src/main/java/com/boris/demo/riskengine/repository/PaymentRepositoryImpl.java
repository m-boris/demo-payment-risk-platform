package com.boris.demo.riskengine.repository;

import com.boris.demo.riskengine.enums.ApprovalStatusEnum;
import com.boris.demo.riskengine.enums.PaymentStatusEnum;
import com.boris.demo.riskengine.enums.PaymentStatusReasonEnum;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Repository
public class PaymentRepositoryImpl implements PaymentRepository{

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Override
    @Transactional
    public boolean applyDecision(UUID paymentId, boolean approved) {
        // WAITING_FOR_SENDING is open too: a send that timed out in payment-service may still have arrived.
        int decided = jdbcTemplate.update("""
                        UPDATE payment_approval
                        SET status = ?, version = version + 1, updated_at = now()
                        WHERE payment_id = ? AND status IN (?, ?)""",
                (approved ? ApprovalStatusEnum.APPROVED : ApprovalStatusEnum.DENIED).name(),
                paymentId,
                ApprovalStatusEnum.WAITING_FOR_SENDING.name(),
                ApprovalStatusEnum.SENT_FOR_APPROVAL.name());
        if (decided == 0) {
            return false;
        }
        jdbcTemplate.update("""
                        UPDATE payment
                        SET payment_status = ?, status_reason = ?, last_modified_date = now()
                        WHERE id = ? AND payment_status = ?""",
                (approved ? PaymentStatusEnum.ACCEPTED : PaymentStatusEnum.REJECTED).name(),
                (approved ? PaymentStatusReasonEnum.APPROVED_BY_RISK_ENGINE
                        : PaymentStatusReasonEnum.DENIED_BY_RISK_ENGINE).name(),
                paymentId,
                PaymentStatusEnum.PENDING.name());
        return true;
    }

}
