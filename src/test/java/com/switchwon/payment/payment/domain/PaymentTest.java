package com.switchwon.payment.payment.domain;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentTest {

    @Test
    @DisplayName("결제를 접수하면 PENDING 상태로 만들어진다")
    void pending() {
        Payment payment = Payment.pending(1L, Money.of(10000), "payment-request-001");

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payment.getCustomerId()).isEqualTo(1L);
        assertThat(payment.getAmount()).isEqualTo(Money.of(10000));
        assertThat(payment.getIdempotencyKey()).isEqualTo("payment-request-001");
    }

    @Test
    @DisplayName("접수 직후에는 실패 사유와 PG 거래 정보가 비어 있다")
    void pendingHasNoResultYet() {
        Payment payment = Payment.pending(1L, Money.of(10000), "payment-request-001");

        assertThat(payment.getFailureReason()).isNull();
        assertThat(payment.getPgTransactionId()).isNull();
    }

    @Test
    @DisplayName("접수 시각과 변경 시각을 함께 기록한다")
    void pendingRecordsTimes() {
        Payment payment = Payment.pending(1L, Money.of(10000), "payment-request-001");

        assertThat(payment.getCreatedAt()).isNotNull();
        assertThat(payment.getUpdatedAt()).isEqualTo(payment.getCreatedAt());
    }

    @Test
    @DisplayName("PENDING 결제는 PROCESSING으로 전이할 수 있다")
    void startProcessing() {
        Payment payment = Payment.pending(1L, Money.of(10000), "payment-request-001");

        payment.startProcessing();

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PROCESSING);
    }

    @Test
    @DisplayName("PROCESSING으로 전이하면 변경 시각을 갱신한다")
    void startProcessingUpdatesTime() {
        Payment payment = paymentWith(PaymentStatus.PENDING);
        OffsetDateTime before = payment.getUpdatedAt();

        payment.startProcessing();

        assertThat(payment.getUpdatedAt()).isAfter(before);
    }

    @Test
    @DisplayName("이미 PROCESSING인 결제를 다시 PROCESSING으로 전이하면 INVALID_PAYMENT_STATUS로 거부한다")
    void startProcessingTwice() {
        Payment payment = paymentWith(PaymentStatus.PROCESSING);

        assertThatThrownBy(payment::startProcessing)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_PAYMENT_STATUS);
    }

    @Test
    @DisplayName("COMPLETED 결제는 PROCESSING으로 되돌릴 수 없다")
    void startProcessingFromCompleted() {
        Payment payment = paymentWith(PaymentStatus.COMPLETED);

        assertThatThrownBy(payment::startProcessing)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_PAYMENT_STATUS);
    }

    @Test
    @DisplayName("FAILED 결제는 PROCESSING으로 전이할 수 없다")
    void startProcessingFromFailed() {
        Payment payment = paymentWith(PaymentStatus.FAILED);

        assertThatThrownBy(payment::startProcessing)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_PAYMENT_STATUS);
    }

    @Test
    @DisplayName("전이에 실패해도 결제 상태는 그대로 남는다")
    void rejectedTransitionKeepsStatus() {
        Payment payment = paymentWith(PaymentStatus.COMPLETED);

        assertThatThrownBy(payment::startProcessing).isInstanceOf(BusinessException.class);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
    }

    private Payment paymentWith(PaymentStatus status) {
        Payment payment = Payment.pending(1L, Money.of(10000), "payment-request-001");
        ReflectionTestUtils.setField(payment, "status", status);
        ReflectionTestUtils.setField(payment, "updatedAt", OffsetDateTime.parse("2026-08-13T10:00:00+09:00"));
        return payment;
    }
}
