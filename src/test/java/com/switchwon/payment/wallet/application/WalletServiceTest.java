package com.switchwon.payment.wallet.application;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.wallet.domain.TransactionType;
import com.switchwon.payment.wallet.domain.Wallet;
import com.switchwon.payment.wallet.domain.WalletRepository;
import com.switchwon.payment.wallet.domain.WalletTransaction;
import com.switchwon.payment.wallet.domain.WalletTransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static com.switchwon.payment.wallet.domain.WalletFixture.CUSTOMER_ID;
import static com.switchwon.payment.wallet.domain.WalletFixture.WALLET_ID;
import static com.switchwon.payment.wallet.domain.WalletFixture.wallet;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class WalletServiceTest {

    @Mock
    private WalletRepository walletRepository;

    @Mock
    private WalletTransactionRepository walletTransactionRepository;

    private WalletService walletService;

    @BeforeEach
    void setUp() {
        walletService = new WalletService(walletRepository, walletTransactionRepository);
        lenient().when(walletTransactionRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    @DisplayName("잔액이 충분하면 결제 금액만큼 차감한다")
    void payIfSufficient() {
        Wallet wallet = wallet(50000);
        given(walletRepository.findWithLockByCustomerId(CUSTOMER_ID)).willReturn(Optional.of(wallet));

        walletService.payIfSufficient(CUSTOMER_ID, UUID.randomUUID(), Money.of(10000));

        assertThat(wallet.getBalance()).isEqualTo(Money.of(40000));
    }

    @Test
    @DisplayName("차감하면 어느 결제로 발생했는지 담은 PAYMENT 내역을 저장한다")
    void payIfSufficientRecordsTransaction() {
        Wallet wallet = wallet(50000);
        UUID paymentId = UUID.randomUUID();
        given(walletRepository.findWithLockByCustomerId(CUSTOMER_ID)).willReturn(Optional.of(wallet));

        walletService.payIfSufficient(CUSTOMER_ID, paymentId, Money.of(10000));

        ArgumentCaptor<WalletTransaction> captor = ArgumentCaptor.forClass(WalletTransaction.class);
        verify(walletTransactionRepository).save(captor.capture());

        WalletTransaction transaction = captor.getValue();
        assertThat(transaction.getWalletId()).isEqualTo(WALLET_ID);
        assertThat(transaction.getPaymentId()).isEqualTo(paymentId);
        assertThat(transaction.getType()).isEqualTo(TransactionType.PAYMENT);
        assertThat(transaction.getAmount()).isEqualTo(Money.of(10000));
        assertThat(transaction.getBalanceBefore()).isEqualTo(Money.of(50000));
        assertThat(transaction.getBalanceAfter()).isEqualTo(Money.of(40000));
    }

    @Test
    @DisplayName("잔액과 결제 금액이 같으면 잔액이 0원이 되면서 차감에 성공한다")
    void payIfSufficientWithExactBalance() {
        Wallet wallet = wallet(50000);
        given(walletRepository.findWithLockByCustomerId(CUSTOMER_ID)).willReturn(Optional.of(wallet));

        Optional<WalletTransaction> transaction =
                walletService.payIfSufficient(CUSTOMER_ID, UUID.randomUUID(), Money.of(50000));

        assertThat(transaction).isPresent();
        assertThat(wallet.getBalance()).isEqualTo(Money.zero());
    }

    @Test
    @DisplayName("잔액이 부족하면 빈 값을 돌려주고 잔액도 내역도 남기지 않는다")
    void payIfInsufficient() {
        Wallet wallet = wallet(50000);
        given(walletRepository.findWithLockByCustomerId(CUSTOMER_ID)).willReturn(Optional.of(wallet));

        Optional<WalletTransaction> transaction =
                walletService.payIfSufficient(CUSTOMER_ID, UUID.randomUUID(), Money.of(50001));

        assertThat(transaction).isEmpty();
        assertThat(wallet.getBalance()).isEqualTo(Money.of(50000));
        verify(walletTransactionRepository, never()).save(any());
    }

    @Test
    @DisplayName("차감할 때도 충전과 같은 쓰기 락으로 지갑을 조회한다")
    void payLocksWallet() {
        Wallet wallet = wallet(50000);
        given(walletRepository.findWithLockByCustomerId(CUSTOMER_ID)).willReturn(Optional.of(wallet));

        walletService.payIfSufficient(CUSTOMER_ID, UUID.randomUUID(), Money.of(10000));

        verify(walletRepository).findWithLockByCustomerId(CUSTOMER_ID);
    }
}
