package com.switchwon.payment.wallet.domain;

import com.switchwon.payment.common.domain.Money;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;

/**
 * 지갑은 초기 데이터로만 만들어져 자바 코드에 생성 경로가 없다. 도메인과 같은 패키지에 두어 다른 패키지의 테스트도
 * 지갑을 준비할 수 있게 한다.
 */
public final class WalletFixture {

    public static final long WALLET_ID = 1;
    public static final long CUSTOMER_ID = 1;

    private WalletFixture() {
    }

    public static Wallet wallet(long balance) {
        Wallet wallet = new Wallet();
        ReflectionTestUtils.setField(wallet, "id", WALLET_ID);
        ReflectionTestUtils.setField(wallet, "customerId", CUSTOMER_ID);
        ReflectionTestUtils.setField(wallet, "balance", balance == 0 ? Money.zero() : Money.of(balance));
        ReflectionTestUtils.setField(wallet, "updatedAt", OffsetDateTime.parse("2026-08-13T10:00:00+09:00"));
        return wallet;
    }
}
