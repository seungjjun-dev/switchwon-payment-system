package com.switchwon.payment.payment.infrastructure;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.payment.domain.AuthorizationStatus;
import com.switchwon.payment.payment.domain.CancellationStatus;
import com.switchwon.payment.payment.domain.ExternalPaymentException;
import com.switchwon.payment.payment.domain.ExternalPaymentGateway;
import com.switchwon.payment.payment.domain.PaymentAuthorization;
import com.switchwon.payment.payment.infrastructure.dto.PgAuthorizationRequest;
import com.switchwon.payment.payment.infrastructure.dto.PgCancellationRequest;
import com.switchwon.payment.payment.infrastructure.dto.PgTransactionResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

public class RestClientExternalPaymentGateway implements ExternalPaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(RestClientExternalPaymentGateway.class);

    private static final String AUTHORIZATION_PATH = "/payments/authorizations";
    private static final String CANCELLATION_PATH = "/payments/{pgTransactionId}/cancellations";

    private final RestClient restClient;

    public RestClientExternalPaymentGateway(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public PaymentAuthorization authorize(UUID paymentId, Money amount) {
        PgAuthorizationRequest request = new PgAuthorizationRequest(paymentId.toString(), amount.getAmount());
        PgTransactionResponse response;
        try {
            response = restClient.post()
                    .uri(AUTHORIZATION_PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(PgTransactionResponse.class);
        } catch (RestClientException e) {
            log.error("PG 승인 요청에 실패했습니다: paymentId={}", paymentId, e);
            throw new ExternalPaymentException(e);
        }
        return toAuthorization(paymentId, response);
    }

    @Override
    public CancellationStatus cancel(UUID paymentId, String pgTransactionId) {
        PgCancellationRequest request = new PgCancellationRequest(paymentId.toString());
        PgTransactionResponse response;
        try {
            response = restClient.post()
                    .uri(CANCELLATION_PATH, pgTransactionId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(PgTransactionResponse.class);
        } catch (RestClientException e) {
            log.error("PG 취소 요청에 실패했습니다: paymentId={}, pgTransactionId={}", paymentId, pgTransactionId, e);
            throw new ExternalPaymentException(e);
        }
        return toCancellationStatus(paymentId, response);
    }

    private PaymentAuthorization toAuthorization(UUID paymentId, PgTransactionResponse response) {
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

    /**
     * 취소 거절만 확정된 결과로 돌려준다. 응답이 비었거나 상태를 해석할 수 없으면 PG가 취소를 반영했는지 알 수 없으므로
     * 실패로 확정하지 않고 결과를 확인하지 못한 것으로 알린다.
     */
    private CancellationStatus toCancellationStatus(UUID paymentId, PgTransactionResponse response) {
        if (response == null) {
            log.error("PG 취소 응답이 비어 있습니다: paymentId={}", paymentId);
            throw new ExternalPaymentException();
        }
        if (CancellationStatus.CANCELED.name().equals(response.status())) {
            return CancellationStatus.CANCELED;
        }
        if (CancellationStatus.REJECTED.name().equals(response.status())) {
            return CancellationStatus.REJECTED;
        }
        log.error("PG 취소 응답의 상태를 해석할 수 없습니다: paymentId={}, status={}", paymentId, response.status());
        throw new ExternalPaymentException();
    }
}
