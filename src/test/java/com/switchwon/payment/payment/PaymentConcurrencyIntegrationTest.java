package com.switchwon.payment.payment;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.payment.application.PaymentService;
import com.switchwon.payment.payment.domain.ExternalPaymentGateway;
import com.switchwon.payment.payment.domain.FailureReason;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentRepository;
import com.switchwon.payment.payment.domain.PaymentStatus;
import com.switchwon.payment.payment.infrastructure.RunningServerGatewayConfig;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(RunningServerGatewayConfig.class)
@Sql({"/reset.sql", "/data.sql", "/concurrent-payment.sql"})
class PaymentConcurrencyIntegrationTest {

    private static final long CUSTOMER_ID = 1;
    private static final long WALLET_ID = 1;
    private static final long INITIAL_BALANCE = 10000;
    private static final long PAYMENT_AMOUNT = 1000;
    private static final int REQUEST_COUNT = 20;
    private static final int AFFORDABLE_COUNT = (int) (INITIAL_BALANCE / PAYMENT_AMOUNT);
    private static final long TIMEOUT_SECONDS = 30;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private WalletTransactionRepository walletTransactionRepository;

    @MockitoSpyBean
    private ExternalPaymentGateway paymentGateway;

    @Test
    @DisplayName("잔액 10,000원에 1,000원 결제 20건을 동시에 요청하면 10건만 완료되고 잔액이 0원이 된다")
    void concurrentPaymentsDoNotOverdraw() throws Exception {
        payConcurrently(index -> "concurrent-payment-" + index);

        List<Payment> payments = paymentRepository.findAll();
        assertThat(payments).hasSize(REQUEST_COUNT);
        assertThat(payments).filteredOn(payment -> payment.getStatus() == PaymentStatus.COMPLETED)
                .hasSize(AFFORDABLE_COUNT);
        assertThat(payments).filteredOn(payment -> payment.getStatus() == PaymentStatus.FAILED)
                .hasSize(REQUEST_COUNT - AFFORDABLE_COUNT)
                .allMatch(payment -> payment.getFailureReason() == FailureReason.INSUFFICIENT_BALANCE);

        assertThat(balance()).isEqualTo(Money.zero());

        List<WalletTransaction> transactions = walletTransactionRepository.findByWalletId(WALLET_ID);
        assertThat(transactions).hasSize(AFFORDABLE_COUNT);
        assertThat(transactions).allMatch(transaction -> transaction.getType() == TransactionType.PAYMENT);
        assertThat(transactions)
                .extracting(transaction -> transaction.getAmount().getAmount())
                .containsOnly(PAYMENT_AMOUNT);

        // 차감이 겹쳤다면 같은 잔액에서 출발한 내역이 생기므로, 잔액 계단이 하나씩 내려가는지로 중복 차감을 가려낸다.
        assertThat(transactions)
                .extracting(transaction -> transaction.getBalanceAfter().getAmount())
                .containsExactlyInAnyOrder(0L, 1000L, 2000L, 3000L, 4000L, 5000L, 6000L, 7000L, 8000L, 9000L);
    }

    @Test
    @DisplayName("같은 멱등키로 20건을 동시에 요청하면 결제 한 건만 만들어지고 PG도 한 번만 호출한다")
    void concurrentRequestsWithSameKeyPayOnce() throws Exception {
        List<Payment> results = payConcurrently(index -> "concurrent-payment-key");

        Payment stored = onlyPayment();
        assertThat(results).extracting(Payment::getId).containsOnly(stored.getId());
        assertThat(results).extracting(Payment::getStatus)
                .isSubsetOf(PaymentStatus.PROCESSING, PaymentStatus.COMPLETED);

        verify(paymentGateway, times(1)).authorize(any(), any());

        assertThat(balance()).isEqualTo(Money.of(INITIAL_BALANCE - PAYMENT_AMOUNT));

        List<WalletTransaction> transactions = walletTransactionRepository.findByWalletId(WALLET_ID);
        assertThat(transactions).hasSize(1);
        assertThat(transactions.get(0).getPaymentId()).isEqualTo(stored.getId());
    }

    private List<Payment> payConcurrently(IntFunction<String> idempotencyKey) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(REQUEST_COUNT);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Payment>> futures = new ArrayList<>();

        try {
            for (int index = 0; index < REQUEST_COUNT; index++) {
                String key = idempotencyKey.apply(index);
                futures.add(executor.submit(() -> {
                    start.await();
                    return paymentService.pay(CUSTOMER_ID, PAYMENT_AMOUNT, key);
                }));
            }
            start.countDown();

            List<Payment> results = new ArrayList<>();
            for (Future<Payment> future : futures) {
                results.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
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
