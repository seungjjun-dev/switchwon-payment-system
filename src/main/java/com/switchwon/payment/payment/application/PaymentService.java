package com.switchwon.payment.payment.application;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import com.switchwon.payment.payment.domain.CancellationStatus;
import com.switchwon.payment.payment.domain.ExternalPaymentException;
import com.switchwon.payment.payment.domain.ExternalPaymentGateway;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentAuthorization;
import com.switchwon.payment.payment.domain.PaymentErrorCode;
import com.switchwon.payment.payment.domain.PaymentRepository;
import com.switchwon.payment.payment.domain.PaymentStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.UUID;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentProcessor paymentProcessor;
    private final ExternalPaymentGateway paymentGateway;
    private final PaymentRepository paymentRepository;

    public PaymentService(
            PaymentProcessor paymentProcessor,
            ExternalPaymentGateway paymentGateway,
            PaymentRepository paymentRepository
    ) {
        this.paymentProcessor = paymentProcessor;
        this.paymentGateway = paymentGateway;
        this.paymentRepository = paymentRepository;
    }

    public Payment pay(Long customerId, long amount, String idempotencyKey) {
        Optional<Payment> requested = findByIdempotencyKey(customerId, idempotencyKey);
        if (requested.isPresent()) {
            return resume(requested.get(), amount);
        }

        Payment accepted;
        try {
            accepted = paymentProcessor.accept(customerId, amount, idempotencyKey);
        } catch (DataIntegrityViolationException e) {
            Payment stored = findByIdempotencyKey(customerId, idempotencyKey)
                    .orElseThrow(() -> new BusinessException(ErrorCode.INTERNAL_SERVER_ERROR, e));
            log.info("동일 멱등키 결제가 먼저 접수되어 기존 결제로 처리합니다: paymentId={}", stored.getId());
            return resume(stored, amount);
        }
        return proceed(accepted.getId());
    }

    private Payment resume(Payment requested, long amount) {
        if (!requested.getAmount().equals(Money.of(amount))) {
            throw new BusinessException(ErrorCode.IDEMPOTENCY_CONFLICT);
        }
        if (requested.getStatus() != PaymentStatus.PENDING) {
            return requested;
        }
        return proceed(requested.getId());
    }

    private Payment proceed(UUID paymentId) {
        Optional<Payment> started = paymentProcessor.startProcessing(paymentId);
        if (started.isEmpty()) {
            log.info("다른 요청이 결제를 처리하고 있어 PG를 호출하지 않습니다: paymentId={}", paymentId);
            return getById(paymentId);
        }
        Payment processing = started.get();

        PaymentAuthorization authorization;
        try {
            authorization = paymentGateway.authorize(paymentId, processing.getAmount());
        } catch (RuntimeException e) {
            recordFailure(paymentId, PaymentErrorCode.PG_REQUEST_FAILED, e);
            throw e;
        }

        try {
            return paymentProcessor.settle(paymentId, authorization);
        } catch (RuntimeException e) {
            recordFailure(paymentId, PaymentErrorCode.SETTLEMENT_FAILED, e);
            throw e;
        }
    }

    public Payment cancel(UUID paymentId) {
        Optional<Payment> canceling = paymentProcessor.startCanceling(paymentId);
        if (canceling.isEmpty()) {
            return alreadyHandled(getById(paymentId));
        }

        String pgTransactionId = canceling.get().getPgTransactionId();
        CancellationStatus status;
        try {
            status = paymentGateway.cancel(paymentId, pgTransactionId);
        } catch (ExternalPaymentException e) {
            log.error("PG 취소 결과를 확인하지 못해 취소 진행 중으로 남깁니다: paymentId={}", paymentId, e);
            return getById(paymentId);
        }

        if (status != CancellationStatus.CANCELED) {
            paymentProcessor.failCancellation(paymentId, PaymentErrorCode.CANCEL_REJECTED);
            throw new ExternalPaymentException();
        }
        return paymentProcessor.completeCancellation(paymentId);
    }

    private Payment alreadyHandled(Payment payment) {
        PaymentStatus status = payment.getStatus();
        if (status != PaymentStatus.CANCELED && status != PaymentStatus.CANCELING) {
            throw new BusinessException(ErrorCode.INVALID_PAYMENT_STATUS);
        }
        log.info("이미 취소를 시작한 결제라 PG를 호출하지 않습니다: paymentId={}, status={}", payment.getId(), status);
        return payment;
    }

    private Optional<Payment> findByIdempotencyKey(Long customerId, String idempotencyKey) {
        return paymentRepository.findByCustomerIdAndIdempotencyKey(customerId, idempotencyKey);
    }

    private void recordFailure(UUID paymentId, PaymentErrorCode errorCode, RuntimeException cause) {
        try {
            paymentProcessor.failWithError(paymentId, errorCode, cause);
        } catch (RuntimeException e) {
            log.error("결제 실패 정보를 저장하지 못했습니다: paymentId={}, errorCode={}", paymentId, errorCode, e);
        }
    }

    public Payment getById(UUID paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));
    }
}
