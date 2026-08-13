package com.switchwon.payment.payment.infrastructure;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.payment.domain.AuthorizationStatus;
import com.switchwon.payment.payment.domain.ExternalPaymentException;
import com.switchwon.payment.payment.domain.ExternalPaymentGateway;
import com.switchwon.payment.payment.domain.PaymentAuthorization;
import com.switchwon.payment.payment.infrastructure.dto.PgAuthorizationRequest;
import com.switchwon.payment.payment.infrastructure.dto.PgAuthorizationResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

public class RestClientExternalPaymentGateway implements ExternalPaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(RestClientExternalPaymentGateway.class);

    private static final String AUTHORIZATION_PATH = "/payments/authorizations";

    private final RestClient restClient;

    public RestClientExternalPaymentGateway(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public PaymentAuthorization authorize(UUID paymentId, Money amount) {
        PgAuthorizationRequest request = new PgAuthorizationRequest(paymentId.toString(), amount.getAmount());
        PgAuthorizationResponse response;
        try {
            response = restClient.post()
                    .uri(AUTHORIZATION_PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(PgAuthorizationResponse.class);
        } catch (RestClientException e) {
            log.error("PG 승인 요청에 실패했습니다: paymentId={}", paymentId, e);
            throw new ExternalPaymentException(e);
        }
        return toAuthorization(paymentId, response);
    }

    private PaymentAuthorization toAuthorization(UUID paymentId, PgAuthorizationResponse response) {
        if (response == null) {
            log.error("PG 승인 응답이 비어 있습니다: paymentId={}", paymentId);
            throw new ExternalPaymentException();
        }
        AuthorizationStatus status = toStatus(paymentId, response.status());
        return new PaymentAuthorization(status, response.pgTransactionId());
    }

    private AuthorizationStatus toStatus(UUID paymentId, String status) {
        if (AuthorizationStatus.APPROVED.name().equals(status)) {
            return AuthorizationStatus.APPROVED;
        }
        if (AuthorizationStatus.REJECTED.name().equals(status)) {
            return AuthorizationStatus.REJECTED;
        }
        log.error("PG 승인 응답의 상태를 해석할 수 없습니다: paymentId={}, status={}", paymentId, status);
        throw new ExternalPaymentException();
    }
}
