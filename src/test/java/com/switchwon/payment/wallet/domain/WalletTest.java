package com.switchwon.payment.wallet.domain;

import com.switchwon.payment.common.domain.Money;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static com.switchwon.payment.wallet.domain.WalletFixture.wallet;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

    @Test
    @DisplayName("결제하면 잔액이 그만큼 줄어든다")
    void decreaseBalance() {
        Wallet wallet = wallet(50000);

        wallet.decreaseBalance(Money.of(30000));

        assertThat(wallet.getBalance()).isEqualTo(Money.of(20000));
    }

    @Test
    @DisplayName("잔액과 같은 금액을 결제하면 잔액이 0원이 된다")
    void decreaseBalanceToZero() {
        Wallet wallet = wallet(50000);

        wallet.decreaseBalance(Money.of(50000));

        assertThat(wallet.getBalance()).isEqualTo(Money.zero());
    }

    @Test
    @DisplayName("차감하면 변경 시각을 갱신한다")
    void decreaseBalanceUpdatesTime() {
        Wallet wallet = wallet(50000);
        OffsetDateTime before = wallet.getUpdatedAt();

        wallet.decreaseBalance(Money.of(30000));

        assertThat(wallet.getUpdatedAt()).isAfter(before);
    }

    @Test
    @DisplayName("잔액보다 큰 금액은 차감할 수 없다")
    void decreaseBalanceOverBalance() {
        Wallet wallet = wallet(50000);

        assertThatThrownBy(() -> wallet.decreaseBalance(Money.of(60000)))
                .isInstanceOf(IllegalStateException.class);

        assertThat(wallet.getBalance()).isEqualTo(Money.of(50000));
    }

    @Test
    @DisplayName("잔액이 결제 금액 이상이면 결제할 수 있다")
    void hasEnough() {
        Wallet wallet = wallet(50000);

        assertThat(wallet.hasEnough(Money.of(49999))).isTrue();
        assertThat(wallet.hasEnough(Money.of(50000))).isTrue();
        assertThat(wallet.hasEnough(Money.of(50001))).isFalse();
    }

    @Test
    @DisplayName("잔액이 0원이면 어떤 금액도 결제할 수 없다")
    void hasEnoughWithEmptyWallet() {
        Wallet wallet = wallet(0);

        assertThat(wallet.hasEnough(Money.of(1))).isFalse();
    }
}
