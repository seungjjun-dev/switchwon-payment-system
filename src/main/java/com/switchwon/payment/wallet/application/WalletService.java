package com.switchwon.payment.wallet.application;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import com.switchwon.payment.wallet.domain.Wallet;
import com.switchwon.payment.wallet.domain.WalletRepository;
import com.switchwon.payment.wallet.domain.WalletTransaction;
import com.switchwon.payment.wallet.domain.WalletTransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WalletService {

    private final WalletRepository walletRepository;
    private final WalletTransactionRepository walletTransactionRepository;

    public WalletService(WalletRepository walletRepository, WalletTransactionRepository walletTransactionRepository) {
        this.walletRepository = walletRepository;
        this.walletTransactionRepository = walletTransactionRepository;
    }

    @Transactional(readOnly = true)
    public Wallet getByCustomerId(Long customerId) {
        return walletRepository.findByCustomerId(customerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CUSTOMER_NOT_FOUND));
    }

    @Transactional
    public WalletTransaction topUp(Long customerId, long amount) {
        Money topUpAmount = Money.of(amount);
        Wallet wallet = walletRepository.findWithLockByCustomerId(customerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CUSTOMER_NOT_FOUND));

        Money balanceBefore = wallet.getBalance();
        wallet.increaseBalance(topUpAmount);

        WalletTransaction transaction =
                WalletTransaction.topUp(wallet.getId(), topUpAmount, balanceBefore, wallet.getBalance());
        return walletTransactionRepository.save(transaction);
    }
}
