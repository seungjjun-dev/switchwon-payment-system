package com.switchwon.payment.payment.domain;

public record PaymentAuthorization(AuthorizationStatus status, String pgTransactionId) {
}
