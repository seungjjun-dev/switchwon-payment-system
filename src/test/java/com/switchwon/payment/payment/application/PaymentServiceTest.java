package com.switchwon.payment.payment.application;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import com.switchwon.payment.payment.domain.AuthorizationStatus;
import com.switchwon.payment.payment.domain.ExternalPaymentException;
import com.switchwon.payment.payment.domain.ExternalPaymentGateway;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentAuthorization;
import com.switchwon.payment.payment.domain.PaymentErrorCode;
import com.switchwon.payment.payment.domain.PaymentRepository;
import com.switchwon.payment.payment.domain.PaymentStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.SocketTimeoutException;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    private static final long CUSTOMER_ID = 1;
    private static final String PG_TRANSACTION_ID = "pg-20260813-0001";
    private static final String IDEMPOTENCY_KEY = "payment-request-001";

    @Mock
    private PaymentProcessor paymentProcessor;

    @Mock
    private ExternalPaymentGateway paymentGateway;

    @Mock
    private PaymentRepository paymentRepository;

    private PaymentService paymentService;

    @BeforeEach
    void setUp() {
        paymentService = new PaymentService(paymentProcessor, paymentGateway, paymentRepository);
    }

    @Test
    @DisplayName("PG에는 내부 결제 ID를 멱등 식별자로 넘긴다")
    void authorizeWithPaymentId() {
        Payment payment = payment(PaymentStatus.PENDING);
        given(paymentProcessor.accept(anyLong(), anyLong(), anyString())).willReturn(payment);
        given(paymentProcessor.startProcessing(payment.getId())).willReturn(Optional.of(payment));

        paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        verify(paymentGateway).authorize(payment.getId(), Money.of(10000));
    }

    @Test
    @DisplayName("PG 승인 결과를 그대로 확정 단계로 넘긴다")
    void settleWithAuthorization() {
        Payment payment = payment(PaymentStatus.PENDING);
        PaymentAuthorization authorization =
                new PaymentAuthorization(AuthorizationStatus.APPROVED, PG_TRANSACTION_ID);
        given(paymentProcessor.accept(anyLong(), anyLong(), anyString())).willReturn(payment);
        given(paymentProcessor.startProcessing(payment.getId())).willReturn(Optional.of(payment));
        given(paymentGateway.authorize(payment.getId(), Money.of(10000))).willReturn(authorization);

        paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        verify(paymentProcessor).settle(payment.getId(), authorization);
    }

    @Test
    @DisplayName("결제를 접수하지 못하면 PG에 승인을 요청하지 않는다")
    void doNotAuthorizeWhenNotAccepted() {
        given(paymentProcessor.accept(anyLong(), anyLong(), anyString()))
                .willThrow(new BusinessException(ErrorCode.CUSTOMER_NOT_FOUND));

        assertThatThrownBy(() -> paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CUSTOMER_NOT_FOUND);

        verify(paymentGateway, never()).authorize(any(), any());
    }

    @Test
    @DisplayName("같은 키로 접수한 결제가 이미 확정되었으면 접수하지 않고 그 결과를 돌려준다")
    void returnSettledPaymentForSameKey() {
        Payment completed = payment(PaymentStatus.COMPLETED);
        given(paymentRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, IDEMPOTENCY_KEY))
                .willReturn(Optional.of(completed));

        Payment result = paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        assertThat(result).isSameAs(completed);
        verify(paymentProcessor, never()).accept(anyLong(), anyLong(), anyString());
        verify(paymentGateway, never()).authorize(any(), any());
    }

    @Test
    @DisplayName("같은 키로 금액이 다른 결제를 요청하면 IDEMPOTENCY_CONFLICT로 거부한다")
    void rejectDifferentAmountForSameKey() {
        Payment accepted = payment(PaymentStatus.COMPLETED);
        given(paymentRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, IDEMPOTENCY_KEY))
                .willReturn(Optional.of(accepted));

        assertThatThrownBy(() -> paymentService.pay(CUSTOMER_ID, 20000, IDEMPOTENCY_KEY))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT);

        verify(paymentProcessor, never()).accept(anyLong(), anyLong(), anyString());
    }

    @Test
    @DisplayName("접수가 멱등키 제약에 걸리면 먼저 접수된 결제를 다시 조회해 이어간다")
    void resumePaymentAcceptedByAnotherRequest() {
        Payment stored = payment(PaymentStatus.PENDING);
        given(paymentRepository.findByCustomerIdAndIdempotencyKey(CUSTOMER_ID, IDEMPOTENCY_KEY))
                .willReturn(Optional.empty())
                .willReturn(Optional.of(stored));
        given(paymentProcessor.accept(anyLong(), anyLong(), anyString()))
                .willThrow(new DataIntegrityViolationException("unique constraint"));
        given(paymentProcessor.startProcessing(stored.getId())).willReturn(Optional.of(stored));

        paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        verify(paymentGateway).authorize(stored.getId(), Money.of(10000));
    }

    @Test
    @DisplayName("조건부 변경에 실패하면 PG를 호출하지 않고 현재 결제를 돌려준다")
    void doNotAuthorizeWhenAlreadyProcessing() {
        Payment processing = payment(PaymentStatus.PROCESSING);
        given(paymentProcessor.accept(anyLong(), anyLong(), anyString())).willReturn(processing);
        given(paymentProcessor.startProcessing(processing.getId())).willReturn(Optional.empty());
        given(paymentRepository.findById(processing.getId())).willReturn(Optional.of(processing));

        Payment result = paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        assertThat(result).isSameAs(processing);
        verify(paymentGateway, never()).authorize(any(), any());
    }

    @Test
    @DisplayName("PG 호출이 실패하면 PG_REQUEST_FAILED로 기록하고 예외를 그대로 전달한다")
    void recordGatewayFailure() {
        Payment payment = payment(PaymentStatus.PROCESSING);
        ExternalPaymentException cause = new ExternalPaymentException(new SocketTimeoutException("Read timed out"));
        given(paymentProcessor.accept(anyLong(), anyLong(), anyString())).willReturn(payment);
        given(paymentProcessor.startProcessing(payment.getId())).willReturn(Optional.of(payment));
        given(paymentGateway.authorize(payment.getId(), Money.of(10000))).willThrow(cause);

        assertThatThrownBy(() -> paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY)).isSameAs(cause);

        verify(paymentProcessor).failWithError(payment.getId(), PaymentErrorCode.PG_REQUEST_FAILED, cause);
        verify(paymentProcessor, never()).settle(any(), any());
    }

    @Test
    @DisplayName("확정에 실패하면 SETTLEMENT_FAILED로 기록하고 예외를 그대로 전달한다")
    void recordSettlementFailure() {
        Payment payment = payment(PaymentStatus.PROCESSING);
        PaymentAuthorization authorization =
                new PaymentAuthorization(AuthorizationStatus.APPROVED, PG_TRANSACTION_ID);
        IllegalStateException cause = new IllegalStateException("확정 도중 발생한 오류");
        given(paymentProcessor.accept(anyLong(), anyLong(), anyString())).willReturn(payment);
        given(paymentProcessor.startProcessing(payment.getId())).willReturn(Optional.of(payment));
        given(paymentGateway.authorize(payment.getId(), Money.of(10000))).willReturn(authorization);
        given(paymentProcessor.settle(payment.getId(), authorization)).willThrow(cause);

        assertThatThrownBy(() -> paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY)).isSameAs(cause);

        verify(paymentProcessor).failWithError(payment.getId(), PaymentErrorCode.SETTLEMENT_FAILED, cause);
    }

    @Test
    @DisplayName("실패를 기록하지 못해도 원래 실패 원인을 그대로 전달한다")
    void keepOriginalCauseWhenRecordingFails() {
        Payment payment = payment(PaymentStatus.PROCESSING);
        ExternalPaymentException cause = new ExternalPaymentException(new SocketTimeoutException("Read timed out"));
        given(paymentProcessor.accept(anyLong(), anyLong(), anyString())).willReturn(payment);
        given(paymentProcessor.startProcessing(payment.getId())).willReturn(Optional.of(payment));
        given(paymentGateway.authorize(payment.getId(), Money.of(10000))).willThrow(cause);
        willThrow(new IllegalStateException("기록 실패"))
                .given(paymentProcessor).failWithError(any(), any(), any());

        assertThatThrownBy(() -> paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY)).isSameAs(cause);
    }

    private static Payment payment(PaymentStatus status) {
        Payment payment = Payment.pending(CUSTOMER_ID, Money.of(10000), IDEMPOTENCY_KEY);
        ReflectionTestUtils.setField(payment, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(payment, "status", status);
        return payment;
    }
}
