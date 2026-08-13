package com.switchwon.payment.payment.infrastructure.dto;

public record PgAuthorizationResponse(String merchantPaymentId, String pgTransactionId, String status, long amount) {
}
