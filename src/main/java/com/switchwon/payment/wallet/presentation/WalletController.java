package com.switchwon.payment.wallet.presentation;

import com.switchwon.payment.common.response.ApiResponse;
import com.switchwon.payment.wallet.application.WalletService;
import com.switchwon.payment.wallet.domain.Wallet;
import com.switchwon.payment.wallet.domain.WalletTransaction;
import com.switchwon.payment.wallet.presentation.dto.TopUpRequest;
import com.switchwon.payment.wallet.presentation.dto.TopUpResponse;
import com.switchwon.payment.wallet.presentation.dto.WalletResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class WalletController {

    private final WalletService walletService;

    public WalletController(WalletService walletService) {
        this.walletService = walletService;
    }

    @GetMapping("/customers/{customerId}/wallet")
    public ApiResponse<WalletResponse> getWallet(@PathVariable Long customerId) {
        Wallet wallet = walletService.getByCustomerId(customerId);
        return ApiResponse.success(WalletResponse.from(wallet));
    }

    @PostMapping("/customers/{customerId}/wallet/top-ups")
    public ApiResponse<TopUpResponse> topUp(@PathVariable Long customerId, @Valid @RequestBody TopUpRequest request) {
        WalletTransaction transaction = walletService.topUp(customerId, request.amount());
        return ApiResponse.success(TopUpResponse.from(customerId, transaction));
    }
}
