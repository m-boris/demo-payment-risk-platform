package com.boris.demo.paymentservice.enums;

public enum ApprovalStatusEnum {
    /** Not sent yet, or the last send failed. */
    WAITING_FOR_SENDING,
    /** Claimed by an instance for sending, then waiting for the risk engine's decision. */
    SENT_FOR_APPROVAL,
    /** Final: the risk engine approved the payment. */
    APPROVED,
    /** Final: the risk engine denied the payment. */
    DENIED,
    /** Final: no decision after the maximum number of sends. */
    APPROVAL_FAILED
}
