package com.switchwon.payment.payment.infrastructure.dto;

public record PgTransactionResponse(String merchantPaymentId, String pgTransactionId, String status, long amount) {
}
