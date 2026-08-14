package com.switchwon.payment.mockpg;

import com.switchwon.payment.mockpg.dto.AuthorizationRequest;
import com.switchwon.payment.mockpg.dto.CancellationRequest;
import com.switchwon.payment.mockpg.dto.TransactionResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 외부 PG를 대신하는 모의 서버다. 우리 서비스가 아니라 상대편 시스템이므로 `/api/v1` 접두어와 공통 응답 형식을
 * 쓰지 않고, 거절도 오류가 아닌 정상 응답으로 돌려준다.
 */
@RestController
public class MockPgController {

    private final MockPgService mockPgService;

    public MockPgController(MockPgService mockPgService) {
        this.mockPgService = mockPgService;
    }

    @PostMapping("/payments/authorizations")
    public TransactionResponse authorize(@RequestBody AuthorizationRequest request) {
        MockPgTransaction transaction = mockPgService.authorize(request.merchantPaymentId(), request.amount());
        return TransactionResponse.from(transaction);
    }

    @PostMapping("/payments/{pgTransactionId}/cancellations")
    public TransactionResponse cancel(
            @PathVariable String pgTransactionId,
            @RequestBody CancellationRequest request
    ) {
        MockPgTransaction transaction = mockPgService.cancel(pgTransactionId, request.merchantPaymentId());
        return TransactionResponse.from(transaction);
    }
}
