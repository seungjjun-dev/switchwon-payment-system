package com.switchwon.payment.payment.infrastructure;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.common.response.ErrorCode;
import com.switchwon.payment.payment.domain.AuthorizationStatus;
import com.switchwon.payment.payment.domain.CancellationStatus;
import com.switchwon.payment.payment.domain.ExternalPaymentException;
import com.switchwon.payment.payment.domain.ExternalPaymentGateway;
import com.switchwon.payment.payment.domain.PaymentAuthorization;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "mockpg.delay=400ms"
)
class RestClientExternalPaymentGatewayTest {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(1);
    private static final Duration READ_TIMEOUT = Duration.ofMillis(200);

    @LocalServerPort
    private int port;

    @Test
    @DisplayName("PG가 승인하면 APPROVED와 PG 거래 식별자를 반환한다")
    void authorizeApproved() {
        ExternalPaymentGateway gateway = gateway("http://localhost:" + port);

        PaymentAuthorization authorization = gateway.authorize(UUID.randomUUID(), Money.of(10000));

        assertThat(authorization.status()).isEqualTo(AuthorizationStatus.APPROVED);
        assertThat(authorization.pgTransactionId()).isNotBlank();
    }

    @Test
    @DisplayName("PG가 거절하면 예외 없이 REJECTED를 반환한다")
    void authorizeRejected() {
        ExternalPaymentGateway gateway = gateway("http://localhost:" + port);

        PaymentAuthorization authorization = gateway.authorize(UUID.randomUUID(), Money.of(10999));

        assertThat(authorization.status()).isEqualTo(AuthorizationStatus.REJECTED);
        assertThat(authorization.pgTransactionId()).isNotBlank();
    }

    @Test
    @DisplayName("PG 응답이 read timeout을 넘기면 EXTERNAL_PAYMENT_ERROR 예외로 변환한다")
    void authorizeTimeout() {
        ExternalPaymentGateway gateway = gateway("http://localhost:" + port);

        assertThatThrownBy(() -> gateway.authorize(UUID.randomUUID(), Money.of(10998)))
                .isInstanceOf(ExternalPaymentException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EXTERNAL_PAYMENT_ERROR);
    }

    @Test
    @DisplayName("PG 주소로 연결할 수 없으면 EXTERNAL_PAYMENT_ERROR 예외로 변환한다")
    void authorizeConnectionFailure() {
        ExternalPaymentGateway gateway = gateway("http://localhost:1");

        assertThatThrownBy(() -> gateway.authorize(UUID.randomUUID(), Money.of(10000)))
                .isInstanceOf(ExternalPaymentException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EXTERNAL_PAYMENT_ERROR);
    }

    @Test
    @DisplayName("PG 경로가 잘못되면 EXTERNAL_PAYMENT_ERROR 예외로 변환한다")
    void authorizeUnknownPath() {
        ExternalPaymentGateway gateway = gateway("http://localhost:" + port + "/unknown");

        assertThatThrownBy(() -> gateway.authorize(UUID.randomUUID(), Money.of(10000)))
                .isInstanceOf(ExternalPaymentException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EXTERNAL_PAYMENT_ERROR);
    }

    @Test
    @DisplayName("PG가 취소를 받아들이면 CANCELED를 반환한다")
    void cancelApproved() {
        ExternalPaymentGateway gateway = gateway("http://localhost:" + port);
        UUID paymentId = UUID.randomUUID();
        String pgTransactionId = gateway.authorize(paymentId, Money.of(10000)).pgTransactionId();

        CancellationStatus status = gateway.cancel(paymentId, pgTransactionId);

        assertThat(status).isEqualTo(CancellationStatus.CANCELED);
    }

    @Test
    @DisplayName("PG가 취소를 거절하면 예외 없이 REJECTED를 반환한다")
    void cancelRejected() {
        ExternalPaymentGateway gateway = gateway("http://localhost:" + port);
        UUID paymentId = UUID.randomUUID();
        String pgTransactionId = gateway.authorize(paymentId, Money.of(10997)).pgTransactionId();

        CancellationStatus status = gateway.cancel(paymentId, pgTransactionId);

        assertThat(status).isEqualTo(CancellationStatus.REJECTED);
    }

    private ExternalPaymentGateway gateway(String baseUrl) {
        PaymentGatewayProperties properties = new PaymentGatewayProperties(baseUrl, CONNECT_TIMEOUT, READ_TIMEOUT);
        return new PaymentGatewayConfig().externalPaymentGateway(properties);
    }
}
