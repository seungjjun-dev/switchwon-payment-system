package com.switchwon.payment.payment.application;

import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentRepository;
import com.switchwon.payment.wallet.application.WalletService;
import com.switchwon.payment.wallet.domain.CustomerRepository;
import com.switchwon.payment.wallet.domain.WalletTransaction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class PaymentQueryService {

    private static final Sort LATEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt");

    private final PaymentRepository paymentRepository;
    private final CustomerRepository customerRepository;
    private final WalletService walletService;

    public PaymentQueryService(
            PaymentRepository paymentRepository,
            CustomerRepository customerRepository,
            WalletService walletService
    ) {
        this.paymentRepository = paymentRepository;
        this.customerRepository = customerRepository;
        this.walletService = walletService;
    }

    @Transactional(readOnly = true)
    public Page<Payment> getCustomerPayments(Long customerId, int page, int size) {
        if (!customerRepository.existsById(customerId)) {
            throw new BusinessException(ErrorCode.CUSTOMER_NOT_FOUND);
        }
        return paymentRepository.findByCustomerId(customerId, pageRequest(page, size));
    }

    @Transactional(readOnly = true)
    public Page<Payment> search(PaymentSearchCondition condition, int page, int size) {
        return paymentRepository.search(
                condition.customerId(),
                condition.status(),
                condition.failureReason(),
                condition.from(),
                condition.to(),
                pageRequest(page, size)
        );
    }

    @Transactional(readOnly = true)
    public PaymentDetail getDetail(UUID paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));
        List<WalletTransaction> walletTransactions = walletService.getTransactionsByPaymentId(paymentId);
        return new PaymentDetail(payment, walletTransactions);
    }

    private static Pageable pageRequest(int page, int size) {
        return PageRequest.of(page, size, LATEST_FIRST);
    }
}
