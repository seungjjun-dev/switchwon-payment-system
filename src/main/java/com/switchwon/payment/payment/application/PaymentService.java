package com.switchwon.payment.payment.application;

import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import com.switchwon.payment.payment.domain.ExternalPaymentGateway;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentAuthorization;
import com.switchwon.payment.payment.domain.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class PaymentService {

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
        PaymentAuthorization authorization = paymentGateway.authorize(paymentId, processing.getAmount());

        return paymentProcessor.settle(paymentId, authorization);
    }

    @Transactional(readOnly = true)
    public Payment getById(UUID paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));
    }
}
