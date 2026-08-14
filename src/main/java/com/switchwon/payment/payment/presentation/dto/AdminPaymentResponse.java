package com.switchwon.payment.payment.presentation.dto;

import com.switchwon.payment.payment.domain.FailureReason;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentErrorCode;
import com.switchwon.payment.payment.domain.PaymentStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

public record AdminPaymentResponse(
        UUID paymentId,
        Long customerId,
        long amount,
        PaymentStatus status,
        FailureReason failureReason,
        String pgTransactionId,
        PaymentErrorCode errorCode,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public static AdminPaymentResponse from(Payment payment) {
        return new AdminPaymentResponse(
                payment.getId(),
                payment.getCustomerId(),
                payment.getAmount().getAmount(),
                payment.getStatus(),
                payment.getFailureReason(),
                payment.getPgTransactionId(),
                payment.getErrorCode(),
                payment.getCreatedAt(),
                payment.getUpdatedAt()
        );
    }
}
