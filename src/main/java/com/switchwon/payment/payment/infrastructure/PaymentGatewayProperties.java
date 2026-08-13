package com.switchwon.payment.payment.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "payment.pg")
public record PaymentGatewayProperties(String baseUrl, Duration connectTimeout, Duration readTimeout) {
}
