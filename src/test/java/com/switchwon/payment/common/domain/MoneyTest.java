package com.switchwon.payment.common.domain;

import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

    @Test
    @DisplayName("양수 금액으로 생성한다")
    void of() {
        Money money = Money.of(10000);

        assertThat(money.getAmount()).isEqualTo(10000);
    }

    @Test
    @DisplayName("0원은 금액이 될 수 없다")
    void zeroAmount() {
        assertThatThrownBy(() -> Money.of(0))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_REQUEST);
    }

    @Test
    @DisplayName("음수 금액은 금액이 될 수 없다")
    void negativeAmount() {
        assertThatThrownBy(() -> Money.of(-1))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_REQUEST);
    }

    @Test
    @DisplayName("잔액이 없는 상태는 0원으로 표현한다")
    void zero() {
        assertThat(Money.zero().getAmount()).isZero();
    }

    @Test
    @DisplayName("두 금액을 더한다")
    void plus() {
        assertThat(Money.of(50000).plus(Money.of(30000))).isEqualTo(Money.of(80000));
    }

    @Test
    @DisplayName("0원에 더하면 더한 금액이 된다")
    void plusToZero() {
        assertThat(Money.zero().plus(Money.of(10000))).isEqualTo(Money.of(10000));
    }

    @Test
    @DisplayName("덧셈은 기존 금액을 바꾸지 않는다")
    void plusKeepsOriginal() {
        Money money = Money.of(50000);

        money.plus(Money.of(30000));

        assertThat(money).isEqualTo(Money.of(50000));
    }

    @Test
    @DisplayName("두 금액을 뺀다")
    void minus() {
        assertThat(Money.of(50000).minus(Money.of(30000))).isEqualTo(Money.of(20000));
    }

    @Test
    @DisplayName("같은 금액을 빼면 0원이 된다")
    void minusToZero() {
        assertThat(Money.of(50000).minus(Money.of(50000))).isEqualTo(Money.zero());
    }

    @Test
    @DisplayName("뺄셈은 기존 금액을 바꾸지 않는다")
    void minusKeepsOriginal() {
        Money money = Money.of(50000);

        money.minus(Money.of(30000));

        assertThat(money).isEqualTo(Money.of(50000));
    }

    @Test
    @DisplayName("더 작은 금액인지 비교한다")
    void isLessThan() {
        assertThat(Money.of(50000).isLessThan(Money.of(50001))).isTrue();
        assertThat(Money.of(50000).isLessThan(Money.of(50000))).isFalse();
        assertThat(Money.of(50000).isLessThan(Money.of(49999))).isFalse();
    }

    @Test
    @DisplayName("금액이 같으면 같은 값으로 취급한다")
    void equality() {
        assertThat(Money.of(10000)).isEqualTo(Money.of(10000));
        assertThat(Money.of(10000)).isNotEqualTo(Money.of(20000));
    }
}
