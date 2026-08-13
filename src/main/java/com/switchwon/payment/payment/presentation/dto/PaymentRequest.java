package com.switchwon.payment.payment.presentation.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record PaymentRequest(@NotNull Long customerId, @NotNull @Positive Long amount) {
}
