package com.shop.common.web;

import org.springframework.http.HttpStatus;

/** API 오류 응답의 code 값과 HTTP 상태. */
public enum ErrorCode {
    ROW_VERSION_CONFLICT(HttpStatus.CONFLICT),          // 행 버전 충돌
    DUPLICATE(HttpStatus.CONFLICT),                     // UK 중복
    CONSTRAINT_VIOLATION(HttpStatus.UNPROCESSABLE_CONTENT), // CHECK·FK 등 DB 제약 위반 (앱 검사가 놓친 것)
    INVALID_REQUEST(HttpStatus.BAD_REQUEST),            // 요청 값 검증 실패
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED),              // 토큰 없음·만료·서명 오류
    FORBIDDEN(HttpStatus.FORBIDDEN),                    // 다른 경로의 토큰(회원 토큰으로 관리자 경로 등)
    NOT_FOUND(HttpStatus.NOT_FOUND),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR),
    SALES_CHANNEL_REQUIRED(HttpStatus.BAD_REQUEST),     // 판매 채널 헤더 X-Sales-Channel 없음·잘못된 값 (IM-36 A)

    // 회원 인증
    IDENTITY_VERIFICATION_INVALID(HttpStatus.BAD_REQUEST), // 본인인증 결과가 없음·만료·이미 씀·목적 다름 (C-107, C-108, C-183)
    IDENTITY_VERIFICATION_FAILED(HttpStatus.BAD_REQUEST),  // 업체 결과가 실패·취소
    UNDER_14(HttpStatus.UNPROCESSABLE_CONTENT),            // 만 14세 미만 가입 거부 (13-A)
    ALREADY_MEMBER(HttpStatus.CONFLICT),                   // 같은 CI의 회원이 있음 (4-1)
    EMAIL_IN_USE(HttpStatus.CONFLICT),                     // 같은 이메일 회원이 있음
    REQUIRED_CONSENT_MISSING(HttpStatus.BAD_REQUEST),      // 필수 동의 없음
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED),                 // 이메일·비밀번호가 맞지 않음 (어느 쪽인지 알리지 않음)
    LOGIN_LOCKED(HttpStatus.LOCKED),                       // 연속 실패로 잠김, 본인인증으로 해제 (8-1, 30-3)
    MEMBER_NOT_ACTIVE(HttpStatus.FORBIDDEN),               // 휴면·정지·탈퇴 회원
    REFRESH_TOKEN_INVALID(HttpStatus.UNAUTHORIZED),        // 리프레시 토큰 없음·만료·폐기·재사용
    REFRESH_RETRY(HttpStatus.CONFLICT),                    // 동시 재발급, 잠시 뒤 다시 (C-111 B)
    NO_DEFAULT_GRADE(HttpStatus.INTERNAL_SERVER_ERROR),    // 적용 중인 기본 등급 행이 없음 (등급 시드 확인)

    // 상품
    PRODUCT_NOT_FOUND(HttpStatus.NOT_FOUND),               // 없는 품번이거나 고객에게 보이지 않는 상품 (IM-33 A, PC-304 A)
    INVALID_CURSOR(HttpStatus.BAD_REQUEST),                // 목록 커서가 잘못됐거나 정렬과 맞지 않음 (IM-35 B)

    // 재고
    OUT_OF_STOCK(HttpStatus.CONFLICT),                     // 일반 주문 가능 수량 부족 (5-1 B, 4-12 A)
    COMMITMENT_MISMATCH(HttpStatus.CONFLICT),              // 주문 상품에 다른 확보가 이미 있거나 상태가 맞지 않음 (IM-40 A)
    COMMITMENT_NOT_FOUND(HttpStatus.CONFLICT),             // 진행 중 확보가 없음
    COMMITMENT_CHANGED(HttpStatus.CONFLICT);               // 확보 행이 읽은 뒤 다른 처리에서 바뀜 (IC-158 A, 다시 읽고 판단)

    private final HttpStatus status;

    ErrorCode(HttpStatus status) {
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
