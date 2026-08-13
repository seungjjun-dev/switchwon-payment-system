package com.switchwon.payment.mockpg.dto;

public record AuthorizationRequest(String merchantPaymentId, long amount) {
}
