package com.switchwon.payment.payment.application;

import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import com.switchwon.payment.payment.domain.ExternalPaymentGateway;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentAuthorization;
import com.switchwon.payment.payment.domain.PaymentErrorCode;
import com.switchwon.payment.payment.domain.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
        Payment accepted = paymentProcessor.accept(customerId, amount, idempotencyKey);
        UUID paymentId = accepted.getId();

        Payment processing = paymentProcessor.startProcessing(paymentId);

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

    private void recordFailure(UUID paymentId, PaymentErrorCode errorCode, RuntimeException cause) {
        try {
            paymentProcessor.failWithError(paymentId, errorCode, cause);
        } catch (RuntimeException e) {
            log.error("결제 실패 정보를 저장하지 못했습니다: paymentId={}, errorCode={}", paymentId, errorCode, e);
        }
    }

    @Transactional(readOnly = true)
    public Payment getById(UUID paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));
    }
}
