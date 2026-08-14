package com.switchwon.payment.payment.domain;

public enum PaymentErrorCode {

    PG_REQUEST_FAILED("외부 PG 승인 요청을 처리하지 못했습니다."),
    SETTLEMENT_FAILED("지갑 차감과 결제 확정에 실패했습니다."),
    CANCEL_REJECTED("외부 PG가 결제 취소를 거절했습니다.");

    private final String description;

    PaymentErrorCode(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
