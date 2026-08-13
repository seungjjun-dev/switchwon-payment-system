package com.switchwon.payment.payment.application;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentRepository;
import com.switchwon.payment.wallet.domain.CustomerRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final CustomerRepository customerRepository;

    public PaymentService(PaymentRepository paymentRepository, CustomerRepository customerRepository) {
        this.paymentRepository = paymentRepository;
        this.customerRepository = customerRepository;
    }

    @Transactional
    public Payment request(Long customerId, long amount, String idempotencyKey) {
        Money paymentAmount = Money.of(amount);
        boolean customerExists = customerRepository.existsById(customerId);
        if (!customerExists) {
            throw new BusinessException(ErrorCode.CUSTOMER_NOT_FOUND);
        }

        Payment payment = Payment.pending(customerId, paymentAmount, idempotencyKey);
        return paymentRepository.save(payment);
    }

    @Transactional(readOnly = true)
    public Payment getById(UUID paymentId) {
        return paymentRepository.findById(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));
    }
}
