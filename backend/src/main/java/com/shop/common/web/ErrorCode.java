package com.shop.common.web;

/** API 오류 응답의 code 값. */
public enum ErrorCode {
    ROW_VERSION_CONFLICT,   // 409: 행 버전 충돌
    DUPLICATE,              // 409: UK 중복
    CONSTRAINT_VIOLATION,   // 422: CHECK·FK 등 DB 제약 위반 (앱 검사가 놓친 것)
    INVALID_REQUEST,        // 400: 요청 값 검증 실패
    NOT_FOUND,              // 404
    INTERNAL_ERROR          // 500
}
