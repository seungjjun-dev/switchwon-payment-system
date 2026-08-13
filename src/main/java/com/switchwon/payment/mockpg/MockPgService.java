package com.switchwon.payment.mockpg;

import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Map;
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
