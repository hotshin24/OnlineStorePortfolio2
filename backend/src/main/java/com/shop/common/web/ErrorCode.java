package com.shop.common.web;

import org.springframework.http.HttpStatus;

/** API 오류 응답의 code 값과 HTTP 상태. */
public enum ErrorCode {
    TASTE_NOT_OPEN(HttpStatus.CONFLICT),                   // 개인화를 켤 때 보일 글이 아직 없음 (3차, C-407 A)
    TASTE_TERMS_CHANGED(HttpStatus.CONFLICT),              // 화면이 보여 준 글이 지금 것과 다름 (3차, C-407 A)
    STOCK_MONTH_CLOSED(HttpStatus.CONFLICT),               // 마감한 달의 날짜로 재고 원장을 넣으려 함 (2차, IC-250 A)
    STOCK_CLOSING_NOT_ALLOWED(HttpStatus.CONFLICT),        // 월 마감 상태를 바꿀 수 없음. problems 칸에 까닭 (2차, 8-2 C)
    POINT_USE_DISABLED(HttpStatus.CONFLICT),        // 적립금 쓰기가 꺼져 있음 (shop.order.point-use-enabled)
    POINT_USE_LIMIT(HttpStatus.BAD_REQUEST),        // 상품 금액보다 많이 쓰려 함. maxPointAmt
    POINT_NOT_ENOUGH(HttpStatus.CONFLICT),          // 쓸 수 있는 적립금이 모자람. availableAmt (2차 적립금)
    POINT_IN_USE(HttpStatus.CONFLICT),              // 결제가 끝나지 않은 주문이 적립금을 쓰고 있어 계정을 합칠 수 없음
    POINT_REQUEST_KEY_REUSED(HttpStatus.CONFLICT),  // 같은 요청 번호로 다른 금액
    POINT_APPROVAL_REQUIRED(HttpStatus.CONFLICT),   // 관리자 지급에 다른 관리자의 승인이 필요함 (PYC-230 A)
    DEPOSIT_NOT_ENOUGH(HttpStatus.CONFLICT),        // 쓸 수 있는 예치금이 모자람. availableAmt (2차 예치금)
    DEPOSIT_REQUEST_KEY_REUSED(HttpStatus.CONFLICT), // 같은 요청 번호로 다른 금액
    DEPOSIT_APPROVAL_REQUIRED(HttpStatus.CONFLICT), // 예치금 조정은 언제나 다른 관리자의 승인이 필요함 (AD-60 수정 A)

    ROW_VERSION_CONFLICT(HttpStatus.CONFLICT),          // 행 버전 충돌
    LOCK_CONFLICT_RETRY(HttpStatus.CONFLICT),           // 교착·잠금 대기 초과가 다시 시도 뒤에도 남음. 같은 요청(요청 키)으로 다시 보내면 안전 (구현 IM-974 A)
    DUPLICATE(HttpStatus.CONFLICT),                     // UK 중복
    CONSTRAINT_VIOLATION(HttpStatus.UNPROCESSABLE_CONTENT), // CHECK·FK 등 DB 제약 위반 (앱 검사가 놓친 것)
    INVALID_REQUEST(HttpStatus.BAD_REQUEST),            // 요청 값 검증 실패
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED),              // 토큰 없음·만료·서명 오류
    FORBIDDEN(HttpStatus.FORBIDDEN),                    // 다른 경로의 토큰(회원 토큰으로 관리자 경로 등)
    NOT_FOUND(HttpStatus.NOT_FOUND),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED),  // 있는 주소지만 그 HTTP 메서드는 받지 않음
    CONTENT_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE),    // 올린 파일이나 본문이 한도를 넘음 (STB-88)
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE), // 이 주소가 받지 않는 본문 형식 (STB-88)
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
    MEMBER_NOT_ACTIVE(HttpStatus.FORBIDDEN),
    DELIVERY_ADDRESS_NOT_FOUND(HttpStatus.NOT_FOUND),       // 없는 배송지이거나 다른 회원의 배송지 (구현 IM-955 A)
    DELIVERY_ADDRESS_LIMIT_EXCEEDED(HttpStatus.CONFLICT),   // 회원당 배송지 최대 개수를 넘음 (C-64, 구현 IM-955 A)               // 휴면·정지·탈퇴 회원
    CONSENT_CHANGED(HttpStatus.CONFLICT),                  // 화면에서 본 뒤 동의가 다른 곳에서 바뀜 (구현 IM-536 A)
    CONSENT_ITEM_INVALID(HttpStatus.BAD_REQUEST),          // 마이페이지에서 바꿀 수 없는 동의 항목·중복 (구현 IM-535 C)
    REFRESH_TOKEN_INVALID(HttpStatus.UNAUTHORIZED),        // 리프레시 토큰 없음·만료·폐기·재사용
    REFRESH_RETRY(HttpStatus.CONFLICT),                    // 동시 재발급, 잠시 뒤 다시 (C-111 B)
    NO_DEFAULT_GRADE(HttpStatus.INTERNAL_SERVER_ERROR),    // 적용 중인 기본 등급 행이 없음 (등급 시드 확인)

    // 회원 탈퇴·내 정보 (구현 IM-237 A~IM-246 A)
    MEMBER_WITHDRAWAL_PENDING(HttpStatus.FORBIDDEN),       // 탈퇴 유예 중: 탈퇴 상태 조회·철회·내 정보 조회만 (39-3, C-184, IM-240 A)
    WITHDRAWAL_NOT_ALLOWED(HttpStatus.CONFLICT),           // 정상 회원이 아니라 탈퇴를 신청할 수 없음 (휴면은 해제 뒤, 27-3)
    WITHDRAWAL_NOT_REVOCABLE(HttpStatus.CONFLICT),         // 유예가 아니거나 확정 예정 시각이 지나 철회할 수 없음 (C-146)
    WITHDRAWAL_REASON_INVALID(HttpStatus.BAD_REQUEST),     // 없는 탈퇴 사유이거나 기타인데 내용이 없음 (C-132, C-153)
    PASSWORD_MISMATCH(HttpStatus.BAD_REQUEST),             // 지금 비밀번호가 맞지 않음
    PASSWORD_REUSED(HttpStatus.BAD_REQUEST),               // 지금·직전 비밀번호와 같음 (6-2)
    NICKNAME_IN_USE(HttpStatus.CONFLICT),                  // 다른 회원이 쓰는 닉네임 (37-2)
    EMAIL_CHANGE_CODE_INVALID(HttpStatus.BAD_REQUEST),     // 이메일 변경 인증번호가 맞지 않음
    EMAIL_CHANGE_CODE_EXPIRED(HttpStatus.BAD_REQUEST),     // 이메일 변경 인증번호가 없음·만료·시도 초과

    // 회원 계정 찾기·재설정·본인 정보 (구현 IM-366 A~IM-380 A)
    PASSWORD_RULE_VIOLATION(HttpStatus.BAD_REQUEST),       // 비밀번호 작성 규칙 위반: 8자·2종류·이메일과 다름 (C-294 A)
    PASSWORD_RESET_TOKEN_INVALID(HttpStatus.BAD_REQUEST),  // 재설정 링크가 없음·만료·이미 씀 (C-295 A)
    IDENTITY_MISMATCH(HttpStatus.CONFLICT),                // 본인 정보 갱신의 인증 CI가 회원 CI와 다름 (C-14)
    IDENTITY_REVERIFICATION_REQUIRED(HttpStatus.FORBIDDEN), // 휴대폰 재할당으로 본인인증이 필요함 (C-15, 구현 IM-379 B)

    // 상품
    PRODUCT_NOT_FOUND(HttpStatus.NOT_FOUND),               // 없는 품번이거나 고객에게 보이지 않는 상품 (IM-33 A, PC-304 A)
    BAG_SKU_LIMIT_EXCEEDED(HttpStatus.BAD_REQUEST),       // 장바구니 줄 조회 SKU가 50개 초과 (구현 IM-388 A, OC-369 A)
    INVALID_CURSOR(HttpStatus.BAD_REQUEST),                // 목록 커서가 잘못됐거나 정렬과 맞지 않음 (IM-35 B)
    SEARCH_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS),   // 접속 주소마다 1분에 찾는 횟수
    SEARCH_PREVIEW_OFF(HttpStatus.NOT_FOUND),              // 적는 동안 보이기를 꺼 둠. 화면은 엔터로 찾는다

    // 재고
    OUT_OF_STOCK(HttpStatus.CONFLICT),                     // 일반 주문 가능 수량 부족 (5-1 B, 4-12 A)
    COMMITMENT_MISMATCH(HttpStatus.CONFLICT),              // 주문 상품에 다른 확보가 이미 있거나 상태가 맞지 않음 (IM-40 A)
    COMMITMENT_NOT_FOUND(HttpStatus.CONFLICT),             // 진행 중 확보가 없음
    COMMITMENT_CHANGED(HttpStatus.CONFLICT),               // 확보 행이 읽은 뒤 다른 처리에서 바뀜 (IC-158 A, 다시 읽고 판단)

    // 주문
    ORDER_REQUEST_KEY_REQUIRED(HttpStatus.BAD_REQUEST),    // 주문 요청 중복 방지 키 헤더 Idempotency-Key 없음·잘못된 값 (IM-51 A)
    ORDER_REQUEST_KEY_REUSED(HttpStatus.CONFLICT),         // 같은 요청 키에 다른 내용 (OC-66 B)
    ORDER_AMOUNT_CHANGED(HttpStatus.CONFLICT),             // 화면의 예상 결제 금액과 서버 계산이 다름, 속성 paymentAmt (IM-50 A)
    ORDER_AMOUNT_BELOW_MIN(HttpStatus.BAD_REQUEST),        // 결제 금액이 최소 결제 금액보다 작음, 속성 paymentAmt·minPaymentAmt (3-8 C, IM-854 B)
    DELIVERY_AREA_NOT_SUPPORTED(HttpStatus.CONFLICT),      // 제주·도서산간이라 배송하지 않음, 속성 remoteAreaCd (1차-9 B, IM-993)
    DELIVERY_AREA_UNVERIFIED(HttpStatus.CONFLICT),         // 배송 가능 여부와 배송비를 확인하고 있는 지역 (대기-57 A)
    DELIVERY_AREA_CHECK_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),  // 배송 제한 지역 목록을 읽을 수 없어 받지 않음 (IM-993)
    PRODUCT_NOT_ORDERABLE(HttpStatus.CONFLICT),            // 공개·판매 상태·기간·가격·고시 버전 조건을 못 맞춤 (OC-327 A, OC-303 A, OC-328 A)
    PREORDER_NOT_SUPPORTED(HttpStatus.CONFLICT),           // 예약 판매 상품은 아직 받지 않음 (IM-46 A)
    PURCHASE_LIMIT_EXCEEDED(HttpStatus.CONFLICT),          // 1회·1일·1인 누적 구매 한도 초과 (8-1 A, OC-333 A)
    PURCHASE_NOT_ALLOWED(HttpStatus.FORBIDDEN),            // 구매 대상(임직원 전용, 최소 등급) 밖 (상품 결정 30 B)
    MINOR_ORDER_NOT_ALLOWED(HttpStatus.FORBIDDEN),         // 만 19세 미만 회원 주문은 1차에서 받지 않음 (1차-7 A)
    SIZE_CHECK_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS), // 사이즈 비교를 짧은 때에 너무 많이 부름 (치수-한계 B)
    ORDER_LOOKUP_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS), // 로그인 없는 주문 조회를 여러 번 틀림 (구현 IM-954 A)
    ORDER_NOT_FOUND(HttpStatus.NOT_FOUND),                 // 없는 주문번호이거나 다른 회원의 주문

    // 결제
    PAYMENT_REQUEST_KEY_REQUIRED(HttpStatus.BAD_REQUEST),  // 결제 요청 키 헤더 Idempotency-Key 없음·잘못된 값 (3-4 A, IM-57 A)
    PAYMENT_REQUEST_KEY_REUSED(HttpStatus.CONFLICT),       // 같은 결제 요청 키를 다른 주문·용도에 씀 (PYC-23 A)
    ORDER_NOT_PAYABLE(HttpStatus.CONFLICT),                // 결제 대기가 아니거나 결제 기한이 지난 주문
    ORDER_ITEM_NOT_CONFIRMABLE(HttpStatus.CONFLICT),       // 배송 완료가 아닌 주문 상품의 고객 구매 확정 (IM-112 A)
    ORDER_NOT_CANCELABLE(HttpStatus.CONFLICT),             // 고객 주문 취소: 결제 완료 전이거나 창고 작업이 시작된 주문 (OC-370 A, IM-389 B)
    WITHDRAWAL_RETURN_INVALID(HttpStatus.BAD_REQUEST),      // 반품 확인 입력 오류: 수량·정상·불량 합, 접수 경로·일시, 도착 일자 (IM-390 A, 결제 PYC-219 B)
    WITHDRAWAL_RETURN_NOT_ALLOWED(HttpStatus.CONFLICT),    // 반품 확인을 받지 않는 주문 상품: 배송 완료·구매 확정이 아니거나 접수가 배송 완료 + 7일 뒤, 남은 수량 초과 (OC-371 A, OC-372 A)
    WITHDRAWAL_STOCK_ROW_MISSING(HttpStatus.CONFLICT),     // 반품을 넣을 출고 창고에 그 SKU 현재고 행이 없음 (IM-391 A)
    ORDER_NOT_HOLDABLE(HttpStatus.CONFLICT),               // 결제가 끝났고 출고 전 주문 상품이 남은 주문만 보류 (주문 OC-74 B, 구현 IM-401 A)
    ORDER_ALREADY_HELD(HttpStatus.CONFLICT),               // 이미 보류 중. 사유를 바꾸려면 풀고 다시 건다 (IM-401 A)
    ORDER_NOT_HELD(HttpStatus.CONFLICT),                   // 보류 중이 아닌 주문의 해제 (IM-409 A)
    MASTER_NOT_FOUND(HttpStatus.NOT_FOUND),                // 없는 상품 마스터 행 (구현 IM-489 A)
    RESOURCE_BUSY(HttpStatus.CONFLICT),                    // 같은 업무 키의 다른 저장이 끝나지 않음 (이름 잠금 대기 초과)
    MASTER_CHANGED(HttpStatus.CONFLICT),                   // 화면에서 본 수정 일시와 다름 (IM-483 A)
    MASTER_STATE_CONFLICT(HttpStatus.CONFLICT),            // 지금 상태에서 할 수 없는 동작 (IM-484 A~IM-488 A)
    MASTER_SELF_APPROVAL(HttpStatus.CONFLICT),             // 컬러 초안을 등록한 관리자는 승인·반려할 수 없음 (상품 PC-354 A)
    COLOR_NAME_DUPLICATE(HttpStatus.BAD_REQUEST),          // 컬러 이름·별칭이 다른 컬러와 겹침 (PC-255 A, IM-487 A)
    ADDRESS_CHANGE_NOT_ALLOWED(HttpStatus.CONFLICT),       // 창고 작업 지시 뒤거나 출고 전 요청이 없어 배송지를 바꿀 수 없음 (IM-404 A)
    TEMPLATE_NOT_FOUND(HttpStatus.NOT_FOUND),              // 없는 알림 템플릿 (구현 IM-479 A)
    TEMPLATE_INVALID(HttpStatus.BAD_REQUEST),              // 본문 변수가 종류의 변수 목록 밖이거나 광고 표기 누락 (IM-474 A, IM-475 A, NT-37 A)
    TEMPLATE_STATE_CONFLICT(HttpStatus.CONFLICT),          // 화면에서 본 상태·수정 일시와 다르거나 그 상태에서 할 수 없는 동작 (IM-479 A)
    TEMPLATE_SELF_APPROVAL(HttpStatus.CONFLICT),           // 작성한 관리자는 승인·반려할 수 없음 (알림 NT-58 A)
    TEMPLATE_START_PENDING(HttpStatus.CONFLICT),           // 같은 종류·채널에 사용 시작을 예약한 버전이 있음 (IM-472 A)
    TEMPLATE_IN_USE(HttpStatus.CONFLICT),                  // 발송 행이 가리켜 지울 수 없음 (NT-10 A)
    NOTIFICATION_SEND_NOT_FOUND(HttpStatus.NOT_FOUND),     // 없는 발송이거나 관리자 알림 (IM-476 A)
    PAYMENT_IN_PROGRESS(HttpStatus.CONFLICT),              // 승인 요청 중·결과 불명·승인된 결제가 있어 새 시도를 받지 않음 (PYC-102 B)
    PAYMENT_METHOD_NOT_ALLOWED(HttpStatus.CONFLICT),       // 결제 수단 할인을 받은 주문을 조건과 다른 수단으로 내려 함 (PYC-254 A)
    PAYMENT_CANCEL_UNCONFIRMED(HttpStatus.CONFLICT),       // 조건과 다른 수단으로 낸 앞 결제의 취소가 아직 확인되지 않음 (PYC-254 A)
    PAYMENT_ATTEMPT_LIMIT_EXCEEDED(HttpStatus.CONFLICT),   // 주문별 결제 시도 상한 초과 (9-2 A, IM-59 A)
    PAYMENT_FAIL_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS), // 회원·IP·카드별 반복 실패 제한 (9-2 A, IM-873 A~IM-876 A)
    PG_SETTING_NOT_FOUND(HttpStatus.NOT_FOUND),            // 없거나 삭제된 PG 설정 행 (IM-839 A)
    PG_SETTING_INPUT_INVALID(HttpStatus.BAD_REQUEST),      // PG 설정 입력값 잘못, 적용이 시작된 행에서 바꿀 수 없는 칸 (IM-878 A)
    PG_SETTING_OVERLAP(HttpStatus.CONFLICT),               // 같은 기간의 라우팅 우선순위·카드사 계약 겹침, 이미 있는 코드 대응 (PYC-105 A)
    PG_ROUTING_LAST(HttpStatus.CONFLICT),                  // 그 결제 수단의 마지막 유효 라우팅, 확인 표시 필요 (IM-879 A)
    PG_ROUTING_NOT_FOUND(HttpStatus.SERVICE_UNAVAILABLE),  // 지금 유효한 PG 라우팅 행이 없음 (1-5 A, IM-56 A)
    PAYMENT_CONFIRM_MISMATCH(HttpStatus.BAD_REQUEST),      // 다시 보낸 승인 요청의 결제 키·금액이 처음 인증과 다름
    PAYMENT_NOT_FOUND(HttpStatus.NOT_FOUND),               // 없는 결제번호이거나 다른 회원의 결제
    PII_BREACH_STATE_CONFLICT(HttpStatus.CONFLICT),        // 유출 통지 단계가 이 처리를 받지 않음: 이미 보냄, 대상 없음, 대상 수 다름 (구현 IM-899 A)
    PG_WEBHOOK_NOT_FOUND(HttpStatus.NOT_FOUND),            // 없는 웹훅 수신 행
    PG_WEBHOOK_NOT_IN_REVIEW(HttpStatus.CONFLICT),         // 운영 검토 필요가 아닌 웹훅의 재처리·종결 (결제 PYC-130 A)
    PG_WEBHOOK_INVALID(HttpStatus.BAD_REQUEST),            // PG 코드 형식이 틀리거나 본문에 이벤트 종류가 없는 웹훅 (IM-78 A)

    // 배송
    ADMIN_ACTOR_REQUIRED(HttpStatus.FORBIDDEN),            // 창고 작업은 관리자 행위자만 (DC-83 A, IM-66 A)
    SHIPMENT_REQUEST_NOT_FOUND(HttpStatus.NOT_FOUND),      // 없는 출고 요청·출고 요청 상품
    SHIPMENT_NOT_FOUND(HttpStatus.NOT_FOUND),              // 없는 출고
    MANUAL_CHECK_NOT_OPEN(HttpStatus.CONFLICT),            // 열려 있지 않거나 화면과 다른 출고·운송장 예외를 닫으려 함 (구현 IM-894 A)
    WAYBILL_NOT_FOUND(HttpStatus.NOT_FOUND),               // 없는 운송장
    SHIPMENT_STATE_CONFLICT(HttpStatus.CONFLICT),          // 상태가 이 처리를 받지 않음 (전이표, DC-174 A)
    CONTRACT_DOCUMENT_NOT_ISSUED(HttpStatus.CONFLICT),     // 계약 서면 교부 전이라 작업 지시를 막음 (DC-69 A, 전자상거래법 13조 2항)
    PACK_QTY_EXCEEDED(HttpStatus.CONFLICT),                // 담을 수 있는 수량을 넘음 (CK_DLV_SHIPMENT_REQUEST_ITEM_QTY)
    SHIPMENT_MERGE_NOT_ALLOWED(HttpStatus.CONFLICT),       // 수령인·주소·서비스 유형·창고가 달라 한 출고로 합칠 수 없음 (DC-24 B)
    BUNDLE_DELIVERY_VIOLATED(HttpStatus.CONFLICT),         // 묶음 배송 불가 줄은 운송장에 그 줄 하나만 (DC-175 A, DC-177 A)
    CARRIER_ERROR(HttpStatus.BAD_GATEWAY),                 // 택배사 발번 실패·응답 없음 (T-6 A, IM-67 A)
    SHORTAGE_QTY_EXCEEDED(HttpStatus.CONFLICT),            // 결품으로 받을 수 있는 수량을 넘거나 결품을 받지 않는 요청 상태 (IM-83 A)
    SHORTAGE_NOTICE_NO_INVALID(HttpStatus.BAD_REQUEST),    // 결품 통지 번호 형식(영문·숫자 8~40자)이 아님 (IM-82 A)
    DELIVERY_INPUT_INVALID(HttpStatus.BAD_REQUEST),        // 수기 배송 완료 일시가 출고 일시 ~ 입력 시각 밖이거나 확인 근거·사유 문구가 없음 (IM-104 A)
    SHORTAGE_INPUT_INVALID(HttpStatus.BAD_REQUEST),        // 미수령·훼손 확정 값이 담은 수량·원인 조합에 맞지 않음 (DC-73 B, CK_DLV_WAYBILL_ITEM_*)
    SHORTAGE_BELOW_RESHIPPED(HttpStatus.CONFLICT),         // 다시 확정한 미수령·훼손이 이미 재발송한 수량보다 작음 (IM-129 A, CK_DLV_WAYBILL_ITEM_RESHIPPED_QTY)
    RESHIP_QTY_EXCEEDED(HttpStatus.CONFLICT),              // 재발송 수량이 확정 미수령 − 이미 재발송한 수량을 넘음 (IM-133 A)
    RESHIP_CAUSE_NOT_ALLOWED(HttpStatus.BAD_REQUEST),      // 운송 중 분실 줄은 출고 누락 재발송을 만들 수 없음 (사고 재발송 2차, IM-128 A)

    // 관리자 인증 (IM-114 A~IM-125 A)
    ADMIN_LOGIN_FAILED(HttpStatus.UNAUTHORIZED),           // 로그인 ID·비밀번호가 맞지 않거나 퇴사 계정 (어느 쪽인지 알리지 않음)
    ADMIN_LOCKED(HttpStatus.LOCKED),                       // 계정 잠금 (연속 실패·장기 미사용·관리자 정지, AD-4 A, AD-6 A)
    ADMIN_PHONE_MISSING(HttpStatus.CONFLICT),              // 휴대폰 번호가 없어 2차 인증 문자를 보낼 수 없음 (AD-16 A)
    ADMIN_MFA_REQUIRED(HttpStatus.FORBIDDEN),              // 2차 인증을 마치기 전의 세션 (AD-16 A)
    ADMIN_MFA_INVALID(HttpStatus.UNAUTHORIZED),            // 인증번호가 맞지 않음
    ADMIN_MFA_EXPIRED(HttpStatus.UNAUTHORIZED),            // 인증번호가 없음·만료·시도 한도 초과, 다시 보내기 필요
    ADMIN_PASSWORD_CHANGE_REQUIRED(HttpStatus.FORBIDDEN),  // 첫 로그인(대기 계정)·비밀번호 만료라 변경 전에는 다른 API를 쓸 수 없음 (AD-5 A)
    ADMIN_PASSWORD_MISMATCH(HttpStatus.BAD_REQUEST),       // 비밀번호 변경의 지금 비밀번호가 틀림
    ADMIN_PASSWORD_RULE(HttpStatus.BAD_REQUEST),           // 새 비밀번호가 작성 규칙·재사용 금지에 걸림 (AD-5 A, AD-24 A)
    ADMIN_PERMISSION_DENIED(HttpStatus.FORBIDDEN),         // 이 API의 (메뉴, 동작) 권한이 없음 (AD-8 A, IM-119 A)
    ADMIN_SCOPE_DENIED(HttpStatus.FORBIDDEN),              // 대상 창고·브랜드가 담당 범위 밖 (AD-14 A, IM-121 A, IM-149 A)
    VERIFICATION_TOO_SOON(HttpStatus.TOO_MANY_REQUESTS),   // 인증번호 다시 보내기 간격 전 (SY-17 A)
    VERIFICATION_DAILY_LIMIT(HttpStatus.TOO_MANY_REQUESTS), // 수신처별 하루 발송 수 초과 (SY-17 A)
    CSRF_INVALID(HttpStatus.FORBIDDEN),                    // 관리자 변경 요청에 CSRF 토큰 머리글이 없거나 다름 (IM-123 A)

    // 가격 변경 요청·결재 (IM-147 A~IM-157 A)
    PRICE_REQUEST_INVALID(HttpStatus.BAD_REQUEST),         // 가격 행 값이 규칙에 맞지 않음 (종류·금액·시각·대상·판매가 > 정가 등)
    PRICE_SCHEDULE_OVERLAP(HttpStatus.CONFLICT),           // 기존 예약과 기간이 겹침, 스타일마다 제외·기존 철회를 골라 다시 (PC-58 A, IM-152 A)
    PRICE_REQUEST_NOT_FOUND(HttpStatus.NOT_FOUND),
    PRICE_REQUEST_STATE_CONFLICT(HttpStatus.CONFLICT),     // 요청·행 상태가 이 처리를 허용하지 않음 (이미 결재됨·반영됨·철회됨·기한 경과)
    PRICE_APPROVAL_BASIS_CHANGED(HttpStatus.CONFLICT),     // 승인 때 할인율이 커지거나 한도 초과가 새로 생김 (PC-275 A, PC-282 A, IM-155 A)
    PRICE_SELF_APPROVAL(HttpStatus.FORBIDDEN),             // 요청자가 자기 요청을 결재 (PC-48 재확인 A)
    PRICE_DISCOUNT_LIMIT_EXCEEDED(HttpStatus.CONFLICT),    // 할인 한도를 넘는 할인. 한도를 먼저 올려야 함. styles (STB-123 할인한도-6 A)
    PRICE_LIMIT_PARTY_APPROVAL(HttpStatus.FORBIDDEN),      // 한도를 올린 요청자·승인자가 그 한도로 나가는 특별 할인을 승인 (할인한도-5 수정 B)
    DISCOUNT_LIMIT_INVALID(HttpStatus.BAD_REQUEST),        // 한도 변경 입력이 잘못됨
    DISCOUNT_LIMIT_SELF_APPROVAL(HttpStatus.FORBIDDEN),    // 자기 한도 요청을 자기가 승인·반려
    DISCOUNT_LIMIT_CONFLICT(HttpStatus.CONFLICT),          // 그사이 한도가 바뀌었거나, 이미 끝난 요청이거나, 승인 대기가 이미 있음
    DISCOUNT_LIMIT_NOT_FOUND(HttpStatus.NOT_FOUND),
    PRICE_LIST_WITHDRAW_BLOCKED(HttpStatus.CONFLICT),      // 정가 행을 철회하면 판매가가 남은 정가보다 높아짐 (PC-287 A)
    PRICE_EXTENSION_TARGET_CHANGED(HttpStatus.CONFLICT),   // 스타일 전체 특가 연장 승인 때 특가·기존 복귀 행이 바뀜 (PC-277 A, PC-283 A, IM-158 A)
    STYLE_NOT_FOUND(HttpStatus.NOT_FOUND),                 // 관리자 스타일·컬러·SKU가 없음 (IM-187 A)
    STYLE_INPUT_INVALID(HttpStatus.BAD_REQUEST),           // 입력 값이 규칙에 맞지 않음 (사용 중지 브랜드·시즌·분류·컬러, 사이즈 체계, 바코드 등)
    STYLE_NO_ISSUE_CLOSED(HttpStatus.CONFLICT),            // 시즌 신규 품번 발급 마감이 지남 (PC-239 A, IM-181 A)
    STYLE_NO_EXHAUSTED(HttpStatus.CONFLICT),               // 같은 접두어 일련번호 999를 넘음 (IM-181 A)
    STYLE_NOT_EDITABLE(HttpStatus.CONFLICT),               // 검수 중·승인 뒤라 이 항목을 고칠 수 없음 (판매 중 수정 검수는 뒤로, IM-177 A)
    STYLE_STATE_CONFLICT(HttpStatus.CONFLICT),             // 단계·검수 상태가 이 처리를 허용하지 않음
    STYLE_INSPECTION_INCOMPLETE(HttpStatus.BAD_REQUEST),   // 검수 요청 때 필수 항목이 빠짐 (IM-182 A, 속성 missing)
    STYLE_APPROVAL_BLOCKED(HttpStatus.CONFLICT),           // 승인 때 다시 본 필수 조건이 맞지 않음 (IM-183 A, 속성 missing)
    STYLE_PRICE_NOT_READY(HttpStatus.CONFLICT),            // 승인 전에 최초 가격이 반영돼 있지 않음 (PC-75 A, IM-183 A)
    STYLE_SELF_APPROVAL(HttpStatus.CONFLICT),              // 검수 요청자(컬러는 추가한 관리자)가 직접 승인 (IM-183 A, IM-184 A)
    // 판매 상태·출시 전 취소·삭제·세트 구성 (IM-265 A~IM-276 A)
    STYLE_DELETE_BLOCKED(HttpStatus.CONFLICT),             // 승인 뒤이거나 다른 업무 행(가격·표시 이력·재고·주문·다른 세트)이 가리켜 지울 수 없음 (IM-271 A, 출시 전 취소로)
    SET_COMPONENT_INVALID(HttpStatus.BAD_REQUEST),         // 세트 구성 검사 실패: 세트·단품 구성 유형, 자기 자신, 순번 완결, 역할 (IM-273 A)
    SET_COMPONENT_LOCKED(HttpStatus.CONFLICT),             // 최초 사용한 구성 행의 구성 칸을 고치거나 지우려 함 (PC-155 A, IM-273 A)
    SET_VERIFY_SELF(HttpStatus.CONFLICT),                  // 구성을 저장한 관리자가 확인하려 함 (PC-154 A, IM-273 A)
    // 세트 풀기·되묶기 (구현 IM-277 A~IM-281 A)
    SET_CONVERSION_INVALID(HttpStatus.BAD_REQUEST),        // 세트가 아님·구성 미완결·확인 안 됨·수량·사유 입력 오류 (IC-378 C)
    STOCK_NOT_ENOUGH(HttpStatus.CONFLICT),                 // 출고 쪽 현재고의 판매 가능 수량(정상 − 예약 − 할당) 부족 (IC-375 A, IM-279 A)
    STOCK_DEFECT_INVALID(HttpStatus.BAD_REQUEST),          // 불량 전환·해제·정정 입력 오류 (IM-856 A)
    STOCK_DEFECT_KEY_REQUIRED(HttpStatus.BAD_REQUEST),     // Idempotency-Key 없음·UUID 아님 (IC-103 A)
    STOCK_DEFECT_KEY_REUSED(HttpStatus.CONFLICT),          // 같은 요청 키에 다른 내용
    STOCK_DEFECT_NOT_FOUND(HttpStatus.NOT_FOUND),          // 정정할 불량 전환·해제 원장이 아님 (IM-855 A)
    STOCK_DEFECT_CORRECTED(HttpStatus.CONFLICT),           // 이미 정정했거나 정정으로 생긴 행 (IM-855 A)
    SET_STOCK_ROW_MISSING(HttpStatus.CONFLICT),            // 그 창고에 세트·구성 SKU 현재고 행이 없음 (IM-279 A)
    SET_ASSEMBLY_LIMIT(HttpStatus.CONFLICT),               // 되묶기 누적 + 이번 수량 > 풀기 누적 (IC-505 A)
    SET_REQUEST_KEY_REQUIRED(HttpStatus.BAD_REQUEST),      // Idempotency-Key 없음·UUID 아님 (IC-103 A, IM-278 A)
    SET_REQUEST_KEY_REUSED(HttpStatus.CONFLICT),           // 같은 요청 키에 다른 내용 (IM-278 A)
    SET_CONVERSION_NOT_FOUND(HttpStatus.NOT_FOUND),        // 정정할 풀기·되묶기 요청이 없음 (IM-280 A)
    SET_CONVERSION_CORRECTED(HttpStatus.CONFLICT),         // 이미 정정한 요청 (IM-280 A)
    // 창고 이동 (구현 IM-283 A~IM-290 A)
    TRANSFER_NOT_FOUND(HttpStatus.NOT_FOUND),             // 창고 이동 입고 예정이 없음
    TRANSFER_INPUT_INVALID(HttpStatus.BAD_REQUEST),        // 수량·예정일·창고·사유 입력 오류
    TRANSFER_STOCK_ROW_MISSING(HttpStatus.CONFLICT),       // 출발·도착 창고에 그 SKU 현재고 행이 없음 (IM-279 A와 같은 방식)
    TRANSFER_DUPLICATE(HttpStatus.CONFLICT),               // 같은 경로에 출발 전 이동이 이미 있음 (IM-290 A 반영 해석)
    TRANSFER_STATE_CONFLICT(HttpStatus.CONFLICT),          // 지금 상태에서 할 수 없는 처리 (출발 뒤 수정·두 번째 출발·닫힌 이동의 도착 등)
    TRANSFER_SHORTAGE_SELF_CONFIRM(HttpStatus.CONFLICT),   // 이동의 도착을 적은 관리자가 주문 취소를 확정하려 함 (STB-109)
    TRANSFER_SHORTAGE_UNCONFIRMED(HttpStatus.CONFLICT),    // 취소될 주문 수량을 확인하지 않았거나 그 사이 바뀜. cancelQty에 지금 수량 (STB-109)
    TRANSFER_QTY_EXCEEDED(HttpStatus.CONFLICT),            // 입고 + 분실 > 출발 수량 (IC-466 B)
    TRANSFER_REQUEST_KEY_REQUIRED(HttpStatus.BAD_REQUEST), // 도착 검수 Idempotency-Key 없음·UUID 아님
    TRANSFER_REQUEST_KEY_REUSED(HttpStatus.CONFLICT),      // 같은 요청 키에 다른 내용
    TRANSFER_LOSS_APPROVAL_REQUIRED(HttpStatus.CONFLICT),  // 분실이 실사 조정 승인 기준 수량을 넘음 (승인 흐름은 뒤로, IM-287 A 반영 해석)
    STOCK_EXCEPTION_NOT_FOUND(HttpStatus.NOT_FOUND),        // 재고 예외 없음 (구현 IM-300 A)
    STOCK_EXCEPTION_STATE_CONFLICT(HttpStatus.CONFLICT),   // 확인 중이 아니거나 그 처리(조정 없음·처리 완료)를 할 수 없는 유형
    STOCK_EXCEPTION_INPUT_INVALID(HttpStatus.BAD_REQUEST),  // 처리 내용 누락·초과
    STOCK_ADJUST_INPUT_INVALID(HttpStatus.BAD_REQUEST),     // 실사 조정·관리자 정정 입력 오류 (구현 IM-306 A·IM-309 A)
    STOCK_ADJUST_QTY_CHANGED(HttpStatus.CONFLICT),         // 화면에서 본 정상·불량 수량이 지금과 다름 (IM-306 A)
    STOCK_APPROVAL_REQUIRED(HttpStatus.CONFLICT),          // 승인 기준 초과·현재고 반영 정정은 승인 관리자가 요청 관리자를 지정해 넣어야 함 (IM-303 A)
    STOCK_SELF_APPROVAL(HttpStatus.BAD_REQUEST),           // 요청 관리자와 승인 관리자가 같음 (IC-110 A)
    STOCK_CORRECTION_MISMATCH(HttpStatus.CONFLICT),        // 관리자 정정 판정 불일치: 현재고 칸이 이 행 포함·제외 합계 어느 쪽과도 같지 않음 (IC-215 A)
    STOCK_NOT_FOUND(HttpStatus.NOT_FOUND),                  // 현재고 행 없음 (구현 IM-504 A)
    STOCK_QUERY_INVALID(HttpStatus.BAD_REQUEST),            // 재고 목록 조건·정렬·쪽 번호 오류 (IM-505 A, IM-506 A)
    STOCK_EXPORT_TOO_LARGE(HttpStatus.BAD_REQUEST),         // 재고 엑셀 행 수가 한도(10,000)를 넘음 (IM-509 A)
    // 수정 검수·미디어 (IM-190 A~IM-199 A)
    STYLE_REVISION_INVALID(HttpStatus.BAD_REQUEST),        // 수정안 칸이 아니거나 바꾼 칸이 없음 (IM-191 A, IM-192 A)
    MEDIA_NOT_FOUND(HttpStatus.NOT_FOUND),                 // 스타일 미디어 없음
    MEDIA_INPUT_INVALID(HttpStatus.BAD_REQUEST),           // 파일·유형·컬러·교체 대상이 맞지 않음 (IM-197 A)
    MEDIA_STATE_CONFLICT(HttpStatus.CONFLICT),             // 검수 대기가 아님, 이미 삭제됨 등 (IM-198 A, IM-199 A)
    // 관리자 계정 관리 (IM-201 A~IM-208 A)
    ADMIN_USER_NOT_FOUND(HttpStatus.NOT_FOUND),            // 관리자 계정·부여 행 없음
    ADMIN_INPUT_INVALID(HttpStatus.BAD_REQUEST),           // 형식·기간·사유가 맞지 않음
    ADMIN_ACCOUNT_DUPLICATE(HttpStatus.CONFLICT),          // 로그인 ID·사번·휴대폰이 이미 있음 (재사용 금지, AD-2 A, AD-3 A)
    ADMIN_SELF_CHANGE(HttpStatus.CONFLICT),                // 자기 계정의 역할·범위·상태는 바꿀 수 없음 (AD-12 A, IM-204 A)
    ADMIN_ACCOUNT_STATE(HttpStatus.CONFLICT),              // 지금 계정 상태에서 할 수 없음 (퇴사, 잠금 사유가 다름 등, AD-4 A)
    ADMIN_GRANT_CONFLICT(HttpStatus.CONFLICT),             // 이미 부여됨·이미 회수됨·기간이 지나 회수로 처리해야 함 (AD-11 A, AD-14 A)
    // 통계 (IM-212 A~IM-223 A)
    STAT_PERIOD_INVALID(HttpStatus.BAD_REQUEST),           // 기간이 비었거나 거꾸로이거나 상한(설정값 shop.stat.*)을 넘음, 묶음 기준·채널 값이 틀림 (IM-222 A)
    // 알림 (IM-225 A~IM-236 A)
    CONTRACT_DOC_RESEND_NOT_ALLOWED(HttpStatus.CONFLICT),  // 결제 완료 전이거나 비회원 주문이라 계약 서면을 다시 보낼 수 없음 (IM-234 A)
    CONTRACT_DOC_RESEND_LIMIT(HttpStatus.CONFLICT),        // 계약 서면 다시 보내기 최대 횟수(CONTRACT_DOC_RESEND_MAX)를 넘음 (OC-118 A, IM-231 A)
    // 관리자 주문·회원·출고 조회 (IM-313 A~IM-321 A)
    ACCESS_REASON_REQUIRED(HttpStatus.BAD_REQUEST),        // 개인정보 조회에 조회 사유 머리글 X-Access-Reason이 없거나 값이 틀림, 기타인데 설명 없음 (IM-315 A)
    MEMBER_GRADE_INVALID(HttpStatus.BAD_REQUEST),          // 수동 등급의 등급·만료일·사유가 틀림 (IM-673 A·IM-674 A)
    MEMBER_GRADE_CHANGED(HttpStatus.CONFLICT),             // 화면에서 본 뒤 등급이 먼저 바뀜, 수동 등급이 아님 (IM-675 A)
    ADMIN_EXPORT_TOO_LARGE(HttpStatus.BAD_REQUEST),        // 결제·환불·출고 엑셀이 10,000행을 넘음 (IM-650 A)
    ADMIN_QUERY_INVALID(HttpStatus.BAD_REQUEST),           // 검색 조건·기간·쪽 번호가 틀리거나 기간 상한(설정값 shop.admin.query.*)을 넘음 (IM-317 A·IM-318 A)
    EXHIBITION_AUDIENCE_ONLY(HttpStatus.FORBIDDEN),        // 대상 회원 전용 기획전
    EXHIBITION_TAG_DISCOUNT(HttpStatus.CONFLICT),          // 태그로 여는 기획전에 할인 정책 (태그로 가격을 다르게 하지 않는다)
    CONSENT_TERMS_CHANGED(HttpStatus.CONFLICT),            // 화면이 보여 준 동의 글과 지금의 글이 다름
    MEMBER_TAG_NOT_FOUND(HttpStatus.NOT_FOUND),            // 회원 태그 (C-401 A)
    MEMBER_TAG_CODE_DUPLICATE(HttpStatus.CONFLICT),
    MEMBER_TAG_ALREADY_ASSIGNED(HttpStatus.CONFLICT),
    MEMBER_TAG_NOT_ASSIGNABLE(HttpStatus.CONFLICT),        // 조건으로만 붙는 태그, 멈춘 태그, 정상이 아닌 회원
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND),                // 없는 회원번호 (IM-319 A)
    ACCESS_LOG_FAILED(HttpStatus.INTERNAL_SERVER_ERROR),  // 개인정보 접속 기록을 남기지 못해 조회를 실패로 돌림 (IM-320 A)
    // 배치 운영 (IM-429 A~IM-436 A, 배치 BT-57 A)
    BATCH_JOB_NOT_FOUND(HttpStatus.NOT_FOUND),             // 없는 작업 코드
    BATCH_RUN_NOT_FOUND(HttpStatus.NOT_FOUND),             // 없는 실행
    BATCH_JOB_NOT_IMPLEMENTED(HttpStatus.CONFLICT),        // 작업 행만 있고 코드가 없는 작업 (IM-429 A)
    BATCH_JOB_DISABLED(HttpStatus.CONFLICT),               // 사용 중지 작업 (BT-57 A)
    BATCH_JOB_RUNNING(HttpStatus.CONFLICT),                // 실행 중인 작업 (BT-57 A)
    BATCH_ALREADY_RAN(HttpStatus.CONFLICT),                // 하루 한 번 작업이 같은 기준 일자에 이미 실행됨, 재실행만 (BT-14 A, BT-57 A)
    BATCH_JOB_STOP_NOT_ALLOWED(HttpStatus.CONFLICT),       // 멈출 수 없는 작업: 감시 (IM-654 A)
    BATCH_JOB_CHANGED(HttpStatus.CONFLICT),                // 화면에서 본 뒤 다른 관리자가 먼저 고침 (IM-657 A)
    BATCH_SETTING_INVALID(HttpStatus.BAD_REQUEST),         // 중지 사유·한도·담당 관리자가 틀림 (IM-654 A)
    BATCH_BASE_DATE_INVALID(HttpStatus.BAD_REQUEST),       // 이 작업이 받지 않는 기준 일자 (IM-432 A)
    BATCH_RUN_NOT_RERUNNABLE(HttpStatus.CONFLICT),         // 실행 중·건너뜀 실행이거나 묶음의 마지막 시도가 아님 (IM-434 A)
    BATCH_QUERY_INVALID(HttpStatus.BAD_REQUEST),           // 조회 기간·쪽 번호가 틀림 (IM-436 A)
    BATCH_QUEUE_FULL(HttpStatus.SERVICE_UNAVAILABLE),      // 수동 실행 대기열이 가득 참 (IM-430 A)
    // 관리자 역할 관리 (IM-445 A, IM-446 A)
    ADMIN_ROLE_NOT_FOUND(HttpStatus.NOT_FOUND),            // 없는 역할
    ADMIN_ROLE_DUPLICATE(HttpStatus.CONFLICT),             // 역할 코드가 이미 있거나 재사용 금지 값 (AD-12 A, AD-23 A)
    ADMIN_ROLE_IN_USE(HttpStatus.CONFLICT),                // 회수되지 않은 보유자가 있어 사용 중지할 수 없음 (AD-12 A)
    // 관리자 결제·환불 예외 처리 (구현 IM-495 A~IM-502 A)
    PAYMENT_EXCEPTION_NOT_OPEN(HttpStatus.CONFLICT),       // 예외 처리를 기다리는 결제·취소 행이 아니거나 그 처리를 받지 않는 상태
    REFUND_AMOUNT_CHANGED(HttpStatus.CONFLICT),            // 화면에서 확인한 환불 예정액과 서버 계산이 다름, 속성 refundAmt (IM-979, IM-980)
    MISSING_REFUND_NOT_ALLOWED(HttpStatus.CONFLICT),       // 못 받은 수량의 환불을 받을 수 없음: 남은 수량 없음, 상태가 다름, 재발송할 수 있는 수량인데 고객 요청 근거가 없음, 속성 maxQty·customerMaxQty (IM-979)
    PAYMENT_BALANCE_SHORT(HttpStatus.CONFLICT),            // 재전송할 취소 가능 잔액이 모자람 (PYC-166 A)
    PAYMENT_STATE_CHANGED(HttpStatus.CONFLICT),            // 화면에서 본 상태와 지금 상태가 다름
    PAYMENT_EVIDENCE_REQUIRED(HttpStatus.CONFLICT),        // 승인됐는지 모르는 결제를 PG 조회 결과 없이 정하거나 닫으려 함 (대기-27 A)
    PAYMENT_MANUAL_INPUT_INVALID(HttpStatus.BAD_REQUEST),  // 수동 확정 입력값 잘못 (확정 결과·사유·승인 금액·거래 번호·메모)
    PAYMENT_CANCEL_NOT_FOUND(HttpStatus.NOT_FOUND),        // 없는 결제 취소
    REFUND_REQUEST_NOT_FOUND(HttpStatus.NOT_FOUND),        // 없는 환불 요청
    REFUND_NOT_REJUDGEABLE(HttpStatus.CONFLICT),           // 금액 대사 필요 보류가 아닌 환불 요청 (IM-500 A)
    AUDIT_PERIOD_INVALID(HttpStatus.BAD_REQUEST),          // 감사 기록 조회 기간이 잘못되었거나 상한을 넘음 (구현 IM-525 A)
    AUDIT_INPUT_INVALID(HttpStatus.BAD_REQUEST),           // 감사 기록 조회 조건·점검 완료 입력값 잘못 (구현 IM-522 A, IM-529 A)
    AUDIT_LOG_NOT_FOUND(HttpStatus.NOT_FOUND),             // 없는 접속 기록·작업 로그·데이터 변경 로그 (구현 IM-522 A)
    // 외부 업체·영업일 달력 (구현 IM-544 A~IM-551 A)
    VENDOR_NOT_AVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),  // 설정한 업체 코드가 없거나 사용 중지·삭제된 업체 (SY-20 A, IM-549 A)
    VENDOR_NOT_FOUND(HttpStatus.NOT_FOUND),                // 없는 외부 업체
    VENDOR_CODE_DUPLICATE(HttpStatus.CONFLICT),            // 이미 있는 업체 코드 (삭제된 업체 코드도 재사용 금지, 선행 4)
    VENDOR_INPUT_INVALID(HttpStatus.BAD_REQUEST),          // 업체 입력값 잘못 (코드 형식, 유형, 계약 기간, 중지 사유)
    CALENDAR_DATE_NOT_FOUND(HttpStatus.NOT_FOUND),         // 달력에 없는 날짜
    CALENDAR_PAST_DATE(HttpStatus.CONFLICT),               // 오늘 이전 날짜는 이미 기한 계산에 쓰여 고칠 수 없음 (IM-550 A)
    CALENDAR_INPUT_INVALID(HttpStatus.BAD_REQUEST),        // 달력 입력값 잘못 (구분 Y/N, 휴일 구분·이름, 조회 월)
    // 공통코드·정책값 (구현 IM-566 A~IM-573 A)
    CODE_GROUP_NOT_FOUND(HttpStatus.NOT_FOUND),            // 없는 공통코드 그룹
    CODE_NOT_FOUND(HttpStatus.NOT_FOUND),                  // 없는 공통코드 값
    CODE_INPUT_INVALID(HttpStatus.BAD_REQUEST),            // 코드 형식·길이·추가 속성 형식이 틀림 (CM-8 A)
    CODE_LOCKED(HttpStatus.CONFLICT),                      // 화면에서 고칠 수 없는 항목: CHECK 그룹의 값 추가·사용 여부·속성, 수정 금지 정책값 (CM-19 A, IM-571 B)
    EXCEL_FILE_INVALID(HttpStatus.BAD_REQUEST),            // 엑셀 파일 형식·머리줄·줄 수 오류 (구현 IM-623 A)
    EXCEL_ROWS_INVALID(HttpStatus.BAD_REQUEST),            // 틀린 줄이 있어 파일 전체 거부, errors에 줄 번호와 이유 (IM-623 A, 창고 WC-11 A)
    STOCK_GRADE_STANDARD_MISSING(HttpStatus.CONFLICT),     // 오늘 유효한 "등급 없음" 기준 행이 없어 새 현재고 행을 만들 수 없음 (IM-621 A)
    GRADE_STANDARD_NOT_FOUND(HttpStatus.NOT_FOUND),        // 없는 재고 등급 기준 (구현 IM-632 A)
    GRADE_STANDARD_INVALID(HttpStatus.BAD_REQUEST),        // 재고 등급 기준 입력 오류
    GRADE_STANDARD_CONFLICT(HttpStatus.CONFLICT),          // 시작 전 버전이 이미 있음, 화면에서 본 버전이 아님, 같은 시작일, 이미 시작·취소한 버전 (IM-634 A, IM-635 A)
    OPENING_STOCK_INVALID(HttpStatus.BAD_REQUEST),         // 기초 재고 입력 오류 (IM-622 A)
    OPENING_STOCK_EXISTS(HttpStatus.CONFLICT),             // 이미 원장이 있는 현재고 (재고 IC-82 A)
    OPENING_STOCK_NOT_FOUND(HttpStatus.NOT_FOUND),         // 정정할 기초 재고 원장이 없음
    OPENING_STOCK_CORRECTED(HttpStatus.CONFLICT),          // 이미 정정한 기초 재고. 그 뒤 차이는 실사 조정으로
    WAREHOUSE_NOT_FOUND(HttpStatus.NOT_FOUND),             // 없는 창고
    WAREHOUSE_INPUT_INVALID(HttpStatus.BAD_REQUEST),       // 창고 입력 오류
    WAREHOUSE_IN_USE(HttpStatus.CONFLICT),                 // 재고나 진행 중인 일이 남아 창고를 중지할 수 없음, blockers에 건수 (창고 WC-6 A)
    LOCATION_NOT_FOUND(HttpStatus.NOT_FOUND),              // 없는 로케이션
    LOCATION_INPUT_INVALID(HttpStatus.BAD_REQUEST),        // 로케이션 입력 오류
    LOCATION_DUPLICATE(HttpStatus.CONFLICT),               // 같은 창고에 있는 로케이션 코드 (WC-7 A)
    LOCATION_IN_USE(HttpStatus.CONFLICT),                  // 대표 로케이션으로 쓰는 현재고가 있음 (WC-10 A)
    DECLARED_VALUE_EXCEEDED(HttpStatus.CONFLICT),          // 박스의 상품 값이 300만 원을 넘어 나눠 담아야 함 (구현 IM-872 A)
    DELAY_NOTICE_NOT_ALLOWED(HttpStatus.CONFLICT),         // 지연 안내를 보낼 수 없는 출고 요청 (끝났거나 회원 주문이 아님, 배송 DC-232 B)
    SOCIAL_STATE_INVALID(HttpStatus.BAD_REQUEST),          // 소셜 로그인 state가 없음·위조·만료 (구현 IM-928 A)
    SOCIAL_LOGIN_FAILED(HttpStatus.BAD_GATEWAY),           // 소셜 제공자 코드 교환 실패·동의 취소
    SOCIAL_SIGNUP_INVALID(HttpStatus.BAD_REQUEST),         // 소셜 가입 진행 쿠키가 없음·만료
    SOCIAL_ACCOUNT_IN_USE(HttpStatus.CONFLICT),            // 그 소셜 계정이 다른 회원에 연결됨 (3-1)
    LOGIN_METHOD_LAST(HttpStatus.CONFLICT),                // 마지막 로그인 수단은 해제할 수 없음 (구현 IM-925 A 반영 해석)
    LOGIN_METHOD_NOT_FOUND(HttpStatus.NOT_FOUND),          // 연결되지 않은 로그인 수단
    SOCIAL_REAUTH_REQUIRED(HttpStatus.FORBIDDEN),          // 소셜만 쓰는 회원의 탈퇴: 제공자로 다시 로그인 필요 (C-298 A)
    // 할인 정책·쿠폰 (2차, 확정설계_마케팅전시.md, 구현 20번)
    DISCOUNT_POLICY_NOT_FOUND(HttpStatus.NOT_FOUND),       // 없는 할인 정책
    DISCOUNT_POLICY_INVALID(HttpStatus.BAD_REQUEST),       // 할인 정책 입력 오류
    DISCOUNT_POLICY_STATE(HttpStatus.CONFLICT),            // 지금 상태에서 할 수 없는 일 (시작함, 결재 대기 중, 중지됨, 자기 결재)
    DISCOUNT_APPROVAL_LIMIT_UNDECIDED(HttpStatus.CONFLICT),// 결재 기준값이 정해지지 않아 정책을 저장할 수 없음 (PM-171 A). 정책값 행이 없는 DB
    COUPON_CODE_INVALID(HttpStatus.BAD_REQUEST),           // 없는 코드·멈춘 정책·결재 전·발급 기간 밖. 까닭을 나누지 않음
    COUPON_CODE_TOO_MANY_ATTEMPTS(HttpStatus.TOO_MANY_REQUESTS), // 코드를 여러 번 틀림
    COUPON_NOT_ISSUABLE(HttpStatus.CONFLICT),              // 지금 줄 수 없는 쿠폰 정책
    COUPON_LIMIT_REACHED(HttpStatus.CONFLICT),             // 1인 발급 한도만큼 받음 (PM-35 A)
    COUPON_SOLD_OUT(HttpStatus.CONFLICT),                  // 총 발급 한도 소진 (PM-34 A) 또는 예산 소진
    COUPON_MEMBER_NOT_ELIGIBLE(HttpStatus.CONFLICT),       // 회원 조건에 맞지 않음. 어떤 조건인지 알리지 않음 (PM-19 A)
    BUDGET_EVENT_CONFLICT(HttpStatus.CONFLICT),            // 같은 예산 사건인데 금액이나 원천이 다름 (PM-163)
    CAMPAIGN_NOT_FOUND(HttpStatus.NOT_FOUND),
    CAMPAIGN_INVALID(HttpStatus.BAD_REQUEST),              // 캠페인 입력이 틀림
    CAMPAIGN_STATE(HttpStatus.CONFLICT),                   // 지금 캠페인 상태에서 할 수 없는 처리
    COUPON_PACK_NOT_FOUND(HttpStatus.NOT_FOUND),
    COUPON_PACK_INVALID(HttpStatus.BAD_REQUEST),           // 쿠폰팩과 구성의 입력이 틀림
    COUPON_PACK_STATE(HttpStatus.CONFLICT),                // 지금 상태에서 할 수 없는 처리
    COUPON_NOT_FOUND(HttpStatus.NOT_FOUND),                // 없는 회원 쿠폰 (관리자)
    COUPON_NOT_REVOCABLE(HttpStatus.CONFLICT),             // 예약·사용·만료·회수된 쿠폰은 회수할 수 없음
    COUPON_NOT_USABLE(HttpStatus.CONFLICT),                // 주문에 쓸 수 없는 쿠폰 (남의 것, 예약·사용·만료·회수됨)
    COUPON_ISSUE_CONFLICT(HttpStatus.CONFLICT),            // 같은 발급 키인데 내용이 다름 (확정설계 9-1)
    AI_INPUT_INVALID(HttpStatus.BAD_REQUEST),              // AI 질문·요청 키·화면 값 오류
    AI_MEASUREMENT_NOT_SENT(HttpStatus.BAD_REQUEST),       // 몸 치수로 보이는 글. 저장하지도 보내지도 않았다 (치수-글 A)
    AI_NAME_NOT_SENT(HttpStatus.BAD_REQUEST),              // 이름을 소개하는 글. 위와 같다
    AI_NOT_ALLOWED(HttpStatus.FORBIDDEN),                  // 쓸 수 있는 도구가 하나도 없는 AI 도우미
    AI_NOT_FOUND(HttpStatus.NOT_FOUND),                    // 없거나 남의 AI 실행·대화 (구분하지 않음)
    AI_REQUEST_KEY_REUSED(HttpStatus.CONFLICT),            // 같은 요청 키에 다른 질문, 또는 본문이 지워진 오래된 요청
    AI_STATE_CHANGED(HttpStatus.CONFLICT),                 // 고른 단추, 대화 상태, 고른 상품이 이 대화의 마지막 답의 것이 아님 (까닭은 가르지 않음)
    AI_LIMITED(HttpStatus.TOO_MANY_REQUESTS),              // 동시 1건, 하루 횟수, 금액, 대기 수
    AI_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE),        // 모델이 꺼짐, 사용 중인 설정이 없거나 코드와 다름, 업체 지출 한도
    SETTLEMENT_INVALID(HttpStatus.BAD_REQUEST),            // 정산 조회·처리 입력 오류
    SETTLEMENT_NOT_FOUND(HttpStatus.NOT_FOUND),            // 열지 않은 정산 달, 없는 차이 건
    SETTLEMENT_STATE(HttpStatus.CONFLICT),                 // 지금 상태에서 할 수 없는 정산 처리
    PICKUP_NOT_FOUND(HttpStatus.NOT_FOUND),                // 회수 요청·접수·운송장·요청 상품이 없음 (2차 배송)
    PICKUP_INPUT_INVALID(HttpStatus.BAD_REQUEST),          // 회수 수량·박스 구성·일시·까닭이 틀림
    PICKUP_STATE_CONFLICT(HttpStatus.CONFLICT),            // 지금 회수 상태에서 할 수 없음
    PICKUP_BOXES_REQUIRED(HttpStatus.CONFLICT),            // 택배사 답에 박스 구성이 없어 박스마다 담은 상품을 다시 받아야 함
    PICKUP_DISABLED(HttpStatus.CONFLICT),                  // 새 회수 요청이 꺼져 있음 (shop.pickup.create-enabled)
    PICKUP_NOT_DECIDED(HttpStatus.CONFLICT),               // 정책값이 없어 아직 할 수 없는 처리
    RETURN_REASON_FIXED(HttpStatus.CONFLICT),              // 이미 그 사유로 일부를 환불한 신청 상품의 확정 사유를 바꾸려 함 (대기-53)
    RETURN_LOST_REFUNDED(HttpStatus.CONFLICT),             // 분실로 이미 환불한 수량이 있는 상품의 반품 확인. 속성 lostRefundedQty를 확인 표시로 다시 보내면 저장 (D23-40)
    PICKUP_RETRY_LIMIT(HttpStatus.CONFLICT),               // 회수 실패 뒤 다시 접수하는 횟수를 넘음. 까닭을 적으면 접수 (DC-267 A)
    PICKUP_AREA_NOT_SUPPORTED(HttpStatus.CONFLICT),        // 회수할 수 없거나 확인되지 않은 지역 (DC-253 B)
    ACCIDENT_NOT_FOUND(HttpStatus.NOT_FOUND),              // 배송 사고나 그 운송장이 없음 (2차 배송)
    ACCIDENT_INPUT_INVALID(HttpStatus.BAD_REQUEST),        // 사고 입력값이 틀림
    ACCIDENT_STATE_CONFLICT(HttpStatus.CONFLICT),          // 지금 상태에서 할 수 없음. 문구에 까닭
    ACCIDENT_APPROVAL_REQUIRED(HttpStatus.CONFLICT),       // 덜 받고 끝내기, 청구액 낮추기, 같은 사고의 재청구는 다른 관리자의 승인이 필요함 (AD-57 B)
    ACCIDENT_CONFIRM_REQUIRED(HttpStatus.CONFLICT),        // 같은 박스에서 배상을 받은 적이 있어 확인이 필요함
    COURIER_BASIS_NOT_FOUND(HttpStatus.NOT_FOUND),         // 운임표나 도서산간 기준이 없음 (2차 배송)
    COURIER_BASIS_INVALID(HttpStatus.BAD_REQUEST),         // 운임표·도서산간 기준의 값이 틀림
    COURIER_BASIS_CONFLICT(HttpStatus.CONFLICT),           // 기간이 겹치거나 이미 쓴 행이라 바꿀 수 없음
    COURIER_BASIS_SELF_VERIFY(HttpStatus.CONFLICT),        // 값을 넣은 사람은 확인할 수 없음
    // 상품평 (3차, PM-101 A~PM-147 A)
    EXHIBITION_NOT_FOUND(HttpStatus.NOT_FOUND),            // 없음, 끝남, 숨김, 다른 채널을 가리지 않음
    NOTICE_NOT_FOUND(HttpStatus.NOT_FOUND),
    STORY_NOT_FOUND(HttpStatus.NOT_FOUND),                 // 코디·룩북·매거진: 승인 전, 예약 전, 끝남, 숨김을 가리지 않음
    HOME_PAGE_NOT_FOUND(HttpStatus.NOT_FOUND),
    MENU_NOT_FOUND(HttpStatus.NOT_FOUND),
    DISPLAY_INCOMPLETE(HttpStatus.BAD_REQUEST),            // 검수를 요청하기에 모자란 칸이 있음, missing
    DISPLAY_INPUT_INVALID(HttpStatus.BAD_REQUEST),         // 기획전·공지의 저장
    DISPLAY_IMAGE_INVALID(HttpStatus.BAD_REQUEST),
    DISPLAY_STATE_CONFLICT(HttpStatus.CONFLICT),
    DISPLAY_SAME_ADMIN(HttpStatus.CONFLICT),               // 자기가 쓴 것을 승인 (PM-78 A)
    DISPLAY_DISCOUNT_OVERSTATED(HttpStatus.CONFLICT),      // 할인율 문구가 실제보다 큼 (PM-95 A), actualMaxDiscountRt
    INQUIRY_NOT_OPEN(HttpStatus.SERVICE_UNAVAILABLE),      // 고객센터 기준값이 없음
    INQUIRY_NOT_FOUND(HttpStatus.NOT_FOUND),               // 없거나 남의 문의 (구분하지 않음)
    INQUIRY_INPUT_INVALID(HttpStatus.BAD_REQUEST),
    INQUIRY_PHOTO_INVALID(HttpStatus.BAD_REQUEST),         // reason과 photoIndex
    INQUIRY_PHOTO_BUSY(HttpStatus.SERVICE_UNAVAILABLE),
    INQUIRY_REQUEST_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE),
    INQUIRY_CLOSED(HttpStatus.CONFLICT),                   // 끝났거나 이어 묻기 기간이 지남. 새 문의로 (CL-57 A)
    INQUIRY_STATE_CONFLICT(HttpStatus.CONFLICT),
    CODE_INVALID(HttpStatus.BAD_REQUEST),                  // 비회원 문의: 인증번호가 틀림 (CL-221 A)
    CODE_EXPIRED(HttpStatus.GONE),                         // 끝났거나 새 번호로 바뀜, 다른 브라우저에서 받은 번호
    GUEST_CODE_LOCKED(HttpStatus.LOCKED),                        // 여러 번 틀려 잠김. 주인은 본인인증으로 연다 (CL-227 수정 A)
    CODE_DAILY_LIMIT(HttpStatus.TOO_MANY_REQUESTS),        // 하루 문자나 접수 수를 넘음
    GUEST_TRY_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS), // 한 접속 주소에서 너무 많이 시도함
    GUEST_ACCESS_EXPIRED(HttpStatus.UNAUTHORIZED),         // 비회원이 문의를 볼 수 있는 시간이 끝남
    RECOVERY_MISMATCH(HttpStatus.BAD_REQUEST),             // 본인인증이 신청인과 다름. 무엇이 다른지 알리지 않음
    LEGAL_IDENTITY_REQUIRED(HttpStatus.CONFLICT),          // 본인이나 대리권을 확인하기 전에 요구를 들어주려 함 (CL-222 A)
    INQUIRY_RESTRICTED(HttpStatus.FORBIDDEN),              // 문의 쓰기 제재
    QUESTION_NOT_FOUND(HttpStatus.NOT_FOUND),              // 상품 Q&A
    QUESTION_ANSWERED(HttpStatus.CONFLICT),                // 답변이 달려 고칠 수 없음
    QUESTION_DAILY_LIMIT(HttpStatus.TOO_MANY_REQUESTS),    // 하루 질문 수
    FAQ_NOT_FOUND(HttpStatus.NOT_FOUND),
    REVIEW_NOT_OPEN(HttpStatus.SERVICE_UNAVAILABLE),       // 상품평 기준값(REVIEW_POLICY)이 없거나 틀려 그 기능을 열 수 없음
    REVIEW_NOT_FOUND(HttpStatus.NOT_FOUND),                // 없거나 볼 수 없거나 남의 상품평 (구분하지 않음)
    REVIEW_NOT_WRITABLE(HttpStatus.CONFLICT),              // 배송 완료 전, 남은 수량 없음. reason으로 구분
    REVIEW_PERIOD_ENDED(HttpStatus.CONFLICT),              // 쓰거나 고칠 기간이 지남
    REVIEW_ALREADY_WRITTEN(HttpStatus.CONFLICT),           // 주문 상품 하나에 상품평 하나. 지운 것도 셈 (PM-123 A)
    REVIEW_INPUT_INVALID(HttpStatus.BAD_REQUEST),          // 별점, 글 길이, 사이즈 체감, 신고 사유
    REVIEW_PHOTO_INVALID(HttpStatus.BAD_REQUEST),          // 사진의 형식, 크기, 픽셀, 장수. reason과 photoIndex
    REVIEW_PHOTO_BUSY(HttpStatus.SERVICE_UNAVAILABLE),     // 사진 검사가 밀려 차례를 받지 못함. 잠시 뒤 다시
    REVIEW_REQUEST_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE), // 사진이 든 요청 전체가 한도를 넘음 (본문을 읽기 전)
    REVIEW_STATE_CONFLICT(HttpStatus.CONFLICT),            // 지금 상태에서 할 수 없는 처리
    REVIEW_OBJECTION_PENDING(HttpStatus.CONFLICT),         // 처리하지 않은 이의가 있어 다른 길로 끝낼 수 없음 (AD-56 조건 2)
    REVIEW_REPLY_SAME_ADMIN(HttpStatus.CONFLICT),          // 답글을 쓰거나 고친 관리자는 그 답글의 신고를 처리하지 못함 (PM-431 A)
    REVIEW_OBJECTION_SAME_ADMIN(HttpStatus.CONFLICT),      // 숨겼거나 그 신고를 인정한 관리자는 이의를 판단하지 못함 (PM-433 A)
    REVIEW_OBJECTION_NOT_ALLOWED(HttpStatus.CONFLICT),     // 이의를 낼 수 없음. reason으로 구분
    REVIEW_HOLD_REMAINS(HttpStatus.CONFLICT),              // 숨길 까닭이 남아 다시 보일 수 없음. holds에 까닭
    REVIEW_ALREADY_REPORTED(HttpStatus.CONFLICT),          // 같은 내용을 이미 신고함 (PM-410 A)
    REVIEW_SELF_REACTION(HttpStatus.CONFLICT),             // 자기 상품평에 신고·도움돼요
    SUPPLIER_NOT_FOUND(HttpStatus.NOT_FOUND),              // 협력사가 없음 (4차 핵심)
    SUPPLIER_INPUT_INVALID(HttpStatus.BAD_REQUEST),        // 협력사 값이 틀림
    SUPPLIER_STATE_CONFLICT(HttpStatus.CONFLICT),          // 지금 거래 상태에서 할 수 없음
    PURCHASE_ORDER_NOT_FOUND(HttpStatus.NOT_FOUND),        // 발주, 발주서 판, 발주 변경이 없음
    PURCHASE_ORDER_INPUT_INVALID(HttpStatus.BAD_REQUEST),  // 발주 값이 틀림
    PURCHASE_ORDER_NOT_OPENED(HttpStatus.BAD_REQUEST),     // 처음에 열지 않은 값 (외화, 임가공, 선급, 자재 발주 등, WC-435 A)
    PURCHASE_ORDER_STATE_CONFLICT(HttpStatus.CONFLICT),    // 지금 상태에서 할 수 없음. 문구에 까닭
    PURCHASE_ORDER_NOT_WRITER(HttpStatus.FORBIDDEN),       // 쓴 사람만 고칠 수 있음 (WC-415 조건 15)
    PURCHASE_ORDER_SELF_APPROVAL(HttpStatus.CONFLICT),     // 내가 쓴 발주나 내가 올린 변경은 결재할 수 없음 (WC-415 A)
    PURCHASE_ORDER_TERMS_MISSING(HttpStatus.CONFLICT),     // 발주서에 빠진 필수 조건. missing에 칸 목록
    PURCHASE_ORDER_CHANGE_STALE(HttpStatus.CONFLICT),      // 변경을 올린 뒤 발주가 바뀌어 앞 값이 다름
    RECEIPT_NOT_FOUND(HttpStatus.NOT_FOUND),               // 입고 작업, 입고 줄, 검수가 없음
    RECEIPT_INPUT_INVALID(HttpStatus.BAD_REQUEST),         // 입고·검수 값이 틀림
    RECEIPT_STATE_CONFLICT(HttpStatus.CONFLICT),           // 지금 작업 상태에서 할 수 없음
    RECEIPT_ALREADY_OPEN(HttpStatus.CONFLICT),             // 같은 입고 예정에 끝나지 않은 입고가 있음. receiptNo에 그 번호
    RECEIPT_QTY_EXCEEDED(HttpStatus.CONFLICT),             // 예정보다 많이 받거나 받은 것보다 많이 검수함
    PRODUCT_ALERT_NOT_SOLD_OUT(HttpStatus.CONFLICT),       // 재입고 알림: 지금 살 수 있거나 아직 팔지 않는 사이즈 (3차)
    PRODUCT_ALERT_ALREADY_ON_SALE(HttpStatus.CONFLICT),    // 발매 알림: 이미 판매를 시작한 컬러 (3차)
    MERGE_NOT_FOUND(HttpStatus.NOT_FOUND),                 // 병합 신청이 없음 (2차)
    MERGE_NOT_ALLOWED(HttpStatus.CONFLICT),                // 지금은 합칠 수 없음. reason 칸에 까닭 (C-317 A, C-327 A, C-337 B)
    MERGE_EVIDENCE_INVALID(HttpStatus.BAD_REQUEST),        // 병합 증빙의 종류, 크기, 가리지 않은 주민등록번호 (C-338 A)
    MERGE_PREVIEW_CHANGED(HttpStatus.CONFLICT),            // 미리 본 것과 지금이 다름. 다시 보고 승인 (C-327 A, C-337 B)
    EVIDENCE_EXTENSION_CONFLICT(HttpStatus.CONFLICT),      // 증빙 보관 연장: 횟수, 상태, 자기 승인 (C-343 A, C-350 A)
    EMPLOYEE_NOT_OPEN(HttpStatus.CONFLICT),                // 임직원 인증을 아직 열지 않음: 본인 사용 동의 글이 없음 (C-336 조건부 A)
    EMPLOYEE_EMAIL_NOT_ALLOWED(HttpStatus.BAD_REQUEST),    // 회사 이메일 목록에 없는 주소 (C-332 A)
    EMPLOYEE_EMAIL_IN_USE(HttpStatus.CONFLICT),            // 다른 계정이 쓴 회사 이메일
    EMPLOYEE_TERMS_REQUIRED(HttpStatus.CONFLICT),          // 동의하지 않았거나 글이 바뀜
    EMPLOYEE_CODE_INVALID(HttpStatus.BAD_REQUEST),
    EMPLOYEE_CODE_EXPIRED(HttpStatus.BAD_REQUEST),
    EMPLOYEE_VERIFICATION_BLOCKED(HttpStatus.CONFLICT),    // 자격을 확인하는 중이거나 거짓 인증·강제 취소로 끝난 회원 (C-351 A)
    EMPLOYEE_STATE_CONFLICT(HttpStatus.CONFLICT),          // 임직원이 아니거나 이미 정한 기록
    EMPLOYEE_SELF_DECISION(HttpStatus.CONFLICT),           // 올린 관리자가 정하려 함
    EMPLOYEE_TERMINATION_NOT_FOUND(HttpStatus.NOT_FOUND),
    WISHLIST_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND),         // 찜하지 않은 상품의 가격 알림 (C-406 A)
    PRICE_ALERT_NOT_AVAILABLE(HttpStatus.CONFLICT),        // 찜할 때의 값을 몰라 가격 알림을 켤 수 없음
    MARKETING_CONSENT_REQUIRED(HttpStatus.CONFLICT),       // 이메일 광고 수신 동의가 먼저 필요함
    UNSUBSCRIBE_LINK_INVALID(HttpStatus.BAD_REQUEST),      // 수신거부 링크가 끝났거나 맞지 않음 (C-268 A)
    CART_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND),             // 장바구니에 없거나 남의 줄 (2차)
    CART_FULL(HttpStatus.CONFLICT),                        // 장바구니 줄 수가 한도에 닿음. limit 칸에 한도 (2차)
    CART_QTY_EXCEEDED(HttpStatus.CONFLICT),                // 한 상품의 수량이 한도를 넘음. limit 칸에 한도 (2차)
    PRODUCT_ALERT_LIMIT_EXCEEDED(HttpStatus.CONFLICT),     // 재입고 신청이 회원당 한도에 닿음. limit 칸에 한도 (3차)
    // 회원 제재 (2차 회원, C-314 A, C-315 A)
    SANCTION_NOT_FOUND(HttpStatus.NOT_FOUND),              // 회원이나 제재가 없음
    SANCTION_INPUT_INVALID(HttpStatus.BAD_REQUEST),        // 제재 입력값이 틀림
    SANCTION_STATE_CONFLICT(HttpStatus.CONFLICT),          // 지금 상태에서 할 수 없음
    SANCTION_SELF_APPROVAL(HttpStatus.CONFLICT),           // 요청한 관리자는 승인할 수 없음
    MEMBER_RESTRICTED(HttpStatus.FORBIDDEN),               // 이용이 제한된 회원의 요청
    SUPPLY_NOT_FOUND(HttpStatus.NOT_FOUND),                // 운영자재 품목, 현재고, 원장이 없음 (4차)
    SUPPLY_INPUT_INVALID(HttpStatus.BAD_REQUEST),          // 운영자재 값이 틀림
    SUPPLY_STATE_CONFLICT(HttpStatus.CONFLICT),            // 이미 사용 중, 같은 규격의 박스가 사용 중, 장부가 바뀜, 재고가 0보다 작아짐
    PURCHASE_LEDGER_STATE_CONFLICT(HttpStatus.CONFLICT),   // 매입 원장을 지금 정정하거나 지급에 담을 수 없음. ledgers에 그 줄
    PRODUCTION_RECORD_NOT_FOUND(HttpStatus.NOT_FOUND),     // 납기 확인, 검품, 견본, 발주가 없음 (4차 생산)
    PRODUCTION_RECORD_INPUT_INVALID(HttpStatus.BAD_REQUEST),
    PRODUCTION_RECORD_STATE_CONFLICT(HttpStatus.CONFLICT), // 지금 상태에서 할 수 없음
    PRODUCTION_PLAN_NOT_FOUND(HttpStatus.NOT_FOUND),       // 생산 계획, 시즌 계획, 목표 원가가 없음 (4차 생산)
    PRODUCTION_PLAN_INPUT_INVALID(HttpStatus.BAD_REQUEST), // 생산 계획 값이 틀림
    PRODUCTION_PLAN_STATE_CONFLICT(HttpStatus.CONFLICT),   // 지금 상태에서 할 수 없음
    PRODUCTION_PLAN_SELF_APPROVAL(HttpStatus.CONFLICT),    // 마지막으로 고친 사람은 승인할 수 없음 (WC-415 A)
    VENDOR_RETURN_NOT_FOUND(HttpStatus.NOT_FOUND),         // 업체 반품이 없음 (4차 대금)
    VENDOR_RETURN_INPUT_INVALID(HttpStatus.BAD_REQUEST),   // 업체 반품 값이 틀림
    VENDOR_RETURN_STATE_CONFLICT(HttpStatus.CONFLICT),     // 지금 상태에서 할 수 없거나 남은 수량·금액을 넘음
    VENDOR_RETURN_SELF_APPROVAL(HttpStatus.CONFLICT),      // 작성한 사람은 승인할 수 없음 (WC-411 A)
    SUPPLIER_BANK_ACCOUNT_NOT_FOUND(HttpStatus.NOT_FOUND), // 협력사 지급 계좌가 없음 (4차, WC-428 C)
    SUPPLIER_BANK_ACCOUNT_INPUT_INVALID(HttpStatus.BAD_REQUEST), // 계좌 값이 틀림. 정해 둔 시연용 번호가 아님
    SUPPLIER_BANK_ACCOUNT_STATE_CONFLICT(HttpStatus.CONFLICT), // 지금 계좌 상태에서 할 수 없음. 지급에 적힌 계좌가 승인 상태가 아님
    SUPPLIER_ACCOUNT_PROOF_MISMATCH(HttpStatus.CONFLICT),  // 계좌나 지급이 승인한 때와 다르거나 승인 기록이 없음 (4차, WC-457 A)
    PROOF_KEY_MISSING(HttpStatus.SERVICE_UNAVAILABLE),     // 확인 값의 비밀키가 서버에 없음
    SUPPLIER_BANK_ACCOUNT_SELF_APPROVAL(HttpStatus.CONFLICT), // 등록, 확인, 승인은 서로 다른 세 사람
    SUPPLIER_BANK_ACCOUNT_NUMBER_MISMATCH(HttpStatus.CONFLICT), // 불러 준 번호가 등록한 번호와 다름. triesLeft에 남은 횟수
    INSPECTION_DECISION_CONFLICT(HttpStatus.CONFLICT),     // 검수 대금 판단: 남은 수량을 넘거나, 이미 담긴 지급의 근거를 없앰 (WC-440 A)
    PAYABLE_EVIDENCE_TAMPERED(HttpStatus.CONFLICT),        // 보관한 은행 증빙이 받을 때의 지문과 다름. 열지 않는다 (WC-452 A)
    SUPPLIER_PAYMENT_NOT_FOUND(HttpStatus.NOT_FOUND),      // 협력사 지급 건이 없음 (4차 대금)
    SUPPLIER_PAYMENT_INPUT_INVALID(HttpStatus.BAD_REQUEST),// 지급 값이 틀림
    SUPPLIER_PAYMENT_STATE_CONFLICT(HttpStatus.CONFLICT),  // 지금 지급 상태에서 할 수 없음
    SUPPLIER_PAYMENT_SELF_APPROVAL(HttpStatus.CONFLICT),   // 지급을 요청한 사람은 승인, 송금, 완료 확인을 할 수 없음 (WC-436 A)
    SUPPLIER_PAYMENT_AMOUNT_CHANGED(HttpStatus.CONFLICT),  // 화면에서 본 공급가액과 다름. supplyAmt에 지금 값
    EXCHANGE_RATE_NOT_FOUND(HttpStatus.NOT_FOUND),         // 환율 행이 없음 (4차 해외 조달)
    EXCHANGE_RATE_INPUT_INVALID(HttpStatus.BAD_REQUEST),   // 환율 값이 틀림
    EXCHANGE_RATE_STATE_CONFLICT(HttpStatus.CONFLICT),     // 기간이 겹치거나, 이미 정정·확인했거나, 넣은 사람이 확인하려 함
    EXCHANGE_RATE_NOT_READY(HttpStatus.CONFLICT),          // 그날 쓸 확인된 환율이 없음
    CARGO_SHIPMENT_NOT_FOUND(HttpStatus.NOT_FOUND),        // 선적이 없음 (4차 해외 조달)
    CARGO_SHIPMENT_INPUT_INVALID(HttpStatus.BAD_REQUEST),  // 선적·통관 입력이 틀림
    CARGO_SHIPMENT_STATE_CONFLICT(HttpStatus.CONFLICT),    // 지금 할 수 없음 (통관을 끝냄, 같은 B/L, 확정 전 발주)
    CARGO_SHIPMENT_QTY_EXCEEDED(HttpStatus.CONFLICT),      // 입고 예정보다 많이 실음
    CARGO_CUSTOMS_MISMATCH(HttpStatus.CONFLICT),           // 상품별 관세 합계가 신고필증과 다름 (응답에 차이)
    LANDED_COST_CHARGE_NOT_FOUND(HttpStatus.NOT_FOUND),    // 부대비 청구가 없음
    LANDED_COST_CHARGE_INPUT_INVALID(HttpStatus.BAD_REQUEST), // 부대비 청구 입력이 틀림
    CARGO_LOSS_CLAIM_NOT_FOUND(HttpStatus.NOT_FOUND),      // 운송 손실 청구가 없음 (4차, WC-453 A)
    CARGO_LOSS_CLAIM_INPUT_INVALID(HttpStatus.BAD_REQUEST),
    CARGO_LOSS_CLAIM_STATE_CONFLICT(HttpStatus.CONFLICT),  // 지금 상태에서 할 수 없음, 자기 승인
    LANDED_COST_CHARGE_STATE_CONFLICT(HttpStatus.CONFLICT), // 이미 나눴거나 취소한 청구
    LANDED_COST_CHARGE_DUPLICATE(HttpStatus.CONFLICT),     // 같은 업체·종류·증빙을 두 번 넣음
    DICTIONARY_NOT_FOUND(HttpStatus.NOT_FOUND),            // 검색 사전, 금칙어 (IM-1421 A)
    DICTIONARY_DUPLICATE(HttpStatus.CONFLICT),             // 같은 말이 쓰이거나 승인을 기다림. id
    BANNED_WORD_FOUND(HttpStatus.BAD_REQUEST),             // 상품평·답글·상품 Q&A에 쓸 수 없는 말. words
    MEDIA_USAGE_NOT_FOUND(HttpStatus.NOT_FOUND),           // 사진을 쇼핑몰 밖에 쓴 기록 (PC-405 A)
    MEDIA_USAGE_NOT_ALLOWED(HttpStatus.CONFLICT),          // 계약이나 동의가 끝난 사진
    POLICY_VALUE_INVALID(HttpStatus.BAD_REQUEST);          // 정책값 형식·허용 범위를 벗어남 (CM-17 A, CM-56 A)

    private final HttpStatus status;

    ErrorCode(HttpStatus status) {
        this.status = status;
    }

    public HttpStatus status() {
        return status;
    }
}
