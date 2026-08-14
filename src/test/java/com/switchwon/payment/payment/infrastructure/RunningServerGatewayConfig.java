package com.switchwon.payment.payment.infrastructure;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.payment.domain.CancellationStatus;
import com.switchwon.payment.payment.domain.ExternalPaymentGateway;
import com.switchwon.payment.payment.domain.PaymentAuthorization;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;

import java.util.UUID;

/**
 * 테스트가 띄운 서버의 포트는 빈을 만드는 시점에 아직 정해지지 않아 {@code payment.pg.base-url}로 주입할 수 없다.
 * 승인을 호출할 때 포트를 읽어 내장 mock PG로 실제 HTTP 요청을 보낸다.
 */
@TestConfiguration
public class RunningServerGatewayConfig {

    @Bean
    @Primary
    ExternalPaymentGateway runningServerGateway(Environment environment, PaymentGatewayProperties properties) {
        return new RunningServerGateway(environment, properties);
    }

    static class RunningServerGateway implements ExternalPaymentGateway {

        private final Environment environment;
        private final PaymentGatewayProperties properties;

        private volatile ExternalPaymentGateway delegate;

        RunningServerGateway(Environment environment, PaymentGatewayProperties properties) {
            this.environment = environment;
            this.properties = properties;
        }

        @Override
        public PaymentAuthorization authorize(UUID paymentId, Money amount) {
            return delegate().authorize(paymentId, amount);
        }

        @Override
        public CancellationStatus cancel(UUID paymentId, String pgTransactionId) {
            return delegate().cancel(paymentId, pgTransactionId);
        }

        private ExternalPaymentGateway delegate() {
            if (delegate == null) {
                String baseUrl = "http://localhost:" + environment.getRequiredProperty("local.server.port");
                PaymentGatewayProperties running = new PaymentGatewayProperties(
                        baseUrl, properties.connectTimeout(), properties.readTimeout());
                delegate = new PaymentGatewayConfig().externalPaymentGateway(running);
            }
            return delegate;
        }
    }
}
