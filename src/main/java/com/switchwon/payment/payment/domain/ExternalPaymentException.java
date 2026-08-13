package com.switchwon.payment.payment.domain;

import com.switchwon.payment.common.exception.BusinessException;
import com.switchwon.payment.common.response.ErrorCode;

public class ExternalPaymentException extends BusinessException {

    public ExternalPaymentException(Throwable cause) {
        super(ErrorCode.EXTERNAL_PAYMENT_ERROR, cause);
    }

    public ExternalPaymentException() {
        super(ErrorCode.EXTERNAL_PAYMENT_ERROR);
    }
}
