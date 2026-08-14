package com.switchwon.payment.payment.presentation;

import com.switchwon.payment.common.response.ApiResponse;
import com.switchwon.payment.common.response.PageResponse;
import com.switchwon.payment.payment.application.PaymentDetail;
import com.switchwon.payment.payment.application.PaymentQueryService;
import com.switchwon.payment.payment.application.PaymentSearchCondition;
import com.switchwon.payment.payment.domain.FailureReason;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentStatus;
import com.switchwon.payment.payment.presentation.dto.AdminPaymentDetailResponse;
import com.switchwon.payment.payment.presentation.dto.AdminPaymentResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Validated
public class AdminPaymentController {

    private final PaymentQueryService paymentQueryService;

    public AdminPaymentController(PaymentQueryService paymentQueryService) {
        this.paymentQueryService = paymentQueryService;
    }

    @GetMapping("/admin/payments")
    public ApiResponse<PageResponse<AdminPaymentResponse>> searchPayments(
            @RequestParam(required = false) Long customerId,
            @RequestParam(required = false) PaymentStatus status,
            @RequestParam(required = false) FailureReason failureReason,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        PaymentSearchCondition condition =
                new PaymentSearchCondition(customerId, status, failureReason, from, to);
        Page<Payment> payments = paymentQueryService.search(condition, page, size);
        Page<AdminPaymentResponse> responses = payments.map(AdminPaymentResponse::from);
        return ApiResponse.success(PageResponse.of(responses));
    }

    @GetMapping("/admin/payments/{paymentId}")
    public ApiResponse<AdminPaymentDetailResponse> getPayment(@PathVariable UUID paymentId) {
        PaymentDetail detail = paymentQueryService.getDetail(paymentId);
        return ApiResponse.success(AdminPaymentDetailResponse.from(detail));
    }
}
