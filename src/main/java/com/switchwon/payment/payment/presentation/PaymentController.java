package com.switchwon.payment.payment.presentation;

import com.switchwon.payment.common.response.ApiResponse;
import com.switchwon.payment.common.response.PageResponse;
import com.switchwon.payment.payment.application.PaymentQueryService;
import com.switchwon.payment.payment.application.PaymentService;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentStatus;
import com.switchwon.payment.payment.presentation.dto.CustomerPaymentResponse;
import com.switchwon.payment.payment.presentation.dto.PaymentRequest;
import com.switchwon.payment.payment.presentation.dto.PaymentResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
@Validated
public class PaymentController {

    private static final String IN_PROGRESS_CODE = "PAYMENT_IN_PROGRESS";
    private static final String IN_PROGRESS_MESSAGE = "결제를 처리하고 있습니다.";
    private static final String CANCEL_IN_PROGRESS_CODE = "CANCEL_IN_PROGRESS";
    private static final String CANCEL_IN_PROGRESS_MESSAGE = "결제 취소를 처리하고 있습니다.";

    private final PaymentService paymentService;
    private final PaymentQueryService paymentQueryService;

    public PaymentController(PaymentService paymentService, PaymentQueryService paymentQueryService) {
        this.paymentService = paymentService;
        this.paymentQueryService = paymentQueryService;
    }

    @PostMapping("/payments")
    public ResponseEntity<ApiResponse<PaymentResponse>> requestPayment(
            @RequestHeader("Idempotency-Key") @NotBlank @Size(max = 100) String idempotencyKey,
            @Valid @RequestBody PaymentRequest request
    ) {
        Payment payment = paymentService.pay(request.customerId(), request.amount(), idempotencyKey);
        PaymentResponse response = PaymentResponse.from(payment);

        if (payment.getStatus() == PaymentStatus.PROCESSING) {
            ApiResponse<PaymentResponse> body =
                    new ApiResponse<>(IN_PROGRESS_CODE, IN_PROGRESS_MESSAGE, response);
            return ResponseEntity.accepted().body(body);
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(response));
    }

    @PostMapping("/payments/{paymentId}/cancel")
    public ResponseEntity<ApiResponse<PaymentResponse>> cancelPayment(@PathVariable UUID paymentId) {
        Payment payment = paymentService.cancel(paymentId);
        PaymentResponse response = PaymentResponse.from(payment);

        if (payment.getStatus() == PaymentStatus.CANCELING) {
            ApiResponse<PaymentResponse> body =
                    new ApiResponse<>(CANCEL_IN_PROGRESS_CODE, CANCEL_IN_PROGRESS_MESSAGE, response);
            return ResponseEntity.accepted().body(body);
        }
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/payments/{paymentId}")
    public ApiResponse<PaymentResponse> getPayment(@PathVariable UUID paymentId) {
        Payment payment = paymentService.getById(paymentId);
        return ApiResponse.success(PaymentResponse.from(payment));
    }

    @GetMapping("/customers/{customerId}/payments")
    public ApiResponse<PageResponse<CustomerPaymentResponse>> getCustomerPayments(
            @PathVariable Long customerId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        Page<Payment> payments = paymentQueryService.getCustomerPayments(customerId, page, size);
        Page<CustomerPaymentResponse> responses = payments.map(CustomerPaymentResponse::from);
        return ApiResponse.success(PageResponse.of(responses));
    }
}
