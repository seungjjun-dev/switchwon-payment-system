package com.switchwon.payment.payment.application;

import com.switchwon.payment.payment.domain.FailureReason;
import com.switchwon.payment.payment.domain.PaymentStatus;

import java.time.OffsetDateTime;

public record PaymentSearchCondition(
        Long customerId,
        PaymentStatus status,
        FailureReason failureReason,
        OffsetDateTime from,
        OffsetDateTime to
) {
}
