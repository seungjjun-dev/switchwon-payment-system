package com.switchwon.payment.payment.presentation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentRepository;
import com.switchwon.payment.payment.domain.PaymentStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class PaymentControllerTest {

    private static final long CUSTOMER_ID = 1;
    private static final String IDEMPOTENCY_KEY = "payment-request-001";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PaymentRepository paymentRepository;

    @Test
    @Transactional
    @DisplayName("결제를 요청하면 201과 함께 PENDING 결제를 반환한다")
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
                            "status": "PENDING",
                            "failureReason": null,
                            "pgTransactionId": null
                          }
                        }
                        """))
                .andExpect(jsonPath("$.returnObject.paymentId").isNotEmpty())
                .andExpect(jsonPath("$.returnObject.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.returnObject.updatedAt").isNotEmpty());
    }

    @Test
    @Transactional
    @DisplayName("결제 요청은 멱등키와 함께 PENDING 원장으로 저장된다")
    void requestPaymentStoresLedger() throws Exception {
        UUID paymentId = requestPaymentAndGetId(IDEMPOTENCY_KEY, 10000);

        Payment payment = paymentRepository.findById(paymentId).orElseThrow();

        assertThat(payment.getCustomerId()).isEqualTo(CUSTOMER_ID);
        assertThat(payment.getAmount()).isEqualTo(Money.of(10000));
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payment.getIdempotencyKey()).isEqualTo(IDEMPOTENCY_KEY);
        assertThat(payment.getFailureReason()).isNull();
        assertThat(payment.getPgTransactionId()).isNull();
    }

    @Test
    @Transactional
    @DisplayName("접수한 결제를 단건 조회하면 같은 내용이 반환된다")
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
                            "status": "PENDING",
                            "failureReason": null,
                            "pgTransactionId": null
                          }
                        }
                        """.formatted(paymentId)))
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
    @DisplayName("100자를 넘는 멱등키는 400 INVALID_REQUEST로 거부한다")
    void requestPaymentWithTooLongIdempotencyKey() throws Exception {
        mockMvc.perform(paymentRequest("k".repeat(101), "{\"customerId\": 1, \"amount\": 10000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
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
