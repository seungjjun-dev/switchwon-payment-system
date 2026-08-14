package com.switchwon.payment.mockpg;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 실패 시나리오는 승인 금액으로 유도한다. 요청에 시나리오 필드를 두면 연동하는 쪽이 실제 PG 계약에 없는 값을
 * 항상 채워 보내야 하므로, 금액의 끝 세 자리만 예약해 계약을 그대로 유지한다.
 */
@Service
public class MockPgService {

    private static final long SCENARIO_UNIT = 1000;
    private static final long REJECTED_SUFFIX = 999;
    private static final long DELAYED_SUFFIX = 998;
    private static final long CANCEL_REJECTED_SUFFIX = 997;

    private static final DateTimeFormatter TRANSACTION_ID_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final Map<String, MockPgTransaction> transactions = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();

    private final MockPgProperties properties;

    public MockPgService(MockPgProperties properties) {
        this.properties = properties;
    }

    public MockPgTransaction authorize(String merchantPaymentId, long amount) {
        if (amount % SCENARIO_UNIT == DELAYED_SUFFIX) {
            delay();
        }

        MockPgTransaction existing = transactions.get(merchantPaymentId);
        if (existing != null) {
            return existing;
        }

        MockPgStatus status = amount % SCENARIO_UNIT == REJECTED_SUFFIX ? MockPgStatus.REJECTED : MockPgStatus.APPROVED;
        MockPgTransaction transaction = new MockPgTransaction(merchantPaymentId, nextPgTransactionId(), amount, status);

        MockPgTransaction stored = transactions.putIfAbsent(merchantPaymentId, transaction);
        return stored != null ? stored : transaction;
    }

    /**
     * 승인하지 않은 거래와 끝 세 자리가 {@code 997}인 금액의 취소는 거절한다. 알 수 없는 거래 식별자도 같은 응답으로
     * 돌려주어 취소 거절과 승인 취소만 계약에 남긴다.
     */
    public MockPgTransaction cancel(String pgTransactionId, String merchantPaymentId) {
        Optional<MockPgTransaction> found = findByPgTransactionId(pgTransactionId);
        if (found.isEmpty()) {
            return new MockPgTransaction(merchantPaymentId, pgTransactionId, 0, MockPgStatus.REJECTED);
        }

        MockPgTransaction transaction = found.get();
        if (transaction.status() == MockPgStatus.REJECTED
                || transaction.amount() % SCENARIO_UNIT == CANCEL_REJECTED_SUFFIX) {
            return new MockPgTransaction(
                transaction.merchantPaymentId(), pgTransactionId, transaction.amount(), MockPgStatus.REJECTED);
        }

        return transactions.computeIfPresent(transaction.merchantPaymentId(), (key, current) ->
                new MockPgTransaction(key, current.pgTransactionId(), current.amount(), MockPgStatus.CANCELED));
    }

    private Optional<MockPgTransaction> findByPgTransactionId(String pgTransactionId) {
        return transactions.values().stream()
                .filter(transaction -> transaction.pgTransactionId().equals(pgTransactionId))
                .findFirst();
    }

    private String nextPgTransactionId() {
        String date = LocalDate.now().format(TRANSACTION_ID_DATE);
        return "pg-%s-%04d".formatted(date, sequence.incrementAndGet());
    }

    private void delay() {
        try {
            Thread.sleep(properties.delay());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
