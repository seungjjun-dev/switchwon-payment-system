package com.switchwon.payment.common.response;

public record ApiResponse<T>(String code, String message, T returnObject) {

    private static final String SUCCESS_CODE = "OK";
    private static final String SUCCESS_MESSAGE = "정상적으로 처리되었습니다.";

    public static <T> ApiResponse<T> success(T returnObject) {
        return new ApiResponse<>(SUCCESS_CODE, SUCCESS_MESSAGE, returnObject);
    }

    public static <T> ApiResponse<T> error(ErrorCode errorCode) {
        return new ApiResponse<>(errorCode.getCode(), errorCode.getMessage(), null);
    }
}
