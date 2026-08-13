package com.switchwon.payment.wallet.presentation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class WalletControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("초기 데이터의 고객으로 지갑 잔액을 조회한다")
    void getWallet() throws Exception {
        mockMvc.perform(get("/api/v1/customers/{customerId}/wallet", 1))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                    {
                      "code": "OK",
                      "message": "정상적으로 처리되었습니다.",
                      "returnObject": {
                        "customerId": 1,
                        "balance": 50000,
                        "updatedAt": "2026-08-13T10:00:00+09:00"
                      }
                    }
                    """, true));
    }

    @Test
    @DisplayName("잔액이 0원인 지갑도 그대로 조회된다")
    void getEmptyWallet() throws Exception {
        mockMvc.perform(get("/api/v1/customers/{customerId}/wallet", 2))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "returnObject": {
                            "customerId": 2,
                            "balance": 0
                          }
                        }
                        """));
    }

    @Test
    @DisplayName("존재하지 않는 고객의 지갑 조회는 404 CUSTOMER_NOT_FOUND로 응답한다")
    void getWalletOfUnknownCustomer() throws Exception {
        mockMvc.perform(get("/api/v1/customers/{customerId}/wallet", 999))
                .andExpect(status().isNotFound())
                .andExpect(content().json("""
                        {
                          "code": "CUSTOMER_NOT_FOUND",
                          "message": "고객을 찾을 수 없습니다.",
                          "returnObject": null
                        }
                        """, true));
    }
}
