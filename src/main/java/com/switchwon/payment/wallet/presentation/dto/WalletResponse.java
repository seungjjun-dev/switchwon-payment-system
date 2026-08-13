package com.switchwon.payment.wallet.presentation.dto;

import com.switchwon.payment.wallet.domain.Wallet;

import java.time.OffsetDateTime;

public record WalletResponse(Long customerId, long balance, OffsetDateTime updatedAt) {

    public static WalletResponse from(Wallet wallet) {
        return new WalletResponse(
                wallet.getCustomerId(),
                wallet.getBalance().getAmount(),
                wallet.getUpdatedAt()
        );
    }
}
