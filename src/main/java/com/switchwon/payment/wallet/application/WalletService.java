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

import java.util.List;
import java.util.Optional;
import java.util.UUID;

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

    @Transactional(readOnly = true)
    public List<WalletTransaction> getTransactionsByPaymentId(UUID paymentId) {
        return walletTransactionRepository.findByPaymentIdOrderByIdAsc(paymentId);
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

    /**
     * 잔액이 부족하면 예외 대신 빈 값을 돌려준다. 부르는 쪽은 이 트랜잭션 안에서 결제를 실패로 확정하고 커밋해야 하는데,
     * 참여 트랜잭션에서 던진 예외는 잡아도 rollback-only로 표시되어 그 확정까지 함께 사라진다.
     */
    @Transactional
    public Optional<WalletTransaction> payIfSufficient(Long customerId, UUID paymentId, Money amount) {
        Wallet wallet = walletRepository.findWithLockByCustomerId(customerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CUSTOMER_NOT_FOUND));

        if (!wallet.hasEnough(amount)) {
            return Optional.empty();
        }

        Money balanceBefore = wallet.getBalance();
        wallet.decreaseBalance(amount);

        WalletTransaction transaction =
                WalletTransaction.payment(wallet.getId(), paymentId, amount, balanceBefore, wallet.getBalance());
        return Optional.of(walletTransactionRepository.save(transaction));
    }

    @Transactional
    public WalletTransaction refund(Long customerId, UUID paymentId, Money amount) {
        Wallet wallet = walletRepository.findWithLockByCustomerId(customerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.CUSTOMER_NOT_FOUND));

        Money balanceBefore = wallet.getBalance();
        wallet.increaseBalance(amount);

        WalletTransaction transaction =
                WalletTransaction.refund(wallet.getId(), paymentId, amount, balanceBefore, wallet.getBalance());
        return walletTransactionRepository.saveAndFlush(transaction);
    }
}
