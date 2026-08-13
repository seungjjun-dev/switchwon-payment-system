package com.switchwon.payment.wallet.domain;

import com.switchwon.payment.common.domain.Money;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class WalletTest {

    @Test
    @DisplayName("충전하면 잔액이 그만큼 늘어난다")
    void increaseBalance() {
        Wallet wallet = wallet(50000);

        wallet.increaseBalance(Money.of(30000));

        assertThat(wallet.getBalance()).isEqualTo(Money.of(80000));
    }

    @Test
    @DisplayName("잔액이 0원인 지갑도 충전할 수 있다")
    void increaseBalanceFromZero() {
        Wallet wallet = wallet(0);

        wallet.increaseBalance(Money.of(10000));

        assertThat(wallet.getBalance()).isEqualTo(Money.of(10000));
    }

    @Test
    @DisplayName("충전 전 잔액은 충전 후에도 그대로 남아 변경 전후를 비교할 수 있다")
    void balanceBeforeIsNotAffected() {
        Wallet wallet = wallet(50000);
        Money balanceBefore = wallet.getBalance();

        wallet.increaseBalance(Money.of(30000));

        assertThat(balanceBefore).isEqualTo(Money.of(50000));
        assertThat(wallet.getBalance()).isEqualTo(balanceBefore.plus(Money.of(30000)));
    }

    @Test
    @DisplayName("충전하면 변경 시각을 갱신한다")
    void updatedAt() {
        Wallet wallet = wallet(50000);
        OffsetDateTime before = wallet.getUpdatedAt();

        wallet.increaseBalance(Money.of(30000));

        assertThat(wallet.getUpdatedAt()).isAfter(before);
    }

    @Test
    @DisplayName("여러 번 충전하면 잔액이 누적된다")
    void increaseBalanceTwice() {
        Wallet wallet = wallet(50000);

        wallet.increaseBalance(Money.of(30000));
        wallet.increaseBalance(Money.of(20000));

        assertThat(wallet.getBalance()).isEqualTo(Money.of(100000));
    }

    private Wallet wallet(long balance) {
        Wallet wallet = new Wallet();
        ReflectionTestUtils.setField(wallet, "id", 1L);
        ReflectionTestUtils.setField(wallet, "customerId", 1L);
        ReflectionTestUtils.setField(wallet, "balance", balance == 0 ? Money.zero() : Money.of(balance));
        ReflectionTestUtils.setField(wallet, "updatedAt", OffsetDateTime.parse("2026-08-13T10:00:00+09:00"));
        return wallet;
    }
}
