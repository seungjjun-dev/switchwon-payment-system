package com.switchwon.payment.mockpg;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class MockPgControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("승인 요청은 PG 거래 식별자와 함께 APPROVED를 반환한다")
    void authorize() throws Exception {
        String merchantPaymentId = UUID.randomUUID().toString();

        mockMvc.perform(authorizationRequest(merchantPaymentId, 10000))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "merchantPaymentId": "%s",
                          "status": "APPROVED",
                          "amount": 10000
                        }
                        """.formatted(merchantPaymentId)))
                .andExpect(jsonPath("$.pgTransactionId").isNotEmpty());
    }

    @Test
    @DisplayName("끝 세 자리가 999인 금액은 REJECTED를 반환한다")
    void authorizeRejected() throws Exception {
        String merchantPaymentId = UUID.randomUUID().toString();

        mockMvc.perform(authorizationRequest(merchantPaymentId, 10999))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.pgTransactionId").isNotEmpty());
    }

    @Test
    @DisplayName("같은 결제 식별자로 승인을 다시 요청하면 같은 거래 식별자를 반환한다")
    void authorizeTwice() throws Exception {
        String merchantPaymentId = UUID.randomUUID().toString();

        String first = authorizeAndGetPgTransactionId(merchantPaymentId, 10000);
        String second = authorizeAndGetPgTransactionId(merchantPaymentId, 10000);

        assertThat(second).isEqualTo(first);
    }

    @Test
    @DisplayName("서로 다른 결제는 서로 다른 거래 식별자를 받는다")
    void authorizeDifferentPayments() throws Exception {
        String first = authorizeAndGetPgTransactionId(UUID.randomUUID().toString(), 10000);
        String second = authorizeAndGetPgTransactionId(UUID.randomUUID().toString(), 10000);

        assertThat(second).isNotEqualTo(first);
    }

    @Test
    @DisplayName("승인한 거래의 취소 요청은 CANCELED를 반환한다")
    void cancel() throws Exception {
        String merchantPaymentId = UUID.randomUUID().toString();
        String pgTransactionId = authorizeAndGetPgTransactionId(merchantPaymentId, 10000);

        mockMvc.perform(cancellationRequest(pgTransactionId, merchantPaymentId))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "merchantPaymentId": "%s",
                          "pgTransactionId": "%s",
                          "status": "CANCELED",
                          "amount": 10000
                        }
                        """.formatted(merchantPaymentId, pgTransactionId)));
    }

    @Test
    @DisplayName("끝 세 자리가 997인 금액의 거래는 승인하지만 취소는 거절한다")
    void cancelRejected() throws Exception {
        String merchantPaymentId = UUID.randomUUID().toString();
        String pgTransactionId = authorizeAndGetPgTransactionId(merchantPaymentId, 10997);

        mockMvc.perform(cancellationRequest(pgTransactionId, merchantPaymentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    @DisplayName("알 수 없는 거래 식별자의 취소 요청은 REJECTED를 반환한다")
    void cancelUnknownTransaction() throws Exception {
        String merchantPaymentId = UUID.randomUUID().toString();

        mockMvc.perform(cancellationRequest("pg-20260813-9999", merchantPaymentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    @DisplayName("같은 거래의 취소를 다시 요청해도 CANCELED를 반환한다")
    void cancelTwice() throws Exception {
        String merchantPaymentId = UUID.randomUUID().toString();
        String pgTransactionId = authorizeAndGetPgTransactionId(merchantPaymentId, 10000);

        mockMvc.perform(cancellationRequest(pgTransactionId, merchantPaymentId));

        mockMvc.perform(cancellationRequest(pgTransactionId, merchantPaymentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"));
    }

    private String authorizeAndGetPgTransactionId(String merchantPaymentId, long amount) throws Exception {
        String body = mockMvc.perform(authorizationRequest(merchantPaymentId, amount))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode response = objectMapper.readTree(body);
        return response.get("pgTransactionId").asText();
    }

    private static MockHttpServletRequestBuilder authorizationRequest(String merchantPaymentId, long amount) {
        return post("/payments/authorizations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"merchantPaymentId\": \"%s\", \"amount\": %d}".formatted(merchantPaymentId, amount));
    }

    private static MockHttpServletRequestBuilder cancellationRequest(String pgTransactionId, String merchantPaymentId) {
        return post("/payments/{pgTransactionId}/cancellations", pgTransactionId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"merchantPaymentId\": \"%s\"}".formatted(merchantPaymentId));
    }
}
