package com.switchwon.payment.payment.presentation.dto;

import com.switchwon.payment.payment.application.PaymentDetail;
import com.switchwon.payment.payment.domain.FailureReason;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentErrorCode;
import com.switchwon.payment.payment.domain.PaymentStatus;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record AdminPaymentDetailResponse(
        UUID paymentId,
        Long customerId,
        long amount,
        PaymentStatus status,
        FailureReason failureReason,
        String idempotencyKey,
        String pgTransactionId,
        OffsetDateTime pgRequestedAt,
        PaymentErrorCode errorCode,
        String errorMessage,
        List<WalletTransactionResponse> walletTransactions,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public static AdminPaymentDetailResponse from(PaymentDetail detail) {
        Payment payment = detail.payment();
        return new AdminPaymentDetailResponse(
                payment.getId(),
                payment.getCustomerId(),
                payment.getAmount().getAmount(),
                payment.getStatus(),
                payment.getFailureReason(),
                payment.getIdempotencyKey(),
                payment.getPgTransactionId(),
                payment.getPgRequestedAt(),
                payment.getErrorCode(),
                payment.getErrorMessage(),
                detail.walletTransactions().stream().map(WalletTransactionResponse::from).toList(),
                payment.getCreatedAt(),
                payment.getUpdatedAt()
        );
    }
}
