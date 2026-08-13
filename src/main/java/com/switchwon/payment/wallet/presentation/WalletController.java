package com.switchwon.payment.wallet.presentation;

import com.switchwon.payment.common.response.ApiResponse;
import com.switchwon.payment.wallet.application.WalletService;
import com.switchwon.payment.wallet.presentation.dto.WalletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
        return ApiResponse.success(WalletResponse.from(walletService.getByCustomerId(customerId)));
    }
}
