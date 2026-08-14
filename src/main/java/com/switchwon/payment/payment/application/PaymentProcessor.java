package com.switchwon.payment.payment.application;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import com.switchwon.payment.payment.domain.AuthorizationStatus;
import com.switchwon.payment.payment.domain.FailureReason;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentAuthorization;
import com.switchwon.payment.payment.domain.PaymentErrorCode;
import com.switchwon.payment.payment.domain.PaymentRepository;
import com.switchwon.payment.payment.domain.PaymentStatus;
import com.switchwon.payment.wallet.application.WalletService;
import com.switchwon.payment.wallet.domain.CustomerRepository;
import com.switchwon.payment.wallet.domain.WalletTransaction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentProcessor {

    private static final Logger log = LoggerFactory.getLogger(PaymentProcessor.class);

    private static final int MAX_ERROR_MESSAGE_LENGTH = 500;
    private static final String ELLIPSIS = "...";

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
        return paymentRepository.saveAndFlush(payment);
    }

    @Transactional
    public Optional<Payment> startProcessing(UUID paymentId) {
        OffsetDateTime requestedAt = OffsetDateTime.now();
        int changed = paymentRepository.startProcessing(paymentId, requestedAt);
        if (changed == 0) {
            return Optional.empty();
        }
        return Optional.of(findById(paymentId));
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

    @Transactional
    public Optional<Payment> startCanceling(UUID paymentId) {
        int changed = paymentRepository.startCanceling(paymentId, OffsetDateTime.now());
        if (changed == 0) {
            return Optional.empty();
        }
        return Optional.of(findById(paymentId));
    }

    @Transactional
    public Payment completeCancellation(UUID paymentId) {
        Payment payment = findById(paymentId);

        walletService.refund(payment.getCustomerId(), paymentId, payment.getAmount());
        payment.completeCancellation();

        log.info("결제를 취소하고 지갑에 환불했습니다: paymentId={}, customerId={}", paymentId, payment.getCustomerId());
        return payment;
    }

    @Transactional
    public Payment failCancellation(UUID paymentId, PaymentErrorCode errorCode) {
        Payment payment = findById(paymentId);

        payment.failCancellation(errorCode, errorCode.getDescription());
        log.error("결제 취소 실패를 확정하고 완료 상태로 되돌립니다: paymentId={}, errorCode={}", paymentId, errorCode);
        return payment;
    }

    /**
     * 실패를 알린 트랜잭션은 이미 롤백되었으므로 기록은 새 트랜잭션에서 커밋해야 한다.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void failWithError(UUID paymentId, PaymentErrorCode errorCode, Throwable cause) {
        Payment payment = findById(paymentId);
        if (payment.getStatus() != PaymentStatus.PROCESSING) {
            log.warn("이미 확정된 결제라 실패 정보를 남기지 않습니다: paymentId={}, status={}",
                    paymentId, payment.getStatus());
            return;
        }

        payment.failBySystemError(errorCode, describe(errorCode, cause));
        log.error("결제를 실패로 확정합니다: paymentId={}, errorCode={}", paymentId, errorCode);
    }

    private Payment findById(UUID paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));
    }

    private static String describe(PaymentErrorCode errorCode, Throwable cause) {
        String description = errorCode.getDescription() + " " + summarize(cause);
        if (description.length() <= MAX_ERROR_MESSAGE_LENGTH) {
            return description;
        }
        return description.substring(0, MAX_ERROR_MESSAGE_LENGTH - ELLIPSIS.length()) + ELLIPSIS;
    }

    private static String summarize(Throwable cause) {
        Throwable rootCause = cause;
        while (rootCause.getCause() != null) {
            rootCause = rootCause.getCause();
        }

        String message = rootCause.getMessage();
        if (message == null) {
            return rootCause.getClass().getSimpleName();
        }
        return rootCause.getClass().getSimpleName() + ": " + message;
    }
}
