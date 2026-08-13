package com.switchwon.payment.wallet.presentation.dto;

import com.switchwon.payment.wallet.domain.WalletTransaction;

import java.time.OffsetDateTime;

public record TopUpResponse(Long customerId, long amount, long balance, OffsetDateTime createdAt) {

    public static TopUpResponse from(Long customerId, WalletTransaction transaction) {
        return new TopUpResponse(
                customerId,
                transaction.getAmount().getAmount(),
                transaction.getBalanceAfter().getAmount(),
                transaction.getCreatedAt()
        );
    }
}
