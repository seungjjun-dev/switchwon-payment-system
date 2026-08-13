package com.switchwon.payment.common.exception;

import com.switchwon.payment.common.response.ApiResponse;
import com.switchwon.payment.common.response.ErrorCode;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = GlobalExceptionHandlerTest.TestController.class)
@Import({GlobalExceptionHandler.class, GlobalExceptionHandlerTest.TestController.class})
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("성공 응답은 공통 형식으로 직렬화된다")
    void success() throws Exception {
        mockMvc.perform(post("/test/success"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {
                          "code": "OK",
                          "message": "정상적으로 처리되었습니다.",
                          "returnObject": {}
                        }
                        """, true));
    }

    @Test
    @DisplayName("BusinessException은 보유한 ErrorCode의 상태와 코드로 변환된다")
    void businessException() throws Exception {
        mockMvc.perform(post("/test/business"))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("""
                        {
                          "code": "INVALID_REQUEST",
                          "message": "요청 값이 올바르지 않습니다.",
                          "returnObject": null
                        }
                        """, true));
    }

    @Test
    @DisplayName("요청 본문 검증 실패는 400 INVALID_REQUEST로 변환된다")
    void invalidRequest() throws Exception {
        mockMvc.perform(post("/test/validated")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount": -1}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("""
                        {
                          "code": "INVALID_REQUEST",
                          "message": "요청 값이 올바르지 않습니다.",
                          "returnObject": null
                        }
                        """, true));
    }

    @Test
    @DisplayName("처리하지 못한 예외는 500 INTERNAL_SERVER_ERROR로 변환된다")
    void unexpectedException() throws Exception {
        mockMvc.perform(post("/test/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().json("""
                        {
                          "code": "INTERNAL_SERVER_ERROR",
                          "message": "요청을 처리하지 못했습니다.",
                          "returnObject": null
                        }
                        """, true));
    }

    @RestController
    @RequestMapping("/test")
    static class TestController {

        @PostMapping("/success")
        ApiResponse<Map<String, Object>> success() {
            return ApiResponse.success(Map.of());
        }

        @PostMapping("/business")
        ApiResponse<Void> business() {
            throw new BusinessException(ErrorCode.INVALID_REQUEST);
        }

        @PostMapping("/validated")
        ApiResponse<Void> validated(@Validated @RequestBody TestRequest request) {
            return ApiResponse.success(null);
        }

        @PostMapping("/unexpected")
        ApiResponse<Void> unexpected() {
            throw new IllegalStateException("의도한 예외");
        }
    }

    record TestRequest(@NotNull @Positive Long amount) {
    }
}
