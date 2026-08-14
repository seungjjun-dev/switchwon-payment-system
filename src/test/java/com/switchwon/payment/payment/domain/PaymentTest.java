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
    @DisplayName("PROCESSING 결제는 PG 거래 식별자와 함께 COMPLETED로 전이한다")
    void complete() {
        Payment payment = paymentWith(PaymentStatus.PROCESSING);

        payment.complete("pg-20260813-0001");

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(payment.getPgTransactionId()).isEqualTo("pg-20260813-0001");
        assertThat(payment.getFailureReason()).isNull();
    }

    @Test
    @DisplayName("PENDING 결제는 바로 COMPLETED로 전이할 수 없다")
    void completeFromPending() {
        Payment payment = paymentWith(PaymentStatus.PENDING);

        assertThatThrownBy(() -> payment.complete("pg-20260813-0001"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_PAYMENT_STATUS);
    }

    @Test
    @DisplayName("PROCESSING 결제는 실패 사유와 함께 FAILED로 전이한다")
    void fail() {
        Payment payment = paymentWith(PaymentStatus.PROCESSING);

        payment.fail(FailureReason.INSUFFICIENT_BALANCE, "pg-20260813-0001");

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.getFailureReason()).isEqualTo(FailureReason.INSUFFICIENT_BALANCE);
        assertThat(payment.getPgTransactionId()).isEqualTo("pg-20260813-0001");
    }

    @Test
    @DisplayName("이미 COMPLETED인 결제는 FAILED로 되돌릴 수 없다")
    void failFromCompleted() {
        Payment payment = paymentWith(PaymentStatus.COMPLETED);

        assertThatThrownBy(() -> payment.fail(FailureReason.INSUFFICIENT_BALANCE, null))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_PAYMENT_STATUS);
    }

    @Test
    @DisplayName("PROCESSING 결제는 SYSTEM_ERROR와 오류 정보를 함께 남기며 FAILED로 전이한다")
    void failBySystemError() {
        Payment payment = paymentWith(PaymentStatus.PROCESSING);

        payment.failBySystemError(PaymentErrorCode.PG_REQUEST_FAILED, "외부 PG 승인 요청을 처리하지 못했습니다.");

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.getFailureReason()).isEqualTo(FailureReason.SYSTEM_ERROR);
        assertThat(payment.getErrorCode()).isEqualTo(PaymentErrorCode.PG_REQUEST_FAILED);
        assertThat(payment.getErrorMessage()).isEqualTo("외부 PG 승인 요청을 처리하지 못했습니다.");
    }

    @Test
    @DisplayName("승인 결과를 받지 못한 실패이므로 PG 거래 식별자는 남기지 않는다")
    void failBySystemErrorKeepsPgTransactionIdEmpty() {
        Payment payment = paymentWith(PaymentStatus.PROCESSING);

        payment.failBySystemError(PaymentErrorCode.PG_REQUEST_FAILED, "외부 PG 승인 요청을 처리하지 못했습니다.");

        assertThat(payment.getPgTransactionId()).isNull();
    }

    @Test
    @DisplayName("이미 COMPLETED인 결제는 SYSTEM_ERROR로 덮어쓸 수 없다")
    void failBySystemErrorFromCompleted() {
        Payment payment = paymentWith(PaymentStatus.COMPLETED);

        assertThatThrownBy(() -> payment.failBySystemError(PaymentErrorCode.SETTLEMENT_FAILED, "실패"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_PAYMENT_STATUS);
    }

    @Test
    @DisplayName("CANCELING 결제는 CANCELED로 전이한다")
    void completeCancellation() {
        Payment payment = paymentWith(PaymentStatus.CANCELING);

        payment.completeCancellation();

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CANCELED);
        assertThat(payment.getErrorCode()).isNull();
    }

    @Test
    @DisplayName("CANCELING 결제의 취소 실패를 확정하면 COMPLETED로 되돌리고 취소 오류 정보를 남긴다")
    void failCancellation() {
        Payment payment = paymentWith(PaymentStatus.CANCELING);

        payment.failCancellation(PaymentErrorCode.CANCEL_REJECTED, "외부 PG가 결제 취소를 거절했습니다.");

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(payment.getFailureReason()).isNull();
        assertThat(payment.getErrorCode()).isEqualTo(PaymentErrorCode.CANCEL_REJECTED);
        assertThat(payment.getErrorMessage()).isEqualTo("외부 PG가 결제 취소를 거절했습니다.");
    }

    @Test
    @DisplayName("취소를 시작하지 않은 결제는 CANCELED로 전이할 수 없다")
    void completeCancellationFromCompleted() {
        Payment payment = paymentWith(PaymentStatus.COMPLETED);

        assertThatThrownBy(payment::completeCancellation)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_PAYMENT_STATUS);
    }

    @Test
    @DisplayName("확정하면 변경 시각을 갱신한다")
    void settleUpdatesTime() {
        Payment payment = paymentWith(PaymentStatus.PROCESSING);
        OffsetDateTime before = payment.getUpdatedAt();

        payment.complete("pg-20260813-0001");

        assertThat(payment.getUpdatedAt()).isAfter(before);
    }

    private Payment paymentWith(PaymentStatus status) {
        Payment payment = Payment.pending(1L, Money.of(10000), "payment-request-001");
        ReflectionTestUtils.setField(payment, "status", status);
        ReflectionTestUtils.setField(payment, "updatedAt", OffsetDateTime.parse("2026-08-13T10:00:00+09:00"));
        return payment;
    }
}
