package com.switchwon.payment.payment;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import com.switchwon.payment.payment.application.PaymentProcessor;
import com.switchwon.payment.payment.application.PaymentService;
import com.switchwon.payment.payment.domain.ExternalPaymentException;
import com.switchwon.payment.payment.domain.ExternalPaymentGateway;
import com.switchwon.payment.payment.domain.FailureReason;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 결제 요청 하나가 PG 승인을 거쳐 지갑 차감과 상태 확정까지 가는 흐름을 실제 구성으로 확인한다.
 * 트랜잭션 경계를 그대로 관찰해야 하므로 테스트에 {@code @Transactional}을 걸지 않고 초기 데이터를 매번 다시 적재한다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RunningServerGatewayConfig.class)
@Sql({"/reset.sql", "/data.sql"})
class PaymentFlowIntegrationTest {

    private static final long CUSTOMER_ID = 1;
    private static final long WALLET_ID = 1;
    private static final long OTHER_CUSTOMER_ID = 2;
    private static final long INITIAL_BALANCE = 50000;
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

    @MockitoSpyBean
    private ExternalPaymentGateway paymentGateway;

    @MockitoSpyBean
    private WalletService walletService;

    @Test
    @DisplayName("PG 승인을 거쳐 지갑을 차감하고 COMPLETED로 저장한다")
    void completePayment() {
        Payment result = paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        Payment stored = paymentRepository.findById(result.getId()).orElseThrow();

        assertThat(stored.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(stored.getFailureReason()).isNull();
        assertThat(stored.getPgTransactionId()).isNotBlank();
        assertThat(stored.getPgRequestedAt()).isNotNull();
    }

    @Test
    @DisplayName("결제가 완료되면 잔액이 줄고 결제 식별자를 담은 PAYMENT 내역이 한 건 남는다")
    void completePaymentUpdatesWallet() {
        Payment result = paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        assertThat(balance()).isEqualTo(Money.of(40000));

        List<WalletTransaction> transactions = walletTransactionRepository.findByWalletId(WALLET_ID);
        assertThat(transactions).hasSize(1);

        WalletTransaction transaction = transactions.get(0);
        assertThat(transaction.getType()).isEqualTo(TransactionType.PAYMENT);
        assertThat(transaction.getPaymentId()).isEqualTo(result.getId());
        assertThat(transaction.getAmount()).isEqualTo(Money.of(10000));
        assertThat(transaction.getBalanceBefore()).isEqualTo(Money.of(INITIAL_BALANCE));
        assertThat(transaction.getBalanceAfter()).isEqualTo(Money.of(40000));
    }

    @Test
    @DisplayName("잔액과 결제 금액이 같으면 잔액이 0원이 되면서 완료된다")
    void completePaymentWithExactBalance() {
        Payment result = paymentService.pay(CUSTOMER_ID, INITIAL_BALANCE, IDEMPOTENCY_KEY);

        assertThat(result.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(balance()).isEqualTo(Money.zero());

        List<WalletTransaction> transactions = walletTransactionRepository.findByWalletId(WALLET_ID);
        assertThat(transactions.get(0).getBalanceAfter()).isEqualTo(Money.zero());
    }

    @Test
    @DisplayName("잔액보다 1원 많으면 잔액을 건드리지 않고 INSUFFICIENT_BALANCE로 저장한다")
    void insufficientBalance() {
        Payment result = paymentService.pay(CUSTOMER_ID, INITIAL_BALANCE + 1, IDEMPOTENCY_KEY);

        Payment stored = paymentRepository.findById(result.getId()).orElseThrow();

        assertThat(stored.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(stored.getFailureReason()).isEqualTo(FailureReason.INSUFFICIENT_BALANCE);
        assertThat(balance()).isEqualTo(Money.of(INITIAL_BALANCE));
        assertThat(walletTransactionRepository.findByWalletId(WALLET_ID)).isEmpty();
    }

    @Test
    @DisplayName("PG가 거절하면 잔액을 건드리지 않고 EXTERNAL_REJECTED로 저장한다")
    void rejectedByGateway() {
        Payment result = paymentService.pay(CUSTOMER_ID, 10999, IDEMPOTENCY_KEY);

        Payment stored = paymentRepository.findById(result.getId()).orElseThrow();

        assertThat(stored.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(stored.getFailureReason()).isEqualTo(FailureReason.EXTERNAL_REJECTED);
        assertThat(balance()).isEqualTo(Money.of(INITIAL_BALANCE));
        assertThat(walletTransactionRepository.findByWalletId(WALLET_ID)).isEmpty();
    }

    /**
     * 소켓 지연이 {@link ExternalPaymentException}으로 변환되는 것은 gateway 테스트에서 실제 HTTP로 확인했으므로
     * 여기서는 그 예외가 원장에 어떻게 남는지만 본다.
     */
    @Test
    @DisplayName("PG 응답이 timeout이면 잔액을 건드리지 않고 SYSTEM_ERROR와 오류 정보를 남긴다")
    void gatewayTimeout() {
        willThrow(new ExternalPaymentException(new HttpTimeoutException("Request cancelled")))
                .given(paymentGateway).authorize(any(), any());

        assertThatThrownBy(() -> paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY))
                .isInstanceOf(ExternalPaymentException.class);

        Payment stored = onlyPayment();

        assertThat(stored.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(stored.getFailureReason()).isEqualTo(FailureReason.SYSTEM_ERROR);
        assertThat(stored.getErrorCode()).isEqualTo(PaymentErrorCode.PG_REQUEST_FAILED);
        assertThat(stored.getErrorMessage()).contains("HttpTimeoutException: Request cancelled");
        assertThat(balance()).isEqualTo(Money.of(INITIAL_BALANCE));
        assertThat(walletTransactionRepository.findByWalletId(WALLET_ID)).isEmpty();
    }

    @Test
    @DisplayName("PG 승인 뒤 확정에 실패하면 지갑 변경은 롤백되고 실패 이력만 남는다")
    void settlementFailure() {
        willAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("확정 도중 발생한 오류");
        }).given(walletService).payIfSufficient(any(), any(), any());

        assertThatThrownBy(() -> paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY))
                .isInstanceOf(IllegalStateException.class);

        Payment stored = onlyPayment();

        assertThat(stored.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(stored.getFailureReason()).isEqualTo(FailureReason.SYSTEM_ERROR);
        assertThat(stored.getErrorCode()).isEqualTo(PaymentErrorCode.SETTLEMENT_FAILED);
        assertThat(stored.getErrorMessage()).contains("확정 도중 발생한 오류");
        assertThat(balance()).isEqualTo(Money.of(INITIAL_BALANCE));
        assertThat(walletTransactionRepository.findByWalletId(WALLET_ID)).isEmpty();
    }

    @Test
    @DisplayName("같은 키로 같은 결제를 두 번 요청하면 결제와 PG 호출과 차감이 각각 한 번만 일어난다")
    void repeatSameRequest() {
        Payment first = paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);
        Payment second = paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(second.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(paymentRepository.findAll()).hasSize(1);
        assertThat(balance()).isEqualTo(Money.of(40000));
        assertThat(walletTransactionRepository.findByWalletId(WALLET_ID)).hasSize(1);
        verify(paymentGateway, times(1)).authorize(any(), any());
    }

    @Test
    @DisplayName("같은 키로 금액이 다른 결제를 요청하면 거부하고 기존 결제와 지갑을 건드리지 않는다")
    void repeatWithDifferentAmount() {
        Payment first = paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        assertThatThrownBy(() -> paymentService.pay(CUSTOMER_ID, 20000, IDEMPOTENCY_KEY))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.IDEMPOTENCY_CONFLICT);

        assertThat(onlyPayment().getId()).isEqualTo(first.getId());
        assertThat(balance()).isEqualTo(Money.of(40000));
        assertThat(walletTransactionRepository.findByWalletId(WALLET_ID)).hasSize(1);
    }

    @Test
    @DisplayName("다른 고객이 같은 키를 쓰면 별개의 결제로 처리한다")
    void sameKeyFromAnotherCustomer() {
        Payment mine = paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);
        Payment others = paymentService.pay(OTHER_CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        assertThat(others.getId()).isNotEqualTo(mine.getId());
        assertThat(others.getCustomerId()).isEqualTo(OTHER_CUSTOMER_ID);
        assertThat(paymentRepository.findAll()).hasSize(2);
    }

    @Test
    @DisplayName("PENDING으로 남은 결제는 같은 키 재요청에서 최종 상태까지 확정된다")
    void resumePendingPayment() {
        Payment pending = paymentRepository.save(Payment.pending(CUSTOMER_ID, Money.of(10000), IDEMPOTENCY_KEY));

        Payment resumed = paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        assertThat(resumed.getId()).isEqualTo(pending.getId());
        assertThat(resumed.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(balance()).isEqualTo(Money.of(40000));
    }

    @Test
    @DisplayName("이미 PROCESSING인 결제는 PG를 호출하지 않고 현재 상태를 그대로 돌려준다")
    void doNotAuthorizeProcessingPayment() {
        Payment pending = paymentRepository.save(Payment.pending(CUSTOMER_ID, Money.of(10000), IDEMPOTENCY_KEY));
        paymentProcessor.startProcessing(pending.getId());

        Payment result = paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        assertThat(result.getId()).isEqualTo(pending.getId());
        assertThat(result.getStatus()).isEqualTo(PaymentStatus.PROCESSING);
        assertThat(balance()).isEqualTo(Money.of(INITIAL_BALANCE));
        verify(paymentGateway, never()).authorize(any(), any());
    }

    /**
     * 승인 요청은 진짜 gateway로 넘겨 내장 mock PG를 실제로 호출하고, 호출 시점의 상태만 들여다본다.
     * 트랜잭션이 없으면 JPA 비관적 락도 유지될 수 없으므로 락 부재도 이 관찰로 함께 확인된다.
     */
    @Test
    @DisplayName("PG를 호출하는 시점에는 트랜잭션이 없고 PROCESSING은 이미 저장되어 있다")
    void authorizeRunsOutsideTransaction() {
        AtomicBoolean transactionActive = new AtomicBoolean(true);
        AtomicReference<Payment> observed = new AtomicReference<>();

        willAnswer(invocation -> {
            transactionActive.set(TransactionSynchronizationManager.isActualTransactionActive());
            UUID paymentId = invocation.getArgument(0);
            observed.set(paymentRepository.findById(paymentId).orElseThrow());
            return invocation.callRealMethod();
        }).given(paymentGateway).authorize(any(), any());

        paymentService.pay(CUSTOMER_ID, 10000, IDEMPOTENCY_KEY);

        assertThat(transactionActive).isFalse();
        assertThat(observed.get().getStatus()).isEqualTo(PaymentStatus.PROCESSING);
        assertThat(observed.get().getPgRequestedAt()).isNotNull();
    }

    private Payment onlyPayment() {
        List<Payment> payments = paymentRepository.findAll();
        assertThat(payments).hasSize(1);
        return payments.get(0);
    }

    private Money balance() {
        Wallet wallet = walletRepository.findByCustomerId(CUSTOMER_ID).orElseThrow();
        return wallet.getBalance();
    }
}
