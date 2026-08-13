package com.switchwon.payment.mockpg.dto;

import com.switchwon.payment.mockpg.MockPgStatus;
import com.switchwon.payment.mockpg.MockPgTransaction;

public record TransactionResponse(
        String merchantPaymentId,
        String pgTransactionId,
        MockPgStatus status,
        long amount
) {

    public static TransactionResponse from(MockPgTransaction transaction) {
        return new TransactionResponse(
                transaction.merchantPaymentId(),
                transaction.pgTransactionId(),
                transaction.status(),
                transaction.amount()
        );
    }
}
