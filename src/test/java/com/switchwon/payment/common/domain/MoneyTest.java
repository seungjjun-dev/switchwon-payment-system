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
    @DisplayName("금액이 같으면 같은 값으로 취급한다")
    void equality() {
        assertThat(Money.of(10000)).isEqualTo(Money.of(10000));
        assertThat(Money.of(10000)).isNotEqualTo(Money.of(20000));
    }
}
