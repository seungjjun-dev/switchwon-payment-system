package com.switchwon.payment.payment.presentation.dto;

import com.switchwon.payment.payment.domain.FailureReason;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentStatus;

import java.time.OffsetDateTime;
import java.util.UUID;

public record CustomerPaymentResponse(
        UUID paymentId,
        long amount,
        PaymentStatus status,
        FailureReason failureReason,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public static CustomerPaymentResponse from(Payment payment) {
        return new CustomerPaymentResponse(
                payment.getId(),
                payment.getAmount().getAmount(),
                payment.getStatus(),
                payment.getFailureReason(),
                payment.getCreatedAt(),
                payment.getUpdatedAt()
        );
    }
}
