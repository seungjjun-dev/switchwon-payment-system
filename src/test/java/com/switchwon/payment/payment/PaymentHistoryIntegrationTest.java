package com.switchwon.payment.payment;

import com.switchwon.payment.payment.application.PaymentService;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.infrastructure.RunningServerGatewayConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@Import(RunningServerGatewayConfig.class)
@Sql({"/reset.sql", "/data.sql"})
class PaymentHistoryIntegrationTest {

    private static final long CUSTOMER_ID = 1;
    private static final long OTHER_CUSTOMER_ID = 2;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PaymentService paymentService;

    private UUID completed;
    private UUID rejected;
    private UUID insufficient;
    private UUID otherCustomer;
    private UUID secondCompleted;
    private OffsetDateTime boundary;

    @BeforeEach
    void createHistory() {
        completed = paymentService.pay(CUSTOMER_ID, 10000, "history-001").getId();
        rejected = paymentService.pay(CUSTOMER_ID, 10999, "history-002").getId();
        boundary = OffsetDateTime.now();
        insufficient = paymentService.pay(CUSTOMER_ID, 60000, "history-003").getId();
        otherCustomer = paymentService.pay(OTHER_CUSTOMER_ID, 1000, "history-004").getId();
        secondCompleted = paymentService.pay(CUSTOMER_ID, 5000, "history-005").getId();
    }

    @Test
    @DisplayName("고객 이력은 해당 고객의 결제만 생성 시각 내림차순으로 반환한다")
    void getCustomerPayments() throws Exception {
        mockMvc.perform(get("/api/v1/customers/{customerId}/payments", CUSTOMER_ID))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "code": "OK",
                          "message": "정상적으로 처리되었습니다.",
                          "returnObject": {
                            "items": [
                              {"paymentId": "%s", "amount": 5000, "status": "COMPLETED", "failureReason": null},
                              {"paymentId": "%s", "amount": 60000, "status": "FAILED",
                               "failureReason": "INSUFFICIENT_BALANCE"},
                              {"paymentId": "%s", "amount": 10999, "status": "FAILED",
                               "failureReason": "EXTERNAL_REJECTED"},
                              {"paymentId": "%s", "amount": 10000, "status": "COMPLETED", "failureReason": null}
                            ],
                            "page": 0,
                            "size": 20,
                            "totalElements": 4,
                            "totalPages": 1
                          }
                        }
                        """.formatted(secondCompleted, insufficient, rejected, completed)));
    }

    @Test
    @DisplayName("고객 이력에는 고객 식별자와 PG 거래 정보, 내부 오류 정보를 담지 않는다")
    void customerPaymentsHideInternalInformation() throws Exception {
        mockMvc.perform(get("/api/v1/customers/{customerId}/payments", CUSTOMER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.items[0]", aMapWithSize(6)))
                .andExpect(jsonPath("$.returnObject.items[0]", not(hasKey("customerId"))))
                .andExpect(jsonPath("$.returnObject.items[0]", not(hasKey("pgTransactionId"))))
                .andExpect(jsonPath("$.returnObject.items[0]", not(hasKey("errorCode"))))
                .andExpect(jsonPath("$.returnObject.items[0]", not(hasKey("errorMessage"))));
    }

    @Test
    @DisplayName("취소한 결제는 고객 이력에 CANCELED로 보인다")
    void canceledPaymentInCustomerHistory() throws Exception {
        mockMvc.perform(post("/api/v1/payments/{paymentId}/cancel", completed))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/customers/{customerId}/payments", CUSTOMER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.items[3].paymentId").value(completed.toString()))
                .andExpect(jsonPath("$.returnObject.items[3].status").value("CANCELED"));
    }

    @Test
    @DisplayName("마지막 페이지에는 남은 건수만 담기고 범위를 넘어선 페이지는 비어서 반환된다")
    void getCustomerPaymentsByPage() throws Exception {
        mockMvc.perform(get("/api/v1/customers/{customerId}/payments", CUSTOMER_ID)
                        .param("page", "0")
                        .param("size", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.items.length()").value(3))
                .andExpect(jsonPath("$.returnObject.items[0].paymentId").value(secondCompleted.toString()))
                .andExpect(jsonPath("$.returnObject.page").value(0))
                .andExpect(jsonPath("$.returnObject.size").value(3))
                .andExpect(jsonPath("$.returnObject.totalElements").value(4))
                .andExpect(jsonPath("$.returnObject.totalPages").value(2));

        mockMvc.perform(get("/api/v1/customers/{customerId}/payments", CUSTOMER_ID)
                        .param("page", "1")
                        .param("size", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.items.length()").value(1))
                .andExpect(jsonPath("$.returnObject.items[0].paymentId").value(completed.toString()))
                .andExpect(jsonPath("$.returnObject.page").value(1));

        mockMvc.perform(get("/api/v1/customers/{customerId}/payments", CUSTOMER_ID)
                        .param("page", "2")
                        .param("size", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.items").isEmpty())
                .andExpect(jsonPath("$.returnObject.totalElements").value(4));
    }

    @Test
    @DisplayName("size 1과 100은 그대로 받아들인다")
    void acceptSizeBoundaries() throws Exception {
        mockMvc.perform(get("/api/v1/customers/{customerId}/payments", CUSTOMER_ID).param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.items.length()").value(1))
                .andExpect(jsonPath("$.returnObject.totalPages").value(4));

        mockMvc.perform(get("/api/v1/admin/payments").param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.size").value(100))
                .andExpect(jsonPath("$.returnObject.totalPages").value(1));
    }

    @Test
    @DisplayName("범위를 벗어난 page와 size는 400 INVALID_REQUEST로 거부한다")
    void rejectPageAndSizeOutOfRange() throws Exception {
        mockMvc.perform(get("/api/v1/customers/{customerId}/payments", CUSTOMER_ID).param("size", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("""
                        {
                          "code": "INVALID_REQUEST",
                          "message": "요청 값이 올바르지 않습니다.",
                          "returnObject": null
                        }
                        """, true));

        mockMvc.perform(get("/api/v1/admin/payments").param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        mockMvc.perform(get("/api/v1/admin/payments").param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("존재하지 않는 고객의 이력 조회는 404 CUSTOMER_NOT_FOUND로 응답한다")
    void getPaymentsOfUnknownCustomer() throws Exception {
        mockMvc.perform(get("/api/v1/customers/{customerId}/payments", 999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
    }

    @Test
    @DisplayName("운영자 이력은 조건이 없으면 전체 결제를 생성 시각 내림차순으로 반환한다")
    void searchAllPayments() throws Exception {
        mockMvc.perform(get("/api/v1/admin/payments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.totalElements").value(5))
                .andExpect(jsonPath("$.returnObject.items[0].paymentId").value(secondCompleted.toString()))
                .andExpect(jsonPath("$.returnObject.items[1].paymentId").value(otherCustomer.toString()))
                .andExpect(jsonPath("$.returnObject.items[4].paymentId").value(completed.toString()));
    }

    @Test
    @DisplayName("운영자 이력은 요약에 오류 코드까지만 담고 오류 메시지는 담지 않는다")
    void adminPaymentsExposeErrorCodeOnly() throws Exception {
        mockMvc.perform(get("/api/v1/admin/payments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.items[0]", aMapWithSize(9)))
                .andExpect(jsonPath("$.returnObject.items[0]", hasKey("customerId")))
                .andExpect(jsonPath("$.returnObject.items[0]", hasKey("pgTransactionId")))
                .andExpect(jsonPath("$.returnObject.items[0]", hasKey("errorCode")))
                .andExpect(jsonPath("$.returnObject.items[0]", not(hasKey("errorMessage"))));
    }

    @Test
    @DisplayName("고객과 상태를 함께 지정하면 두 조건을 모두 만족하는 결제만 반환한다")
    void searchByCustomerAndStatus() throws Exception {
        mockMvc.perform(get("/api/v1/admin/payments")
                        .param("customerId", String.valueOf(CUSTOMER_ID))
                        .param("status", "FAILED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.totalElements").value(2))
                .andExpect(jsonPath("$.returnObject.items[0].paymentId").value(insufficient.toString()))
                .andExpect(jsonPath("$.returnObject.items[1].paymentId").value(rejected.toString()));
    }

    @Test
    @DisplayName("실패 사유로 좁히면 해당 사유의 결제만 반환한다")
    void searchByFailureReason() throws Exception {
        mockMvc.perform(get("/api/v1/admin/payments").param("failureReason", "EXTERNAL_REJECTED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.totalElements").value(1))
                .andExpect(jsonPath("$.returnObject.items[0].paymentId").value(rejected.toString()))
                .andExpect(jsonPath("$.returnObject.items[0].failureReason").value("EXTERNAL_REJECTED"));
    }

    @Test
    @DisplayName("운영자 검색은 결제가 없는 고객을 지정해도 빈 목록으로 응답한다")
    void searchByCustomerWithoutPayment() throws Exception {
        mockMvc.perform(get("/api/v1/admin/payments").param("customerId", "999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.returnObject.items").isEmpty())
                .andExpect(jsonPath("$.returnObject.totalElements").value(0))
                .andExpect(jsonPath("$.returnObject.totalPages").value(0));
    }

    @Test
    @DisplayName("기간을 지정하면 그 사이에 생성된 결제만 반환한다")
    void searchByPeriod() throws Exception {
        mockMvc.perform(get("/api/v1/admin/payments").param("to", boundary.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.totalElements").value(2))
                .andExpect(jsonPath("$.returnObject.items[0].paymentId").value(rejected.toString()))
                .andExpect(jsonPath("$.returnObject.items[1].paymentId").value(completed.toString()));

        mockMvc.perform(get("/api/v1/admin/payments").param("from", boundary.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.totalElements").value(3));
    }

    @Test
    @DisplayName("해석할 수 없는 상태 값으로 검색하면 400 INVALID_REQUEST로 거부한다")
    void searchByUnknownStatus() throws Exception {
        mockMvc.perform(get("/api/v1/admin/payments").param("status", "UNKNOWN"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("운영자 상세는 PG 처리 정보와 해당 결제의 지갑 내역만 반환한다")
    void getPaymentDetail() throws Exception {
        mockMvc.perform(post("/api/v1/payments/{paymentId}/cancel", completed))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/payments/{paymentId}", completed))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "code": "OK",
                          "returnObject": {
                            "paymentId": "%s",
                            "customerId": 1,
                            "amount": 10000,
                            "status": "CANCELED",
                            "failureReason": null,
                            "idempotencyKey": "history-001",
                            "errorCode": null,
                            "errorMessage": null,
                            "walletTransactions": [
                              {"type": "PAYMENT", "amount": 10000, "balanceBefore": 50000, "balanceAfter": 40000},
                              {"type": "REFUND", "amount": 10000, "balanceBefore": 35000, "balanceAfter": 45000}
                            ]
                          }
                        }
                        """.formatted(completed)))
                .andExpect(jsonPath("$.returnObject.walletTransactions.length()").value(2))
                .andExpect(jsonPath("$.returnObject.pgTransactionId").isNotEmpty())
                .andExpect(jsonPath("$.returnObject.pgRequestedAt").isNotEmpty());
    }

    @Test
    @DisplayName("지갑을 변경하지 않은 결제의 상세에는 충전 내역도 담기지 않는다")
    void getPaymentDetailWithoutWalletTransaction() throws Exception {
        mockMvc.perform(post("/api/v1/customers/{customerId}/wallet/top-ups", CUSTOMER_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 10000}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/payments/{paymentId}", insufficient))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.status").value("FAILED"))
                .andExpect(jsonPath("$.returnObject.failureReason").value("INSUFFICIENT_BALANCE"))
                .andExpect(jsonPath("$.returnObject.walletTransactions").isEmpty());
    }

    @Test
    @DisplayName("존재하지 않는 결제의 운영자 상세는 404 PAYMENT_NOT_FOUND로 응답한다")
    void getUnknownPaymentDetail() throws Exception {
        mockMvc.perform(get("/api/v1/admin/payments/{paymentId}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
    }
}
