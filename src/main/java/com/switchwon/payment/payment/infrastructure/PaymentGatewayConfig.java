package com.switchwon.payment.payment.infrastructure;

import com.switchwon.payment.payment.domain.ExternalPaymentGateway;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class PaymentGatewayConfig {

    @Bean
    public ExternalPaymentGateway externalPaymentGateway(PaymentGatewayProperties properties) {
        RestClient restClient = paymentGatewayRestClient(properties);
        return new RestClientExternalPaymentGateway(restClient);
    }

    private RestClient paymentGatewayRestClient(PaymentGatewayProperties properties) {
        ClientHttpRequestFactorySettings settings = ClientHttpRequestFactorySettings.defaults()
                .withConnectTimeout(properties.connectTimeout())
                .withReadTimeout(properties.readTimeout());
        ClientHttpRequestFactory requestFactory = ClientHttpRequestFactoryBuilder.detect().build(settings);
        return RestClient.builder()
                .baseUrl(properties.baseUrl())
                .requestFactory(requestFactory)
                .build();
    }
}
