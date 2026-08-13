package com.switchwon.payment.wallet.presentation.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record TopUpRequest(@NotNull @Positive Long amount) {
}
