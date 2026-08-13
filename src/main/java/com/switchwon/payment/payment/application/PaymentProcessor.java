package com.switchwon.payment.payment.application;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import com.switchwon.payment.payment.domain.AuthorizationStatus;
import com.switchwon.payment.payment.domain.FailureReason;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentAuthorization;
import com.switchwon.payment.payment.domain.PaymentRepository;
import com.switchwon.payment.wallet.application.WalletService;
import com.switchwon.payment.wallet.domain.CustomerRepository;
import com.switchwon.payment.wallet.domain.WalletTransaction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentProcessor {

    private static final Logger log = LoggerFactory.getLogger(PaymentProcessor.class);

    private final PaymentRepository paymentRepository;
    private final CustomerRepository customerRepository;
    private final WalletService walletService;

    public PaymentProcessor(
            PaymentRepository paymentRepository,
            CustomerRepository customerRepository,
            WalletService walletService
    ) {
        this.paymentRepository = paymentRepository;
        this.customerRepository = customerRepository;
        this.walletService = walletService;
    }

    @Transactional
    public Payment accept(Long customerId, long amount, String idempotencyKey) {
        Money paymentAmount = Money.of(amount);
        boolean customerExists = customerRepository.existsById(customerId);
        if (!customerExists) {
            throw new BusinessException(ErrorCode.CUSTOMER_NOT_FOUND);
        }

        Payment payment = Payment.pending(customerId, paymentAmount, idempotencyKey);
        return paymentRepository.save(payment);
    }

    @Transactional
    public Payment startProcessing(UUID paymentId) {
        Payment payment = findById(paymentId);
        payment.startProcessing();
        return payment;
    }

    @Transactional
    public Payment settle(UUID paymentId, PaymentAuthorization authorization) {
        Payment payment = findById(paymentId);
        String pgTransactionId = authorization.pgTransactionId();

        if (authorization.status() != AuthorizationStatus.APPROVED) {
            payment.fail(FailureReason.EXTERNAL_REJECTED, pgTransactionId);
            log.info("PG가 결제를 거절했습니다: paymentId={}, pgTransactionId={}", paymentId, pgTransactionId);
            return payment;
        }

        Optional<WalletTransaction> withdrawal =
                walletService.payIfSufficient(payment.getCustomerId(), paymentId, payment.getAmount());
        if (withdrawal.isEmpty()) {
            payment.fail(FailureReason.INSUFFICIENT_BALANCE, pgTransactionId);
            log.info("지갑 잔액이 부족해 결제를 실패로 확정합니다: paymentId={}, customerId={}",
                    paymentId, payment.getCustomerId());
            return payment;
        }

        payment.complete(pgTransactionId);
        return payment;
    }

    private Payment findById(UUID paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));
    }
}
