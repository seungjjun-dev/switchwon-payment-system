package com.switchwon.payment.wallet.presentation;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.wallet.domain.TransactionType;
import com.switchwon.payment.wallet.domain.WalletTransaction;
import com.switchwon.payment.wallet.domain.WalletTransactionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class WalletControllerTest {

    private static final long CUSTOMER_ID = 1;
    private static final long WALLET_ID = 1;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WalletTransactionRepository walletTransactionRepository;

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

    @Test
    @Transactional
    @DisplayName("지갑을 충전하면 충전 금액과 충전 후 잔액을 반환한다")
    void topUp() throws Exception {
        mockMvc.perform(topUpRequest(CUSTOMER_ID, "{\"amount\": 50000}"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "code": "OK",
                          "message": "정상적으로 처리되었습니다.",
                          "returnObject": {
                            "customerId": 1,
                            "amount": 50000,
                            "balance": 100000
                          }
                        }
                        """))
                .andExpect(jsonPath("$.returnObject.createdAt").isNotEmpty());
    }

    @Test
    @Transactional
    @DisplayName("충전한 뒤 조회하면 늘어난 잔액이 보인다")
    void balanceAfterTopUp() throws Exception {
        mockMvc.perform(topUpRequest(CUSTOMER_ID, "{\"amount\": 50000}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/customers/{customerId}/wallet", CUSTOMER_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.balance").value(100000));
    }

    @Test
    @Transactional
    @DisplayName("충전하면 변경 전후 잔액을 담은 거래 내역이 한 건 생성된다")
    void topUpRecordsTransaction() throws Exception {
        mockMvc.perform(topUpRequest(CUSTOMER_ID, "{\"amount\": 50000}"))
                .andExpect(status().isOk());

        List<WalletTransaction> transactions = walletTransactionRepository.findByWalletId(WALLET_ID);

        assertThat(transactions).hasSize(1);
        WalletTransaction transaction = transactions.get(0);
        assertThat(transaction.getType()).isEqualTo(TransactionType.TOP_UP);
        assertThat(transaction.getAmount()).isEqualTo(Money.of(50000));
        assertThat(transaction.getBalanceBefore()).isEqualTo(Money.of(50000));
        assertThat(transaction.getBalanceAfter()).isEqualTo(Money.of(100000));
        assertThat(transaction.getCreatedAt()).isNotNull();
    }

    @Test
    @Transactional
    @DisplayName("여러 번 충전하면 거래 내역이 이어서 쌓인다")
    void topUpTwice() throws Exception {
        mockMvc.perform(topUpRequest(CUSTOMER_ID, "{\"amount\": 30000}"))
                .andExpect(status().isOk());
        mockMvc.perform(topUpRequest(CUSTOMER_ID, "{\"amount\": 20000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.returnObject.balance").value(100000));

        List<WalletTransaction> transactions = walletTransactionRepository.findByWalletId(WALLET_ID);
        transactions.sort(Comparator.comparing(WalletTransaction::getId));

        assertThat(transactions).hasSize(2);
        assertThat(transactions.get(1).getBalanceBefore()).isEqualTo(transactions.get(0).getBalanceAfter());
    }

    @Test
    @DisplayName("0원 충전은 400 INVALID_REQUEST로 거부한다")
    void topUpZeroAmount() throws Exception {
        mockMvc.perform(topUpRequest(CUSTOMER_ID, "{\"amount\": 0}"))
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
    @DisplayName("음수 금액 충전은 400 INVALID_REQUEST로 거부한다")
    void topUpNegativeAmount() throws Exception {
        mockMvc.perform(topUpRequest(CUSTOMER_ID, "{\"amount\": -1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("금액을 담지 않은 충전 요청은 400 INVALID_REQUEST로 거부한다")
    void topUpWithoutAmount() throws Exception {
        mockMvc.perform(topUpRequest(CUSTOMER_ID, "{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("존재하지 않는 고객의 충전은 404 CUSTOMER_NOT_FOUND로 응답한다")
    void topUpForUnknownCustomer() throws Exception {
        mockMvc.perform(topUpRequest(999, "{\"amount\": 50000}"))
                .andExpect(status().isNotFound())
                .andExpect(content().json("""
                        {
                          "code": "CUSTOMER_NOT_FOUND",
                          "message": "고객을 찾을 수 없습니다.",
                          "returnObject": null
                        }
                        """, true));
    }

    private static MockHttpServletRequestBuilder topUpRequest(long customerId, String body) {
        return post("/api/v1/customers/{customerId}/wallet/top-ups", customerId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }
}
