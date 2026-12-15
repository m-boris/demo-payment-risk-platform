package com.boris.demo.riskengine.enums;

/** The statuses of payment_approval that this service reads or writes. payment-service owns the table. */
public enum ApprovalStatusEnum {
    WAITING_FOR_SENDING, SENT_FOR_APPROVAL, APPROVED, DENIED
}
