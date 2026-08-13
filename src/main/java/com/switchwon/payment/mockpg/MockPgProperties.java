package com.switchwon.payment.mockpg;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "mockpg")
public record MockPgProperties(Duration delay) {
}
