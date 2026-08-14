package com.switchwon.payment.payment.presentation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.payment.application.PaymentProcessor;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentRepository;
import com.switchwon.payment.payment.domain.PaymentStatus;
import com.switchwon.payment.payment.infrastructure.RunningServerGatewayConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(RunningServerGatewayConfig.class)
@Sql({"/reset.sql", "/data.sql"})
class PaymentControllerTest {

    private static final long CUSTOMER_ID = 1;
    private static final String IDEMPOTENCY_KEY = "payment-request-001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PaymentProcessor paymentProcessor;

    @Autowired
    private PaymentRepository paymentRepository;

    @Test
    @DisplayName("결제를 요청하면 201과 함께 완료된 결제를 반환한다")
    void requestPayment() throws Exception {
        mockMvc.perform(paymentRequest(IDEMPOTENCY_KEY, "{\"customerId\": 1, \"amount\": 10000}"))
                .andExpect(status().isCreated())
                .andExpect(content().json("""
                        {
                          "code": "OK",
                          "message": "정상적으로 처리되었습니다.",
                          "returnObject": {
                            "customerId": 1,
                            "amount": 10000,
                            "status": "COMPLETED",
                            "failureReason": null
                          }
                        }
                        """))
                .andExpect(jsonPath("$.returnObject.paymentId").isNotEmpty())
                .andExpect(jsonPath("$.returnObject.pgTransactionId").isNotEmpty())
                .andExpect(jsonPath("$.returnObject.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.returnObject.updatedAt").isNotEmpty());
    }

    @Test
    @DisplayName("결제 요청은 멱등키와 함께 결제 원장으로 저장된다")
    void requestPaymentStoresLedger() throws Exception {
        UUID paymentId = requestPaymentAndGetId(IDEMPOTENCY_KEY, 10000);

        Payment payment = paymentRepository.findById(paymentId).orElseThrow();

        assertThat(payment.getCustomerId()).isEqualTo(CUSTOMER_ID);
        assertThat(payment.getAmount()).isEqualTo(Money.of(10000));
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(payment.getIdempotencyKey()).isEqualTo(IDEMPOTENCY_KEY);
        assertThat(payment.getFailureReason()).isNull();
        assertThat(payment.getPgTransactionId()).isNotBlank();
    }

    @Test
    @DisplayName("잔액이 부족해 실패한 결제도 201과 함께 조회 가능한 결제 정보를 반환한다")
    void requestPaymentWithInsufficientBalance() throws Exception {
        mockMvc.perform(paymentRequest(IDEMPOTENCY_KEY, "{\"customerId\": 1, \"amount\": 60000}"))
                .andExpect(status().isCreated())
                .andExpect(content().json("""
                        {
                          "code": "OK",
                          "message": "정상적으로 처리되었습니다.",
                          "returnObject": {
                            "customerId": 1,
                            "amount": 60000,
                            "status": "FAILED",
                            "failureReason": "INSUFFICIENT_BALANCE"
                          }
                        }
                        """))
                .andExpect(jsonPath("$.returnObject.paymentId").isNotEmpty());
    }

    @Test
    @DisplayName("PG가 거절한 결제도 201과 함께 실패 사유를 반환한다")
    void requestPaymentRejectedByGateway() throws Exception {
        mockMvc.perform(paymentRequest(IDEMPOTENCY_KEY, "{\"customerId\": 1, \"amount\": 10999}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.returnObject.status").value("FAILED"))
                .andExpect(jsonPath("$.returnObject.failureReason").value("EXTERNAL_REJECTED"));
    }

    @Test
    @DisplayName("결제를 단건 조회하면 요청 응답과 같은 내용이 반환된다")
    void getPayment() throws Exception {
        UUID paymentId = requestPaymentAndGetId(IDEMPOTENCY_KEY, 10000);

        mockMvc.perform(get("/api/v1/payments/{paymentId}", paymentId))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "code": "OK",
                          "message": "정상적으로 처리되었습니다.",
                          "returnObject": {
                            "paymentId": "%s",
                            "customerId": 1,
                            "amount": 10000,
                            "status": "COMPLETED",
                            "failureReason": null
                          }
                        }
                        """.formatted(paymentId)))
                .andExpect(jsonPath("$.returnObject.pgTransactionId").isNotEmpty())
                .andExpect(jsonPath("$.returnObject.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.returnObject.updatedAt").isNotEmpty());
    }

    @Test
    @DisplayName("존재하지 않는 결제 조회는 404 PAYMENT_NOT_FOUND로 응답한다")
    void getUnknownPayment() throws Exception {
        mockMvc.perform(get("/api/v1/payments/{paymentId}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(content().json("""
                        {
                          "code": "PAYMENT_NOT_FOUND",
                          "message": "결제를 찾을 수 없습니다.",
                          "returnObject": null
                        }
                        """, true));
    }

    @Test
    @DisplayName("0원 결제 요청은 400 INVALID_REQUEST로 거부한다")
    void requestPaymentWithZeroAmount() throws Exception {
        mockMvc.perform(paymentRequest(IDEMPOTENCY_KEY, "{\"customerId\": 1, \"amount\": 0}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("""
                        {
                          "code": "INVALID_REQUEST",
                          "message": "요청 값이 올바르지 않습니다.",
                          "returnObject": null
                        }
                        """, true));
    }

    @Test
    @DisplayName("음수 금액 결제 요청은 400 INVALID_REQUEST로 거부한다")
    void requestPaymentWithNegativeAmount() throws Exception {
        mockMvc.perform(paymentRequest(IDEMPOTENCY_KEY, "{\"customerId\": 1, \"amount\": -1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("금액을 담지 않은 결제 요청은 400 INVALID_REQUEST로 거부한다")
    void requestPaymentWithoutAmount() throws Exception {
        mockMvc.perform(paymentRequest(IDEMPOTENCY_KEY, "{\"customerId\": 1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("고객을 담지 않은 결제 요청은 400 INVALID_REQUEST로 거부한다")
    void requestPaymentWithoutCustomerId() throws Exception {
        mockMvc.perform(paymentRequest(IDEMPOTENCY_KEY, "{\"amount\": 10000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("멱등키 헤더가 없는 결제 요청은 400 INVALID_REQUEST로 거부한다")
    void requestPaymentWithoutIdempotencyKey() throws Exception {
        mockMvc.perform(post("/api/v1/payments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\": 1, \"amount\": 10000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("공백뿐인 멱등키는 400 INVALID_REQUEST로 거부한다")
    void requestPaymentWithBlankIdempotencyKey() throws Exception {
        mockMvc.perform(paymentRequest(" ", "{\"customerId\": 1, \"amount\": 10000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("100자 멱등키는 그대로 받아들인다")
    void requestPaymentWithLongestIdempotencyKey() throws Exception {
        String key = "k".repeat(100);

        mockMvc.perform(paymentRequest(key, "{\"customerId\": 1, \"amount\": 10000}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.returnObject.status").value("COMPLETED"));
    }

    @Test
    @DisplayName("100자를 넘는 멱등키는 400 INVALID_REQUEST로 거부한다")
    void requestPaymentWithTooLongIdempotencyKey() throws Exception {
        mockMvc.perform(paymentRequest("k".repeat(101), "{\"customerId\": 1, \"amount\": 10000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("같은 키로 같은 결제를 다시 요청하면 최초 요청과 같은 결제를 그대로 돌려준다")
    void requestSamePaymentTwice() throws Exception {
        UUID paymentId = requestPaymentAndGetId(IDEMPOTENCY_KEY, 10000);

        mockMvc.perform(paymentRequest(IDEMPOTENCY_KEY, "{\"customerId\": 1, \"amount\": 10000}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.returnObject.paymentId").value(paymentId.toString()))
                .andExpect(jsonPath("$.returnObject.status").value("COMPLETED"));
    }

    @Test
    @DisplayName("같은 키로 금액이 다른 결제를 요청하면 409 IDEMPOTENCY_CONFLICT로 거부한다")
    void requestDifferentPaymentWithSameKey() throws Exception {
        requestPaymentAndGetId(IDEMPOTENCY_KEY, 10000);

        mockMvc.perform(paymentRequest(IDEMPOTENCY_KEY, "{\"customerId\": 1, \"amount\": 20000}"))
                .andExpect(status().isConflict())
                .andExpect(content().json("""
                        {
                          "code": "IDEMPOTENCY_CONFLICT",
                          "message": "이미 사용한 멱등키로 다른 결제를 요청했습니다.",
                          "returnObject": null
                        }
                        """, true));
    }

    @Test
    @DisplayName("다른 요청이 처리 중인 결제는 202 PAYMENT_IN_PROGRESS와 현재 결제 정보로 응답한다")
    void requestPaymentAlreadyInProgress() throws Exception {
        Payment pending = paymentRepository.save(Payment.pending(CUSTOMER_ID, Money.of(10000), IDEMPOTENCY_KEY));
        paymentProcessor.startProcessing(pending.getId());

        mockMvc.perform(paymentRequest(IDEMPOTENCY_KEY, "{\"customerId\": 1, \"amount\": 10000}"))
                .andExpect(status().isAccepted())
                .andExpect(content().json("""
                        {
                          "code": "PAYMENT_IN_PROGRESS",
                          "message": "결제를 처리하고 있습니다.",
                          "returnObject": {
                            "paymentId": "%s",
                            "status": "PROCESSING"
                          }
                        }
                        """.formatted(pending.getId())));
    }

    @Test
    @DisplayName("존재하지 않는 고객의 결제 요청은 404 CUSTOMER_NOT_FOUND로 응답한다")
    void requestPaymentForUnknownCustomer() throws Exception {
        mockMvc.perform(paymentRequest(IDEMPOTENCY_KEY, "{\"customerId\": 999, \"amount\": 10000}"))
                .andExpect(status().isNotFound())
                .andExpect(content().json("""
                        {
                          "code": "CUSTOMER_NOT_FOUND",
                          "message": "고객을 찾을 수 없습니다.",
                          "returnObject": null
                        }
                        """, true));
    }

    @Test
    @DisplayName("완료된 결제를 취소하면 200과 CANCELED 결제를 반환한다")
    void cancelPayment() throws Exception {
        UUID paymentId = requestPaymentAndGetId(IDEMPOTENCY_KEY, 10000);

        mockMvc.perform(post("/api/v1/payments/{paymentId}/cancel", paymentId))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "code": "OK",
                          "message": "정상적으로 처리되었습니다.",
                          "returnObject": {
                            "paymentId": "%s",
                            "customerId": 1,
                            "amount": 10000,
                            "status": "CANCELED",
                            "failureReason": null
                          }
                        }
                        """.formatted(paymentId)));
    }

    @Test
    @DisplayName("이미 취소된 결제를 다시 취소하면 200과 기존 취소 결과를 반환한다")
    void cancelPaymentTwice() throws Exception {
        UUID paymentId = requestPaymentAndGetId(IDEMPOTENCY_KEY, 10000);
        mockMvc.perform(post("/api/v1/payments/{paymentId}/cancel", paymentId));

        mockMvc.perform(post("/api/v1/payments/{paymentId}/cancel", paymentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.returnObject.status").value("CANCELED"));
    }

    @Test
    @DisplayName("다른 요청이 취소하고 있는 결제는 202 CANCEL_IN_PROGRESS와 현재 결제 정보로 응답한다")
    void cancelPaymentAlreadyInProgress() throws Exception {
        UUID paymentId = requestPaymentAndGetId(IDEMPOTENCY_KEY, 10000);
        paymentProcessor.startCanceling(paymentId);

        mockMvc.perform(post("/api/v1/payments/{paymentId}/cancel", paymentId))
                .andExpect(status().isAccepted())
                .andExpect(content().json("""
                        {
                          "code": "CANCEL_IN_PROGRESS",
                          "message": "결제 취소를 처리하고 있습니다.",
                          "returnObject": {
                            "paymentId": "%s",
                            "status": "CANCELING"
                          }
                        }
                        """.formatted(paymentId)));
    }

    @Test
    @DisplayName("PG가 취소를 거절하면 502 EXTERNAL_PAYMENT_ERROR로 응답한다")
    void cancelPaymentRejectedByGateway() throws Exception {
        UUID paymentId = requestPaymentAndGetId(IDEMPOTENCY_KEY, 10997);

        mockMvc.perform(post("/api/v1/payments/{paymentId}/cancel", paymentId))
                .andExpect(status().isBadGateway())
                .andExpect(content().json("""
                        {
                          "code": "EXTERNAL_PAYMENT_ERROR",
                          "message": "외부 결제 요청에 실패했습니다.",
                          "returnObject": null
                        }
                        """, true));
    }

    @Test
    @DisplayName("완료되지 않은 결제를 취소하면 409 INVALID_PAYMENT_STATUS로 응답한다")
    void cancelUncancelablePayment() throws Exception {
        UUID paymentId = requestPaymentAndGetId(IDEMPOTENCY_KEY, 60000);

        mockMvc.perform(post("/api/v1/payments/{paymentId}/cancel", paymentId))
                .andExpect(status().isConflict())
                .andExpect(content().json("""
                        {
                          "code": "INVALID_PAYMENT_STATUS",
                          "message": "현재 결제 상태에서 처리할 수 없는 요청입니다.",
                          "returnObject": null
                        }
                        """, true));
    }

    @Test
    @DisplayName("존재하지 않는 결제를 취소하면 404 PAYMENT_NOT_FOUND로 응답한다")
    void cancelUnknownPayment() throws Exception {
        mockMvc.perform(post("/api/v1/payments/{paymentId}/cancel", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
    }

    private UUID requestPaymentAndGetId(String idempotencyKey, long amount) throws Exception {
        String body = mockMvc.perform(paymentRequest(idempotencyKey,
                        "{\"customerId\": %d, \"amount\": %d}".formatted(CUSTOMER_ID, amount)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode returnObject = objectMapper.readTree(body).get("returnObject");
        return UUID.fromString(returnObject.get("paymentId").asText());
    }

    private static MockHttpServletRequestBuilder paymentRequest(String idempotencyKey, String body) {
        return post("/api/v1/payments")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }
}
