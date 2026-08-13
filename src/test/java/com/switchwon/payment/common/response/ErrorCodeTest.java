package com.switchwon.payment.common.response;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.logging.LogLevel;

import static org.assertj.core.api.Assertions.assertThat;

class ErrorCodeTest {

    @Test
    @DisplayName("서버 책임인 5xx 오류만 error 레벨로 기록한다")
    void logLevel() {
        assertThat(ErrorCode.values()).allSatisfy(errorCode ->
                assertThat(errorCode.getLogLevel() == LogLevel.ERROR)
                        .as("%s의 로그 레벨", errorCode)
                        .isEqualTo(errorCode.getStatus().is5xxServerError()));
    }

    @Test
    @DisplayName("응답 코드는 enum 이름을 그대로 사용한다")
    void code() {
        assertThat(ErrorCode.values()).allSatisfy(errorCode -> {
            assertThat(errorCode.getCode()).isEqualTo(errorCode.name());
            assertThat(errorCode.getMessage()).isNotBlank();
        });
    }
}
