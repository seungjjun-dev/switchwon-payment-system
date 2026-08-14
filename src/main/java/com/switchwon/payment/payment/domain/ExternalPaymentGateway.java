package com.switchwon.payment.payment.domain;

import com.switchwon.payment.common.domain.Money;

import java.util.UUID;

public interface ExternalPaymentGateway {

    PaymentAuthorization authorize(UUID paymentId, Money amount);

    CancellationStatus cancel(UUID paymentId, String pgTransactionId);
}
