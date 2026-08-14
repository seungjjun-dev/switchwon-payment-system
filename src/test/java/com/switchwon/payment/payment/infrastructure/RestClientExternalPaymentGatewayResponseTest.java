package com.switchwon.payment.payment.infrastructure;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.payment.domain.CancellationStatus;
import com.switchwon.payment.payment.domain.ExternalPaymentException;
import com.switchwon.payment.payment.domain.ExternalPaymentGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class RestClientExternalPaymentGatewayResponseTest {

    private static final String BASE_URL = "http://pg.test";
    private static final String PG_TRANSACTION_ID = "pg-20260813-0001";

    private MockRestServiceServer server;
    private ExternalPaymentGateway gateway;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        gateway = new RestClientExternalPaymentGateway(builder.build());
    }

    @Test
    @DisplayName("승인 응답이 비어 있으면 EXTERNAL_PAYMENT_ERROR 예외로 변환한다")
    void authorizeWithEmptyBody() {
        server.expect(requestTo(BASE_URL + "/payments/authorizations"))
                .andRespond(withSuccess());

        assertThatThrownBy(() -> gateway.authorize(UUID.randomUUID(), Money.of(10000)))
                .isInstanceOf(ExternalPaymentException.class);
    }

    @Test
    @DisplayName("승인 응답의 상태를 해석할 수 없으면 EXTERNAL_PAYMENT_ERROR 예외로 변환한다")
    void authorizeWithUnknownStatus() {
        server.expect(requestTo(BASE_URL + "/payments/authorizations"))
                .andRespond(withSuccess(transaction("UNDER_REVIEW"), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> gateway.authorize(UUID.randomUUID(), Money.of(10000)))
                .isInstanceOf(ExternalPaymentException.class);
    }

    @Test
    @DisplayName("취소 요청은 거래 식별자 경로에 내부 결제 식별자를 담아 보낸다")
    void cancelSendsMerchantPaymentId() {
        UUID paymentId = UUID.randomUUID();
        server.expect(requestTo(BASE_URL + "/payments/" + PG_TRANSACTION_ID + "/cancellations"))
                .andExpect(jsonPath("$.merchantPaymentId").value(paymentId.toString()))
                .andRespond(withSuccess(transaction("CANCELED"), MediaType.APPLICATION_JSON));

        CancellationStatus status = gateway.cancel(paymentId, PG_TRANSACTION_ID);

        assertThat(status).isEqualTo(CancellationStatus.CANCELED);
        server.verify();
    }

    @Test
    @DisplayName("취소 응답이 비어 있으면 취소 결과를 확인하지 못한 것으로 알린다")
    void cancelWithEmptyBody() {
        server.expect(requestTo(BASE_URL + "/payments/" + PG_TRANSACTION_ID + "/cancellations"))
                .andRespond(withSuccess());

        assertThatThrownBy(() -> gateway.cancel(UUID.randomUUID(), PG_TRANSACTION_ID))
                .isInstanceOf(ExternalPaymentException.class);
    }

    @Test
    @DisplayName("취소 응답의 상태를 해석할 수 없으면 취소 결과를 확인하지 못한 것으로 알린다")
    void cancelWithUnknownStatus() {
        server.expect(requestTo(BASE_URL + "/payments/" + PG_TRANSACTION_ID + "/cancellations"))
                .andRespond(withSuccess(transaction("APPROVED"), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> gateway.cancel(UUID.randomUUID(), PG_TRANSACTION_ID))
                .isInstanceOf(ExternalPaymentException.class);
    }

    /**
     * PG가 오류 상태를 돌려주면 취소를 반영했는지 알 수 없으므로 실패로 확정하지 않는다.
     */
    @Test
    @DisplayName("취소 응답이 오류 상태면 취소 결과를 확인하지 못한 것으로 알린다")
    void cancelWithServerError() {
        server.expect(requestTo(BASE_URL + "/payments/" + PG_TRANSACTION_ID + "/cancellations"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThatThrownBy(() -> gateway.cancel(UUID.randomUUID(), PG_TRANSACTION_ID))
                .isInstanceOf(ExternalPaymentException.class);
    }

    private static String transaction(String status) {
        return """
                {
                  "merchantPaymentId": "%s",
                  "pgTransactionId": "%s",
                  "status": "%s",
                  "amount": 10000
                }
                """.formatted(UUID.randomUUID(), PG_TRANSACTION_ID, status);
    }
}
