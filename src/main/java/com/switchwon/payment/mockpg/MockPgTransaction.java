package com.switchwon.payment.mockpg;

public record MockPgTransaction(String merchantPaymentId, String pgTransactionId, long amount, MockPgStatus status) {
}
