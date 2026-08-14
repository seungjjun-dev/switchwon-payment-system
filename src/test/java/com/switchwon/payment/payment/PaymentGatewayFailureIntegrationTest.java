package com.switchwon.payment.payment;

import com.switchwon.payment.common.domain.Money;
import com.switchwon.payment.payment.domain.FailureReason;
import com.switchwon.payment.payment.domain.Payment;
import com.switchwon.payment.payment.domain.PaymentErrorCode;
import com.switchwon.payment.payment.domain.PaymentRepository;
import com.switchwon.payment.payment.domain.PaymentStatus;
import com.switchwon.payment.wallet.domain.Wallet;
import com.switchwon.payment.wallet.domain.WalletRepository;
import com.switchwon.payment.wallet.domain.WalletTransactionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "payment.pg.base-url=http://localhost:1",
        "payment.pg.connect-timeout=500ms"
})
@AutoConfigureMockMvc
@Sql({"/reset.sql", "/data.sql"})
class PaymentGatewayFailureIntegrationTest {

    private static final long CUSTOMER_ID = 1;
    private static final long WALLET_ID = 1;
    private static final long INITIAL_BALANCE = 50000;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private WalletTransactionRepository walletTransactionRepository;

    @Test
    @DisplayName("PG에 연결할 수 없으면 502로 응답하고 SYSTEM_ERROR로 확정하며 잔액은 그대로다")
    void connectionFailure() throws Exception {
        mockMvc.perform(post("/api/v1/payments")
                        .header("Idempotency-Key", "payment-request-001")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": 1,
                                  "amount": 10000
                                }
                                """))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("EXTERNAL_PAYMENT_ERROR"))
                .andExpect(jsonPath("$.returnObject").doesNotExist());

        List<Payment> payments = paymentRepository.findAll();
        assertThat(payments).hasSize(1);

        Payment stored = payments.get(0);
        assertThat(stored.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(stored.getFailureReason()).isEqualTo(FailureReason.SYSTEM_ERROR);
        assertThat(stored.getErrorCode()).isEqualTo(PaymentErrorCode.PG_REQUEST_FAILED);
        assertThat(stored.getErrorMessage()).startsWith("외부 PG 승인 요청을 처리하지 못했습니다.");

        Wallet wallet = walletRepository.findByCustomerId(CUSTOMER_ID).orElseThrow();
        assertThat(wallet.getBalance()).isEqualTo(Money.of(INITIAL_BALANCE));
        assertThat(walletTransactionRepository.findByWalletId(WALLET_ID)).isEmpty();
    }
}
