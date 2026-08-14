package com.switchwon.payment.wallet.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface WalletTransactionRepository extends JpaRepository<WalletTransaction, Long> {

    List<WalletTransaction> findByWalletId(Long walletId);

    List<WalletTransaction> findByPaymentIdOrderByIdAsc(UUID paymentId);
}
