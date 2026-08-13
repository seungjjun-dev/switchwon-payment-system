package com.switchwon.payment.payment.presentation.dto;

import com.switchwon.payment.payment.domain.FailureReason;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

public record PaymentResponse(
        UUID paymentId,
        Long customerId,
        long amount,
        PaymentStatus status,
        FailureReason failureReason,
        String pgTransactionId,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public static PaymentResponse from(Payment payment) {
        return new PaymentResponse(
                payment.getId(),
                payment.getCustomerId(),
                payment.getAmount().getAmount(),
                payment.getStatus(),
                payment.getFailureReason(),
                payment.getPgTransactionId(),
                payment.getCreatedAt(),
                payment.getUpdatedAt()
        );
    }
}
