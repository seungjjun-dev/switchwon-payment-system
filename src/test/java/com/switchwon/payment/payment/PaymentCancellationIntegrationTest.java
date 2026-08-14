package com.switchwon.payment.payment;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import com.switchwon.payment.payment.application.PaymentProcessor;
import com.switchwon.payment.payment.application.PaymentService;
import com.switchwon.payment.payment.domain.ExternalPaymentException;
import com.switchwon.payment.payment.domain.ExternalPaymentGateway;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentErrorCode;
import com.switchwon.payment.payment.domain.PaymentRepository;
import com.switchwon.payment.payment.domain.PaymentStatus;
import com.switchwon.payment.payment.infrastructure.RunningServerGatewayConfig;
import com.switchwon.payment.wallet.application.WalletService;
import com.switchwon.payment.wallet.domain.TransactionType;
import com.switchwon.payment.wallet.domain.Wallet;
import com.switchwon.payment.wallet.domain.WalletRepository;
import com.switchwon.payment.wallet.domain.WalletTransaction;
import com.switchwon.payment.wallet.domain.WalletTransactionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 취소도 PG 호출 전후로 트랜잭션이 나뉘므로 테스트에 {@code @Transactional}을 걸지 않고 초기 데이터를 다시 적재한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RunningServerGatewayConfig.class)
@Sql({"/reset.sql", "/data.sql"})
class PaymentCancellationIntegrationTest {

    private static final long CUSTOMER_ID = 1;
    private static final long WALLET_ID = 1;
    private static final long INITIAL_BALANCE = 50000;
    private static final long PAYMENT_AMOUNT = 10000;
    private static final long CANCEL_REJECTED_AMOUNT = 10997;
    private static final String IDEMPOTENCY_KEY = "payment-request-001";

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentProcessor paymentProcessor;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private WalletTransactionRepository walletTransactionRepository;

    @Autowired
    private WalletService walletService;

    @MockitoSpyBean
    private ExternalPaymentGateway paymentGateway;

    @Test
    @DisplayName("완료된 결제를 취소하면 CANCELED가 되고 결제 금액이 전액 환불된다")
    void cancelCompletedPayment() {
        UUID paymentId = completedPayment(PAYMENT_AMOUNT);

        Payment canceled = paymentService.cancel(paymentId);

        assertThat(canceled.getStatus()).isEqualTo(PaymentStatus.CANCELED);
        assertThat(paymentRepository.findById(paymentId).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.CANCELED);
        assertThat(balance()).isEqualTo(Money.of(INITIAL_BALANCE));
    }

    @Test
    @DisplayName("환불하면 결제 식별자를 담은 REFUND 내역이 한 건 남는다")
    void cancelRecordsRefundTransaction() {
        UUID paymentId = completedPayment(PAYMENT_AMOUNT);

        paymentService.cancel(paymentId);

        WalletTransaction refund = onlyRefund();

        assertThat(refund.getPaymentId()).isEqualTo(paymentId);
        assertThat(refund.getAmount()).isEqualTo(Money.of(PAYMENT_AMOUNT));
        assertThat(refund.getBalanceBefore()).isEqualTo(Money.of(INITIAL_BALANCE - PAYMENT_AMOUNT));
        assertThat(refund.getBalanceAfter()).isEqualTo(Money.of(INITIAL_BALANCE));
    }

    @Test
    @DisplayName("같은 결제를 다시 취소해도 환불 내역은 한 건이고 잔액은 더 늘지 않는다")
    void cancelTwice() {
        UUID paymentId = completedPayment(PAYMENT_AMOUNT);
        paymentService.cancel(paymentId);

        Payment second = paymentService.cancel(paymentId);

        assertThat(second.getStatus()).isEqualTo(PaymentStatus.CANCELED);
        assertThat(balance()).isEqualTo(Money.of(INITIAL_BALANCE));
        assertThat(onlyRefund().getPaymentId()).isEqualTo(paymentId);
        verify(paymentGateway, times(1)).cancel(any(), any());
    }

    @Test
    @DisplayName("PG가 취소를 거절하면 COMPLETED로 되돌리고 취소 오류 정보를 남기며 잔액은 그대로다")
    void cancelRejectedByGateway() {
        UUID paymentId = completedPayment(CANCEL_REJECTED_AMOUNT);

        assertThatThrownBy(() -> paymentService.cancel(paymentId))
                .isInstanceOf(ExternalPaymentException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EXTERNAL_PAYMENT_ERROR);

        Payment stored = paymentRepository.findById(paymentId).orElseThrow();

        assertThat(stored.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(stored.getErrorCode()).isEqualTo(PaymentErrorCode.CANCEL_REJECTED);
        assertThat(stored.getErrorMessage()).isEqualTo("외부 PG가 결제 취소를 거절했습니다.");
        assertThat(balance()).isEqualTo(Money.of(INITIAL_BALANCE - CANCEL_REJECTED_AMOUNT));
        assertThat(refunds()).isEmpty();
    }

    @Test
    @DisplayName("PG 취소 결과를 확인하지 못하면 CANCELING을 유지하고 잔액을 건드리지 않는다")
    void cancelResultUnknown() {
        UUID paymentId = completedPayment(PAYMENT_AMOUNT);
        willThrow(new ExternalPaymentException()).given(paymentGateway).cancel(any(), any());

        Payment result = paymentService.cancel(paymentId);

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.CANCELING);

        Payment stored = paymentRepository.findById(paymentId).orElseThrow();

        assertThat(stored.getStatus()).isEqualTo(PaymentStatus.CANCELING);
        assertThat(stored.getErrorCode()).isNull();
        assertThat(balance()).isEqualTo(Money.of(INITIAL_BALANCE - PAYMENT_AMOUNT));
        assertThat(refunds()).isEmpty();
    }

    @Test
    @DisplayName("이미 CANCELING인 결제는 PG를 호출하지 않고 현재 상태를 그대로 돌려준다")
    void doNotCancelCancelingPayment() {
        UUID paymentId = completedPayment(PAYMENT_AMOUNT);
        paymentProcessor.startCanceling(paymentId);

        Payment result = paymentService.cancel(paymentId);

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.CANCELING);
        assertThat(refunds()).isEmpty();
        verify(paymentGateway, never()).cancel(any(), any());
    }

    @Test
    @DisplayName("완료되지 않은 결제를 취소하면 INVALID_PAYMENT_STATUS로 거부한다")
    void cancelFailedPayment() {
        UUID paymentId = paymentService.pay(CUSTOMER_ID, INITIAL_BALANCE + 1, IDEMPOTENCY_KEY).getId();

        assertThatThrownBy(() -> paymentService.cancel(paymentId))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_PAYMENT_STATUS);

        assertThat(paymentRepository.findById(paymentId).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.FAILED);
        verify(paymentGateway, never()).cancel(any(), any());
    }

    /**
     * 응용 흐름과 별개로 저장소에서도 중복 환불을 막는지 확인한다.
     */
    @Test
    @DisplayName("환불한 결제로 환불을 한 번 더 시도하면 unique 제약이 막는다")
    void refundTwiceViolatesConstraint() {
        UUID paymentId = completedPayment(PAYMENT_AMOUNT);
        paymentService.cancel(paymentId);

        assertThatThrownBy(() -> walletService.refund(CUSTOMER_ID, paymentId, Money.of(PAYMENT_AMOUNT)))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(balance()).isEqualTo(Money.of(INITIAL_BALANCE));
        assertThat(refunds()).hasSize(1);
    }

    @Test
    @DisplayName("존재하지 않는 결제를 취소하면 PAYMENT_NOT_FOUND로 거부한다")
    void cancelUnknownPayment() {
        assertThatThrownBy(() -> paymentService.cancel(UUID.randomUUID()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.PAYMENT_NOT_FOUND);
    }

    private UUID completedPayment(long amount) {
        Payment payment = paymentService.pay(CUSTOMER_ID, amount, IDEMPOTENCY_KEY);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        return payment.getId();
    }

    private WalletTransaction onlyRefund() {
        List<WalletTransaction> refunds = refunds();
        assertThat(refunds).hasSize(1);
        return refunds.get(0);
    }

    private List<WalletTransaction> refunds() {
        return walletTransactionRepository.findByWalletId(WALLET_ID).stream()
                .filter(transaction -> transaction.getType() == TransactionType.REFUND)
                .toList();
    }

    private Money balance() {
        Wallet wallet = walletRepository.findByCustomerId(CUSTOMER_ID).orElseThrow();
        return wallet.getBalance();
    }
}
