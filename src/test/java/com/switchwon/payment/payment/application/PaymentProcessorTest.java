package com.switchwon.payment.payment.application;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import com.switchwon.payment.payment.domain.AuthorizationStatus;
import com.switchwon.payment.payment.domain.FailureReason;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentAuthorization;
import com.switchwon.payment.payment.domain.PaymentErrorCode;
import com.switchwon.payment.payment.domain.PaymentRepository;
import com.switchwon.payment.payment.domain.PaymentStatus;
import com.switchwon.payment.wallet.application.WalletService;
import com.switchwon.payment.wallet.domain.CustomerRepository;
import com.switchwon.payment.wallet.domain.WalletTransaction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.SocketTimeoutException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class PaymentProcessorTest {

    private static final long CUSTOMER_ID = 1;
    private static final String PG_TRANSACTION_ID = "pg-20260813-0001";
    private static final String IDEMPOTENCY_KEY = "payment-request-001";

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private CustomerRepository customerRepository;

    @Mock
    private WalletService walletService;

    private PaymentProcessor paymentProcessor;

    @BeforeEach
    void setUp() {
        paymentProcessor = new PaymentProcessor(paymentRepository, customerRepository, walletService);
    }

    @Test
    @DisplayName("결제를 접수하면 PENDING 원장을 저장한다")
    void accept() {
        given(customerRepository.existsById(CUSTOMER_ID)).willReturn(true);
        given(paymentRepository.saveAndFlush(any(Payment.class))).willAnswer(invocation -> invocation.getArgument(0));

        Payment payment = paymentProcessor.accept(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payment.getAmount()).isEqualTo(Money.of(10000));
        assertThat(payment.getIdempotencyKey()).isEqualTo(IDEMPOTENCY_KEY);
    }

    @Test
    @DisplayName("존재하지 않는 고객의 결제는 접수하지 않는다")
    void acceptUnknownCustomer() {
        given(customerRepository.existsById(CUSTOMER_ID)).willReturn(false);

        assertThatThrownBy(() -> paymentProcessor.accept(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CUSTOMER_NOT_FOUND);

        verify(paymentRepository, never()).saveAndFlush(any());
    }

    @Test
    @DisplayName("조건부 변경에 성공하면 변경된 결제를 돌려준다")
    void startProcessing() {
        Payment payment = payment(PaymentStatus.PROCESSING);
        given(paymentRepository.startProcessing(eq(payment.getId()), any())).willReturn(1);
        given(paymentRepository.findById(payment.getId())).willReturn(Optional.of(payment));

        Optional<Payment> processing = paymentProcessor.startProcessing(payment.getId());

        assertThat(processing).contains(payment);
    }

    @Test
    @DisplayName("이미 다른 요청이 PG 호출을 시작했으면 빈 값을 돌려준다")
    void startProcessingLosesRace() {
        Payment payment = payment(PaymentStatus.PROCESSING);
        given(paymentRepository.startProcessing(eq(payment.getId()), any())).willReturn(0);

        Optional<Payment> processing = paymentProcessor.startProcessing(payment.getId());

        assertThat(processing).isEmpty();
    }

    @Test
    @DisplayName("승인받고 잔액이 충분하면 COMPLETED로 확정하고 PG 거래 식별자를 남긴다")
    void settleCompleted() {
        Payment payment = payment(PaymentStatus.PROCESSING);
        given(paymentRepository.findById(payment.getId())).willReturn(Optional.of(payment));
        given(walletService.payIfSufficient(eq(CUSTOMER_ID), eq(payment.getId()), eq(Money.of(10000))))
                .willReturn(Optional.of(withdrawal(payment.getId())));

        Payment settled = paymentProcessor.settle(payment.getId(), approved());

        assertThat(settled.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(settled.getPgTransactionId()).isEqualTo(PG_TRANSACTION_ID);
        assertThat(settled.getFailureReason()).isNull();
    }

    @Test
    @DisplayName("승인받았지만 잔액이 부족하면 INSUFFICIENT_BALANCE로 확정한다")
    void settleInsufficientBalance() {
        Payment payment = payment(PaymentStatus.PROCESSING);
        given(paymentRepository.findById(payment.getId())).willReturn(Optional.of(payment));
        given(walletService.payIfSufficient(eq(CUSTOMER_ID), eq(payment.getId()), eq(Money.of(10000))))
                .willReturn(Optional.empty());

        Payment settled = paymentProcessor.settle(payment.getId(), approved());

        assertThat(settled.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(settled.getFailureReason()).isEqualTo(FailureReason.INSUFFICIENT_BALANCE);
    }

    @Test
    @DisplayName("PG가 거절하면 EXTERNAL_REJECTED로 확정한다")
    void settleRejected() {
        Payment payment = payment(PaymentStatus.PROCESSING);
        given(paymentRepository.findById(payment.getId())).willReturn(Optional.of(payment));

        Payment settled = paymentProcessor.settle(payment.getId(), rejected());

        assertThat(settled.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(settled.getFailureReason()).isEqualTo(FailureReason.EXTERNAL_REJECTED);
    }

    @Test
    @DisplayName("PG가 거절하면 지갑을 조회하지도 않는다")
    void settleRejectedDoesNotTouchWallet() {
        Payment payment = payment(PaymentStatus.PROCESSING);
        given(paymentRepository.findById(payment.getId())).willReturn(Optional.of(payment));

        paymentProcessor.settle(payment.getId(), rejected());

        verify(walletService, never()).payIfSufficient(any(), any(), any());
    }

    @Test
    @DisplayName("실패를 기록하면 SYSTEM_ERROR와 함께 오류 코드와 원인을 남긴다")
    void failWithError() {
        Payment payment = payment(PaymentStatus.PROCESSING);
        given(paymentRepository.findById(payment.getId())).willReturn(Optional.of(payment));

        paymentProcessor.failWithError(
                payment.getId(), PaymentErrorCode.PG_REQUEST_FAILED, new SocketTimeoutException("Read timed out"));

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.getFailureReason()).isEqualTo(FailureReason.SYSTEM_ERROR);
        assertThat(payment.getErrorCode()).isEqualTo(PaymentErrorCode.PG_REQUEST_FAILED);
        assertThat(payment.getErrorMessage())
                .isEqualTo("외부 PG 승인 요청을 처리하지 못했습니다. SocketTimeoutException: Read timed out");
    }

    @Test
    @DisplayName("오류 원인은 감싼 예외가 아니라 근본 원인으로 남긴다")
    void failWithErrorUsesRootCause() {
        Payment payment = payment(PaymentStatus.PROCESSING);
        given(paymentRepository.findById(payment.getId())).willReturn(Optional.of(payment));

        Throwable cause = new IllegalStateException("wrapper", new SocketTimeoutException("Read timed out"));
        paymentProcessor.failWithError(payment.getId(), PaymentErrorCode.PG_REQUEST_FAILED, cause);

        assertThat(payment.getErrorMessage()).endsWith("SocketTimeoutException: Read timed out");
    }

    @Test
    @DisplayName("오류 원인이 길면 컬럼 길이에 맞게 잘라서 남긴다")
    void failWithErrorTruncatesLongCause() {
        Payment payment = payment(PaymentStatus.PROCESSING);
        given(paymentRepository.findById(payment.getId())).willReturn(Optional.of(payment));

        Throwable cause = new IllegalStateException("실".repeat(600));
        paymentProcessor.failWithError(payment.getId(), PaymentErrorCode.SETTLEMENT_FAILED, cause);

        assertThat(payment.getErrorMessage()).hasSize(500);
        assertThat(payment.getErrorMessage()).endsWith("...");
    }

    @Test
    @DisplayName("오류 원인이 정확히 컬럼 길이만큼이면 자르지 않는다")
    void failWithErrorKeepsCauseOfExactLength() {
        Payment payment = payment(PaymentStatus.PROCESSING);
        given(paymentRepository.findById(payment.getId())).willReturn(Optional.of(payment));

        String prefix = PaymentErrorCode.SETTLEMENT_FAILED.getDescription() + " IllegalStateException: ";
        Throwable cause = new IllegalStateException("실".repeat(500 - prefix.length()));
        paymentProcessor.failWithError(payment.getId(), PaymentErrorCode.SETTLEMENT_FAILED, cause);

        assertThat(payment.getErrorMessage()).hasSize(500);
        assertThat(payment.getErrorMessage()).doesNotEndWith("...");
    }

    @Test
    @DisplayName("이미 확정된 결제에는 실패를 기록하지 않는다")
    void failWithErrorKeepsSettledPayment() {
        Payment payment = payment(PaymentStatus.COMPLETED);
        given(paymentRepository.findById(payment.getId())).willReturn(Optional.of(payment));

        paymentProcessor.failWithError(
                payment.getId(), PaymentErrorCode.SETTLEMENT_FAILED, new IllegalStateException("확정 실패"));

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(payment.getErrorCode()).isNull();
    }

    private static WalletTransaction withdrawal(UUID paymentId) {
        return WalletTransaction.payment(1L, paymentId, Money.of(10000), Money.of(50000), Money.of(40000));
    }

    private static PaymentAuthorization approved() {
        return new PaymentAuthorization(AuthorizationStatus.APPROVED, PG_TRANSACTION_ID);
    }

    private static PaymentAuthorization rejected() {
        return new PaymentAuthorization(AuthorizationStatus.REJECTED, PG_TRANSACTION_ID);
    }

    private static Payment payment(PaymentStatus status) {
        Payment payment = Payment.pending(CUSTOMER_ID, Money.of(10000), IDEMPOTENCY_KEY);
        ReflectionTestUtils.setField(payment, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(payment, "status", status);
        ReflectionTestUtils.setField(payment, "updatedAt", OffsetDateTime.parse("2026-08-13T10:00:00+09:00"));
        return payment;
    }
}
