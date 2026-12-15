package com.boris.demo.riskengine.repository;

import java.util.UUID;

public interface PaymentRepository {

    /**
     * Records the decision on the approval and the payment, in one transaction.
     *
     * @return false if the approval already has a final status, in which case nothing changes
     */
    boolean applyDecision(UUID paymentId, boolean approved);
}
