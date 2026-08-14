package com.switchwon.payment.payment.presentation.dto;

import com.switchwon.payment.wallet.domain.TransactionType;
import com.switchwon.payment.wallet.domain.WalletTransaction;

import java.time.OffsetDateTime;

public record WalletTransactionResponse(
        Long transactionId,
        TransactionType type,
        long amount,
        long balanceBefore,
        long balanceAfter,
        OffsetDateTime createdAt
) {

    public static WalletTransactionResponse from(WalletTransaction transaction) {
        return new WalletTransactionResponse(
                transaction.getId(),
                transaction.getType(),
                transaction.getAmount().getAmount(),
                transaction.getBalanceBefore().getAmount(),
                transaction.getBalanceAfter().getAmount(),
                transaction.getCreatedAt()
        );
    }
}
