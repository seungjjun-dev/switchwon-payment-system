package com.switchwon.payment.payment.infrastructure.dto;

public record PgAuthorizationRequest(String merchantPaymentId, long amount) {
}
