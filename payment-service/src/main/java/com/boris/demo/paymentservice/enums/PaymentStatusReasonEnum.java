package com.boris.demo.paymentservice.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** Why a payment was accepted or rejected. The risk service writes the first two by name. */
@Getter
@RequiredArgsConstructor
public enum PaymentStatusReasonEnum {
    APPROVED_BY_RISK_ENGINE("Approved by risk engine"),
    DENIED_BY_RISK_ENGINE("Denied by risk engine"),
    NO_DECISION_FROM_RISK_ENGINE("No decision from risk engine");

    /** The text shown to API clients. */
    private final String text;
}
