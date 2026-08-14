package com.switchwon.payment.payment.application;

import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.wallet.domain.WalletTransaction;

import java.util.List;

public record PaymentDetail(Payment payment, List<WalletTransaction> walletTransactions) {
}
