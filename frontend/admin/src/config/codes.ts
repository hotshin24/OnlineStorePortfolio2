// 관리자 화면의 코드 한글 이름 (관리자 02). 값과 이름은 설계 원본(tools/pdfgen ord·pay·dlv·sys·cols data.py CODES)에서 옮겼다.
// 설계 코드 값을 바꾸면 여기도 고친다. 배송 장소·공동현관 출입 방법은 회원 공통코드(cols/data.py) 이름.

export type CodeList = readonly (readonly [string, string])[];

/** ORDER_STATUS_CD */
export const ORDER_STATUS: CodeList = [
  ["PAYMENT_PENDING", "결제 대기"],
  ["PAYMENT_EXPIRED", "결제 만료"],
  ["GIFT_ACCEPT_PENDING", "선물 수락 대기"],
  ["PAID", "결제 완료"],
  ["SHIPMENT_REQUESTED", "출고 준비"],
  ["PARTIALLY_SHIPPED", "부분 배송"],
  ["SHIPPED", "배송 중"],
  ["DELIVERED", "배송 완료"],
  ["COMPLETED", "완료"],
  ["ALL_CANCELED", "전체 취소"],
  ["ALL_RETURNED", "전체 반품"],
  ["CANCELED_RETURNED", "취소·반품 종료"],
];

/** ORDER_ITEM_STATUS_CD */
export const ORDER_ITEM_STATUS: CodeList = [
  ["PAYMENT_PENDING", "결제 대기"],
  ["PAYMENT_EXPIRED", "결제 만료"],
  ["GIFT_ACCEPT_PENDING", "선물 수락 대기"],
  ["PAID", "결제 완료"],
  ["SHIPMENT_REQUESTED", "출고 요청"],
  ["SHIPPED", "출고"],
  ["DELIVERED", "배송 완료"],
  ["PURCHASE_CONFIRMED", "구매 확정"],
  ["CANCELED", "취소 완료"],
  ["RETURNED", "반품 완료"],
];

/** STATUS_CHANGE_REASON_CD */
export const ITEM_STATUS_REASON: CodeList = [
  ["ORDER_CREATED", "주문 생성"],
  ["PAYMENT_APPROVED", "결제 승인"],
  ["PAYMENT_TIMEOUT", "결제 기한 경과"],
  ["PAYMENT_FAILED", "결제 시도 상한 도달"],
  ["REPLACED_BY_NEW_ORDER", "새 주문으로 대체"],
  ["GIFT_ACCEPTED", "선물 수락"],
  ["GIFT_TIMEOUT", "선물 입력 기한 경과"],
  ["GIFT_REJECTED", "선물 거절"],
  ["SHIPMENT_REQUESTED", "출고 요청 생성"],
  ["OUT_OF_STOCK_CANCELED", "결품 취소"],
  ["DELIVERY_UPDATE", "배송 상태 반영"],
  ["CUSTOMER_ACTION", "고객 처리"],
  ["AUTO_CONFIRMATION", "자동 구매 확정"],
  ["CLAIM_COMPLETED", "클레임 완료"],
  ["CORRECTION", "정정"],
  ["ADMIN_ACTION", "관리자 처리"],
  ["OTHER", "기타"],
];

/** HOLD_REASON_CD */
export const HOLD_REASON: CodeList = [
  ["RESALE_SUSPECTED", "재판매 의심"],
  ["PAYMENT_REVIEW", "결제 확인 필요"],
  ["ADDRESS_CHECK", "배송지 확인 필요"],
  ["CUSTOMER_REQUEST", "고객 요청"],
  ["OTHER", "기타"],
];

/** HOLD_RELEASE_REASON_CD */
export const HOLD_RELEASE_REASON: CodeList = [
  ["REVIEW_CLEARED", "확인 완료"],
  ["CUSTOMER_REQUEST_REVOKED", "고객 요청 철회"],
  ["ORDER_CLOSED", "주문 종료로 자동 해제"],
  ["OTHER", "기타"],
];

/** REQUESTER_TYPE_CD */
export const REQUESTER_TYPE: CodeList = [
  ["ORDERER", "주문자"],
  ["RECIPIENT", "수령인"],
  ["GIFT_RECIPIENT", "선물 받는 사람"],
  ["ADMIN", "관리자 판단"],
  ["SYSTEM", "시스템"],
];

/** REQUEST_CHANNEL_CD */
export const REQUEST_CHANNEL: CodeList = [
  ["CUSTOMER_SCREEN", "고객 화면"],
  ["PHONE", "전화"],
  ["INQUIRY", "1:1 문의"],
  ["CHAT", "채팅"],
  ["INTERNAL", "내부"],
  ["EMAIL", "이메일"],
];

/** REQUESTER_VERIFICATION_METHOD_CD */
export const IDENTITY_CHECK_METHOD: CodeList = [
  ["LOGIN_SESSION", "로그인 세션"],
  ["MOBILE_IDENTITY_VERIFICATION", "휴대폰 본인인증"],
  ["VERIFICATION_CODE", "인증번호 문자"],
  ["ORDER_INFO_MATCH", "주문 정보 대조"],
  ["NONE", "없음"],
];

/** DELIVERY_FEE_DISCOUNT_REASON_CD */
export const DELIVERY_FEE_DISCOUNT_REASON: CodeList = [
  ["FREE_THRESHOLD", "무료배송 기준 충족"],
  ["COUPON", "무료배송 쿠폰"],
  ["PROMOTION", "프로모션"],
  ["GRADE_BENEFIT", "등급 무료배송"],
];

/** REMOTE_AREA_CD */
export const REMOTE_AREA: CodeList = [
  ["NONE", "해당 없음"],
  ["JEJU", "제주"],
  ["ISLAND_MOUNTAIN", "도서산간 (제주 외)"],
];

/** PAYMENT_DISPLAY_STATUS_CD */
export const PAYMENT_DISPLAY_STATUS: CodeList = [
  ["UNPAID", "미결제"],
  ["CHECKING", "확인 중"],
  ["FAILED", "결제 실패"],
  ["EXPIRED", "결제 기한 만료"],
  ["REFUND_PENDING", "환불 처리 중"],
  ["REFUNDED", "전체 환불"],
  ["PARTIALLY_REFUNDED", "부분 환불"],
  ["PAID", "결제 완료"],
];

/** 환불 진행 (환불화면 승인 조건 ⑦): 서버가 환불 요청과 PG 취소 상태를 합쳐 하나로 준다 */
export const REFUND_STATE: CodeList = [["REQUESTED", "요청"], ["PROCESSING", "처리 중"], ["SUCCEEDED", "완료"], ["FAILED", "실패"], ["UNKNOWN", "결과 미확인"], ["ON_HOLD", "확인 필요"]];

/** REFUND_REQUEST_STATUS_CD */
export const REFUND_REQUEST_STATUS: CodeList = [
  ["REQUESTED", "요청"],
  ["PROCESSING", "처리 중"],
  ["COMPLETED", "완료"],
  ["PARTIALLY_FAILED", "일부 실패"],
  ["ON_HOLD", "보류"],
  ["FAILED", "실패"],
];

/** PAYMENT_REFUND_REASON_CD */
export const PAYMENT_REFUND_REASON: CodeList = [
  ["AMOUNT_MISMATCH_AUTO_CANCEL", "금액 불일치 자동 취소"],
  ["ABNORMAL_APPROVAL_AUTO_CANCEL", "이상 승인 자동 취소"],
  ["LATE_DEPOSIT_REFUND", "만료 뒤 입금 환불"],
  ["CHARGEBACK", "차지백 인용"],
  ["PG_CONSOLE_CANCEL", "PG 관리자 화면 취소 들여오기"],
  ["CUSTOMER_WITHDRAWAL_REFUND", "고객 취소·청약철회 환불"],
  ["OUT_OF_STOCK_REFUND", "결품 환불"],
  ["MANUAL_ADJUSTMENT", "운영자 조정"],
];

/** PAYMENT_METHOD_CD */
export const PAYMENT_METHOD: CodeList = [
  ["CARD", "카드"],
  ["ONE_CLICK", "원클릭 (저장 카드)"],
  ["EASY_PAY", "간편결제"],
  ["VIRTUAL_ACCOUNT", "가상계좌"],
  ["ACCOUNT_TRANSFER", "계좌이체"],
  ["MOBILE_PHONE", "휴대폰 결제"],
  ["GIFT_CERTIFICATE", "외부 상품권"],
];

/** SHIPMENT_REQUEST_STATUS_CD */
export const SHIPMENT_REQUEST_STATUS: CodeList = [
  ["WAITING_AVAILABLE_DATE", "출고 가능일 대기"],
  ["WAITING_PICKUP_ARRIVAL", "회수 도착 대기"],
  ["WAITING_STOCK", "재고 입고 대기"],
  ["READY", "출고 대기"],
  ["WAREHOUSE_WORKING", "창고 작업 중"],
  ["PARTIALLY_SHIPPED", "일부 출고"],
  ["SHIPPED", "출고 완료"],
  ["CANCELED", "취소"],
];

/** SHIPMENT_WAYBILL_STATUS_CD */
export const WAYBILL_STATUS: CodeList = [
  ["WAYBILL_ISSUED", "송장 발번"],
  ["PICKED_UP", "집화"],
  ["IN_TRANSIT", "이동 중"],
  ["OUT_FOR_DELIVERY", "배송 출발"],
  ["DELIVERED", "배송 완료"],
  ["DELIVERY_FAILED", "배송 실패 (부재 등)"],
  ["COURIER_RETURNING", "반송 중"],
  ["COURIER_RETURNED", "반송 완료"],
  ["LOST", "분실"],
  ["WAYBILL_CANCELED", "송장 취소"],
];

/** SHIPMENT_STATUS_CD */
export const SHIPMENT_STATUS: CodeList = [
  ["AWAITING_DISPATCH", "출발 대기"],
  ["SHIPPED", "출고 (창고 출발)"],
  ["IN_TRANSIT", "배송 중"],
  ["PARTIALLY_DELIVERED", "일부 배송 완료"],
  ["DELIVERED", "배송 완료"],
  ["COURIER_RETURNING", "반송 중"],
  ["COURIER_RETURNED", "반송 완료"],
  ["LOST", "분실"],
  ["CLOSED_MIXED", "혼합 종결"],
  ["CANCELED_BEFORE_DISPATCH", "출발 전 취소"],
  ["DISPATCH_VOIDED", "출고 확정 무효"],
];

/** ACCESS_REASON_CD */
export const ACCESS_REASON: CodeList = [
  ["CUSTOMER_INQUIRY", "고객 문의 응대"],
  ["ORDER_DELIVERY", "주문·배송 처리"],
  ["CLAIM", "취소·교환·반품·환불 처리"],
  ["FRAUD_CHECK", "부정 이용 확인"],
  ["LEGAL_REQUEST", "법령에 따른 제공 요청"],
  ["MARKETING", "마케팅 대상 추출"],
  ["SYSTEM_OPERATION", "장애 대응·시스템 운영"],
  ["DATA_SUBJECT_REQUEST", "정보주체 권리 요청 처리"],
  ["OTHER", "기타"],
];

/** SALES_CHANNEL_CD */
export const SALES_CHANNEL: CodeList = [
  ["PC", "PC"],
  ["MOBILE_WEB", "모바일 웹"],
  ["APP", "앱"],
];

/** DELIVERY_PLACE_CD */
export const DELIVERY_PLACE: CodeList = [
  ["DOOR", "문 앞"],
  ["SECURITY_OFFICE", "경비실"],
  ["PARCEL_LOCKER", "택배함"],
  ["IN_PERSON", "직접 수령"],
  ["OTHER", "기타"],
];

/** ENTRANCE_ACCESS_METHOD_CD */
export const ENTRANCE_ACCESS_METHOD: CodeList = [
  ["PASSWORD", "공동현관 비밀번호"],
  ["CALL_SECURITY", "경비실 호출"],
  ["FREE_ACCESS", "자유 출입"],
  ["OTHER", "기타"],
];

/** 알림 NOTIFICATION_CHANNEL (ntf/data.py) */
export const NOTIFICATION_CHANNEL: CodeList = [
  ["ALIMTALK", "카카오 알림톡"],
  ["SMS", "문자 (SMS)"],
  ["LMS", "문자 (LMS)"],
  ["EMAIL", "이메일"],
  ["APP_PUSH", "앱 푸시"],
];

/** 알림 NOTIFICATION_SEND_STATUS (ntf/data.py) */
export const NOTIFICATION_SEND_STATUS: CodeList = [
  ["PENDING", "대기"],
  ["SENDING", "발송 중"],
  ["ACCEPTED", "접수"],
  ["DELIVERED", "도달"],
  ["FAILED", "실패"],
  ["SUPPRESSED", "발송 안 함"],
  ["CANCELED", "취소"],
];

/** 알림 NOTIFICATION_FAILURE_REASON (ntf/data.py) */
export const NOTIFICATION_FAILURE_REASON: CodeList = [
  ["CHANNEL_UNAVAILABLE", "수신 채널 사용 불가"],
  ["RECIPIENT_INVALID", "수신처 없음·오류"],
  ["RECIPIENT_REJECTED", "수신 거부"],
  ["TEMPORARY_ERROR", "일시 오류"],
  ["VENDOR_ERROR", "업체 오류"],
  ["OTHER", "기타"],
];

/** 알림 NOTIFICATION_TYPE (ntf/data.py) */
export const NOTIFICATION_TYPE: CodeList = [
  ["ORD_ORDER_RECEIPT", "청약 수신 확인 통지"],
  ["ORD_CONTRACT_DOCUMENT", "계약 서면 교부"],
  ["ORD_SUPPLY_DIFFICULTY", "공급 곤란 통지"],
  ["DLV_SHIPPED", "출고 안내"],
  ["DLV_OUT_FOR_DELIVERY", "배송 출발 안내"],
  ["DLV_DELIVERED", "배송 완료 안내"],
  ["DLV_DELAYED", "배송 지연 안내"],
  ["PAY_ABNORMAL_APPROVAL_CANCELED", "이상 승인 자동 취소 안내"],
  ["PAY_REFUND_COMPLETED", "환불 완료 안내"],
  ["PAY_REFUND_ACCOUNT_REQUEST", "환불 계좌 요청"],
  ["ORD_SUPPLY_DEADLINE_ALERT", "공급 기한 감시 관리자 알림"],
  ["PAY_MONITOR_ALERT", "결제 감시 관리자 알림"],
  ["SYS_BATCH_MONITOR_ALERT", "배치 감시 알림"],
  ["SYS_NOTIFICATION_FINAL_FAILURE_ALERT", "법정 통지 최종 실패 관리자 알림"],
  ["SYS_VERIFICATION_CODE", "인증번호 문자"],
  ["MBR_PASSWORD_RESET_LINK", "비밀번호 재설정 링크"],
  ["MBR_AD_CONSENT_RESULT", "광고 수신 동의·철회 처리 결과 통지"],
  ["SYS_PII_BREACH_NOTICE", "개인정보 유출 통지"], ["SYS_PII_BREACH_SUSPECTED", "개인정보 유출 의심 통지"],
  ["SYS_PII_BREACH_ADDITIONAL", "개인정보 유출 추가 통지"], ["SYS_PII_BREACH_NOT_LEAKED", "개인정보 유출 아님 통지"],
  ["DLV_DISPATCH_VOIDED", "출고 취소 안내"],
  ["ORD_RESALE_HOLD_ALERT", "재판매 의심 보류 관리자 알림"],
];

/** 관리자 14 알림 (ntf/data.py CODES) */
export const TEMPLATE_APPROVAL_STATUS: CodeList = [["DRAFT", "작성 중"], ["IN_REVIEW", "검수 중"], ["APPROVED", "승인"], ["REJECTED", "반려"]];
export const NOTIFICATION_SUPPRESS_REASON: CodeList = [
  ["AD_CONSENT_MISSING", "광고 수신 동의 없음"], ["NIGHT_CONSENT_MISSING", "야간 광고 동의 없음"], ["TOPIC_SETTING_OFF", "주제 설정 꺼짐"],
  ["APP_PUSH_OFF", "앱 알림 꺼짐"], ["RECIPIENT_MISSING", "수신처 없음"], ["BUSINESS_CONDITION_GONE", "업무 조건 사라짐"], ["DORMANT_MEMBER", "휴면 회원"],
];
export const NOTIFICATION_RECIPIENT_TYPE: CodeList = [["MEMBER", "회원"], ["GUEST_ORDERER", "비회원 주문자"], ["GIFT_RECIPIENT", "선물 받는 사람"], ["ADMIN", "관리자"]];

/** 관리자 14 배치 (bat/data.py CODES) */
export const BATCH_RUN_STATUS: CodeList = [
  ["RUNNING", "실행 중"], ["SUCCEEDED", "성공"], ["PARTIALLY_FAILED", "일부 실패"], ["FAILED", "실패"], ["ABORTED", "중단"], ["SKIPPED", "건너뜀"],
];
export const EXECUTION_TRIGGER: CodeList = [["SCHEDULED", "정기"], ["MANUAL", "수동"], ["RERUN", "재실행"]];
export const EXECUTION_MEANS: CodeList = [["APPLICATION", "앱 배치"], ["DB_EVENT", "DB 이벤트"]];

/** 코드 → 이름 (모르는 값은 코드 그대로) */
/** 관리자 03 결제 (설계 pay/data.py CODES) */
/** PAYMENT_STATUS_CD */
export const PAYMENT_STATUS: CodeList = [
  ["READY", "준비 (미결제)"],
  ["AUTHENTICATED", "인증 완료 (미결제)"],
  ["WAITING_DEPOSIT", "입금 대기 (미결제)"],
  ["APPROVED", "승인 (결제 완료)"],
  ["FAILED", "실패 (결제 실패)"],
  ["UNKNOWN", "결과 불명 (확인 중)"],
  ["EXPIRED", "만료 (결제 기한 경과)"],
];

/** PAYMENT_PURPOSE_CD */
export const PAYMENT_PURPOSE: CodeList = [
  ["ORDER", "주문 결제"],
  ["ADDITIONAL", "추가 결제"],
];

/** PAYMENT_FAILURE_REASON_CD */
export const PAYMENT_FAILURE_REASON: CodeList = [
  ["USER_ABORTED", "고객 중단"],
  ["PG_DECLINED", "PG·카드사 거절"],
  ["AUTHENTICATION_FAILED", "인증 실패"],
  ["SAVED_CARD_INVALID", "저장 카드 사용 불가"],
  ["CARRIER_LIMIT_EXCEEDED", "통신사 한도 초과"],
  ["AMOUNT_MISMATCH", "금액 불일치"],
  ["FDS_BLOCKED", "부정 결제 차단"],
  ["ATTEMPT_LIMIT_EXCEEDED", "시도 한도 초과"],
  ["MINOR_LIMIT_EXCEEDED", "미성년 월 한도 초과"],
  ["PAYMENT_METHOD_MISMATCH", "조건 결제 수단 불일치"],
  ["DUPLICATE_PAYMENT", "이미 결제된 주문"],
  ["DEPOSIT_DEADLINE_PASSED", "입금 기한 경과"],
  ["APPROVAL_TIME_LIMIT_PASSED", "승인 제한 시간 경과"],
  ["ADDITIONAL_PAYMENT_TIMEOUT", "추가 결제 미완료 만료"],
  ["ORDER_EXPIRED", "주문 만료"],
  ["REPLACED_BY_NEW_ATTEMPT", "새 시도로 대체"],
  ["ADDITIONAL_PAYMENT_CAUSE_WITHDRAWN", "추가 결제 원인 철회"],
  ["PG_ERROR", "PG 오류"],
  ["OTHER", "기타"],
];


/** MANUAL_CHECK_REASON_CD (급한 순서, PYC-18 A) */
export const MANUAL_CHECK_REASON: CodeList = [
  ["DEPOSIT_CORRECTION", "은행 입금 정정"],
  ["DEPOSIT_AMOUNT_MISMATCH", "설정과 다른 입금 금액"],
  ["INQUIRY_LIMIT_EXCEEDED", "조회 한도 초과"],
  ["STATUS_MISMATCH", "PG 상태 불일치"],
  ["PG_CODE_UNMAPPED", "PG 코드 대응 없음"],
  ["PG_CONSOLE_CANCEL_CHECK_FAILED", "PG 관리자 화면 취소 들여오기 CHECK 위반"],
  ["ESCROW_REGISTRATION_FAILED", "에스크로 배송 등록 실패"],
  ["CUSTOMER_INQUIRY", "고객 문의"],
  ["OTHER", "기타"],
];

/** REFUND_MANUAL_CHECK_REASON_CD */
export const CANCEL_MANUAL_CHECK_REASON: CodeList = [
  ["RETRY_LIMIT_EXCEEDED", "재시도 한도 초과"],
  ["REFUND_DUE_APPROACHING", "환급 기한 임박"],
  ["OTHER", "기타"],
];

/** PAYMENT_REFUND_PROCESS_STATUS_CD */
export const CANCEL_PROCESS_STATUS: CodeList = [
  ["REQUESTED", "요청"],
  ["COMPLETED", "완료"],
  ["FAILED", "실패"],
  ["UNKNOWN", "결과 불명"],
];

/** REFUND_EXECUTION_REASON_CD */
export const PAYMENT_CANCEL_REASON: CodeList = [
  ["CLAIM_REFUND", "클레임 환불"],
  ["ORDER_CHANGE_ADJUSTMENT", "주문 변경 차액"],
  ["AMOUNT_MISMATCH_AUTO_CANCEL", "금액 불일치 자동 취소"],
  ["ABNORMAL_APPROVAL_AUTO_CANCEL", "이상 승인 자동 취소"],
  ["LATE_DEPOSIT_REFUND", "만료 뒤 입금 환불"],
  ["PG_CONSOLE_CANCEL", "PG 관리자 화면 취소 들여오기"],
  ["CHARGEBACK", "차지백 인용"],
  ["CUSTOMER_WITHDRAWAL_REFUND", "고객 취소·청약철회 취소"],
  ["OUT_OF_STOCK_REFUND", "결품 취소"],
  ["FDS_REVIEW_CANCEL", "FDS 검토 뒤 취소"],
  ["MANUAL_ADJUSTMENT", "운영자 조정"],
];

/** REFUND_METHOD_CD */
export const REFUND_METHOD: CodeList = [
  ["PG_CANCEL", "PG 취소"],
  ["BANK_TRANSFER", "계좌 송금"],
  ["DEPOSIT_CREDIT", "예치금 적립"],
  ["CHARGEBACK", "차지백 회수"],
];

/** REFUND_HOLD_REASON_CD */
export const REFUND_HOLD_REASON: CodeList = [
  ["ACCOUNT_REQUIRED", "환불 계좌 필요"],
  ["EXECUTION_UNKNOWN", "실행 결과 확인 대기"],
  ["DUE_BASE_UNCONFIRMED", "환급 기산일 미확정"],
  ["RECONCILIATION_REQUIRED", "금액 대사 필요"],
];

/** RESULT_CONFIRM_ROUTE_CD */
export const RESULT_CONFIRM_ROUTE: CodeList = [
  ["SYNC_RESPONSE", "동기 응답"],
  ["BROWSER_RETURN", "결제창 복귀"],
  ["WEBHOOK", "웹훅 뒤 조회"],
  ["RECONCILIATION_INQUIRY", "대사 뒤 조회"],
  ["PG_INQUIRY", "PG 조회"],
  ["INTERNAL_DECISION", "우리 판정"],
  ["MANUAL", "수동"],
];

/** PAYMENT_REFUND_STATUS_CD */
export const PAYMENT_CANCEL_STATUS: CodeList = [
  ["NONE", "취소 없음"],
  ["PARTIAL", "부분 취소"],
  ["FULL", "전액 취소"],
];

/** CARD_COMPANY_CD (회원 그룹 재사용) */
export const CARD_COMPANY: CodeList = [
  ["SHINHAN", "신한카드"],
  ["SAMSUNG", "삼성카드"],
  ["KB_KOOKMIN", "KB국민카드"],
  ["HYUNDAI", "현대카드"],
  ["LOTTE", "롯데카드"],
  ["HANA", "하나카드"],
  ["WOORI", "우리카드"],
  ["BC", "BC카드"],
  ["NH_NONGHYUP", "NH농협카드"],
  ["OTHER", "기타"],
];

/** CARD_TYPE_CD */
export const CARD_TYPE: CodeList = [
  ["CREDIT", "신용"],
  ["CHECK", "체크"],
  ["GIFT", "기프트"],
];

/** EASY_PAY_PROVIDER_CD */
export const EASY_PAY_PROVIDER: CodeList = [
  ["NAVER_PAY", "네이버페이"],
  ["KAKAO_PAY", "카카오페이"],
  ["TOSS_PAY", "토스페이"],
  ["PAYCO", "페이코"],
  ["SAMSUNG_PAY", "삼성페이"],
  ["APPLE_PAY", "애플페이"],
];

/** SETTLEMENT_METHOD_CD */
export const SETTLEMENT_METHOD: CodeList = [
  ["PG_SETTLEMENT", "PG 정산 (하위가맹)"],
  ["CARD_DIRECT", "카드사 직정산 (직가맹)"],
];

/** PAYMENT_WINDOW_TYPE_CD */
export const PAYMENT_WINDOW_TYPE: CodeList = [
  ["PG_INTEGRATED", "PG 통합 결제창"],
  ["DIRECT_CARD", "카드사 바로 호출"],
  ["DIRECT_EASY_PAY", "간편결제 바로 호출"],
  ["BILLING", "빌링 (창 없음)"],
];

/** PG_CD (1차는 토스 한 곳) */
export const PG: CodeList = [["TOSS_PAYMENTS", "토스페이먼츠"]];

/** 관리자 04 출고·배송 (설계 dlv/data.py CODES) */
/** SHIPMENT_REQUEST_REASON_CD (출고 요청 원인) */
export const REQUEST_REASON: CodeList = [
  ["ORDER", "주문 출고"],
  ["EXCHANGE_RESHIPMENT", "교환 재발송"],
  ["ACCIDENT_RESHIPMENT", "사고 재발송"],
  ["COURIER_RETURN_RESHIPMENT", "반송 재발송"],
  ["MISSING_ITEM_RESHIPMENT", "출고 누락 재발송"],
  ["REPAIR_RESHIPMENT", "수선 재발송"],
  ["NON_ORDER", "비주문 출고"],
  ["FREEBIE_FOLLOW_UP", "사은품 후속 발송"],
];

/** NON_ORDER_TYPE_CD 비주문 출고 유형 (설계 dlv/data.py, DC-42 A). 보상품은 클레임과 함께 2차라 등록 화면에서는 고를 수 없다 */
export const NON_ORDER_TYPE: CodeList = [
  ["SPONSORSHIP", "협찬"],
  ["EMPLOYEE_SAMPLE", "임직원 샘플"],
  ["COMPENSATION", "보상품"],
  ["OTHER", "기타"],
];

/** DELIVERY_SERVICE_TYPE_CD */
export const DELIVERY_SERVICE_TYPE: CodeList = [
  ["STANDARD", "일반 배송"],
  ["GUARANTEED_ARRIVAL", "도착 보장"],
];

/** SHIPMENT_HOLD_REASON_CD */
export const SHIPMENT_HOLD_REASON: CodeList = [
  ["PAYMENT_EXCEPTION", "결제 예외"],
  ["CANCEL_REQUESTED", "취소 접수"],
  ["ADDRESS_CHANGE", "배송지 변경"],
  ["ADDRESS_CHECK", "배송지 확인 필요"],
  ["ORIGINAL_DELIVERED", "원래 박스 인도 확인"],
  ["ORDER_HOLD", "주문 보류"],
  ["OTHER", "기타"],
];

/** SHIPMENT_CANCEL_REASON_CD 출발 전 취소 사유 (설계 dlv/data.py, DC-115 A, 관리자 24) */
/** 출고 확정 무효 사유 (배송 dlv/data.py DISPATCH_VOID_REASON_CD, DC-119 A) */
export const DISPATCH_VOID_REASON: CodeList = [["NOT_LOADED", "상차 누락"], ["WRONG_CONFIRM", "잘못 확정"], ["OTHER", "기타"]];
export const SHIPMENT_CANCEL_REASON: CodeList = [
  ["ORDER_CANCELED", "주문 취소"],
  ["ADDRESS_CHANGED", "배송지 변경"],
  ["SHIPMENT_REBUILT", "출고 재구성"],
  ["OTHER", "기타"],
];

/** BOX_SIZE_CD */
export const BOX_SIZE: CodeList = [
  ["SMALL", "소"],
  ["MEDIUM", "중"],
  ["LARGE", "대"],
  ["EXTRA_LARGE", "특대"],
];

/** PACK_VERIFICATION_METHOD_CD */
export const PACK_VERIFICATION_METHOD: CodeList = [
  ["BARCODE_SCAN", "바코드 스캔 확인"],
  ["MANUAL_COUNT", "수기 실물 확인"],
];

/** SHORTAGE_CAUSE_CD */
export const SHORTAGE_CAUSE: CodeList = [
  ["WAREHOUSE_OMISSION", "창고 포장 누락"],
  ["COURIER_PARTIAL_LOSS", "운송 중 일부 분실"],
  ["NO_SHORTAGE", "누락 없음"],
];

/** DAMAGE_CAUSE_CD */
export const DAMAGE_CAUSE: CodeList = [
  ["COURIER_DAMAGE", "운송 중 훼손"],
  ["PACKING_DAMAGE", "창고 포장 불량"],
  ["OTHER", "기타"],
];

/** HISTORY_EVENT_TYPE_CD (배송 상태 이력 사건) */
export const HISTORY_EVENT_TYPE: CodeList = [
  ["CREATED", "최초 생성"],
  ["STATUS_CHANGED", "상태 전이"],
  ["HOLD_APPLIED", "보류 적용"],
  ["HOLD_RELEASED", "보류 해제"],
  ["DISPATCH_CANCEL_REQUESTED", "출발 전 취소 요청"],
  ["DISPATCH_CANCEL_REVOKED", "출발 전 취소 요청 철회"],
  ["CORRECTION", "정정"],
];

/** STATUS_CHANGE_REASON_CD (배송 상태 이력, 주문 상태 이력과 다른 목록) */
export const DLV_STATUS_CHANGE_REASON: CodeList = [
  ["REQUEST_CREATED", "요청 생성"],
  ["AVAILABLE_DATE_REACHED", "출고 가능일 도래"],
  ["PICKUP_ARRIVED", "선행 회수 도착"],
  ["STOCK_SECURED", "재고 확보"],
  ["WAREHOUSE_RELEASED", "창고 작업 지시"],
  ["WAREHOUSE_WORK_CANCELED", "창고 작업 취소"],
  ["SHIPPED", "출고"],
  ["OUT_OF_STOCK", "결품"],
  ["ORDER_CANCELED", "주문 취소"],
  ["CLAIM_WITHDRAWN", "클레임 철회"],
  ["RESHIPMENT_REVOKED", "재발송 철회"],
  ["WAYBILL_ISSUED", "송장 발급"],
  ["DISPATCHED", "창고 출발"],
  ["COURIER_EVENT_APPLIED", "택배사 이벤트 반영"],
  ["DISPATCH_CANCELED", "출발 전 취소"],
  ["DISPATCH_VOIDED", "출고 확정 무효"],
  ["ACCIDENT_RESULT", "사고 조사 결과"],
  ["HOLD_CHANGED", "보류 변경"],
  ["ADMIN_ACTION", "관리자 처리"],
  ["CORRECTION", "정정"],
  ["OTHER", "기타"],
];

/** SHIPMENT_MANUAL_CHECK_REASON_CD (출발이 막힌 사유 포함) */
export const SHIPMENT_MANUAL_CHECK_REASON: CodeList = [
  ["STOCK_MISMATCH", "재고 창고·SKU 불일치"],
  ["REQUEST_HELD", "묶인 요청 보류"],
  ["LABEL_ADDRESS_MISMATCH", "송장 배송지 버전 불일치"],
  ["PACK_NOT_VERIFIED", "포장 확인 누락"],
  ["DISPATCH_STALLED", "출발 대기 정체"],
  ["CANCEL_STALLED", "취소 확인 지연"],
  ["OTHER", "기타"],
];

/** SHIPMENT_WAYBILL_MANUAL_CHECK_REASON_CD */
export const WAYBILL_MANUAL_CHECK_REASON: CodeList = [
  ["GUARANTEE_VIOLATED", "도착 보장 위반"],
  ["TRACKING_STALLED", "추적 멈춤"],
  ["COURIER_CODE_UNMAPPED", "택배사 코드 대응 없음"],
  ["COURIER_INTERFACE_FAILED", "택배사 연동 실패"],
  ["COURIER_RECONCILIATION_MISMATCH", "택배사 대사 불일치"],
  ["ADDRESS_CHECK", "배송지 확인 필요"],
  ["SHORTAGE_AFTER_PURCHASE_CONFIRM", "구매 확정 뒤 미수령 확정"],
  ["OTHER", "기타"],
];

/** STOCK_LEDGER_REASON_CD (수불 원장 사유) */
export const STOCK_LEDGER_REASON: CodeList = [
  ["PRODUCTION_INBOUND", "생산 입고"],
  ["INBOUND_INSPECTION", "입고 검수"],
  ["RETURN_INBOUND", "반품 입고"],
  ["DIRECT_RETURN_INBOUND", "고객 직접 반품 입고"],
  ["RETURN_INSPECTION", "반품 검수"],
  ["COURIER_RETURN_INBOUND", "반송 입고"],
  ["COURIER_RETURN_INSPECTION", "반송 검수"],
  ["CONSUMER_WITHDRAWAL_RETURN", "고객 청약철회 반품"],
  ["SALES_SHIPMENT", "판매 출고"],
  ["RESHIP_SHIPMENT", "재발송 출고"],
  ["NON_ORDER_SHIPMENT", "비주문 출고"],
  ["HOLD_SET", "보류 설정"],
  ["HOLD_RELEASE", "보류 해제"],
  ["DEFECT_TRANSFER", "불량 전환"],
  ["DEFECT_RELEASE", "불량 해제"],
  ["REPAIR_RETURN", "수선 복귀"],
  ["DISPOSAL", "폐기"],
  ["VENDOR_RETURN", "업체 반품"],
  ["BULK_SALE", "일괄 매각"],
  ["STOCKTAKE_ADJUSTMENT", "실사 조정"],
  ["OPENING_STOCK", "기초 재고"],
  ["TRANSFER_OUT", "창고 이동 출고"],
  ["TRANSFER_IN", "창고 이동 입고"],
  ["SET_BREAKDOWN_OUT", "세트 풀기 출고"],
  ["SET_BREAKDOWN_IN", "세트 풀기 입고"],
  ["SET_ASSEMBLY_OUT", "되묶기 출고"],
  ["SET_ASSEMBLY_IN", "되묶기 입고"],
];

/** ADJUSTMENT_DETAIL_REASON_CD (실사 조정 세부 사유) */
export const ADJUSTMENT_DETAIL_REASON: CodeList = [
  ["LOSS", "분실"],
  ["DAMAGE", "파손"],
  ["FOUND", "초과 발견"],
  ["INPUT_ERROR", "입력 오류 정정"],
  ["UNKNOWN", "원인 불명"],
  ["TRANSFER_LOSS", "이동 중 분실"],
  ["PICK_SHORTAGE", "피킹 결품"],
];

/** 화면에서 고르는 실사 조정 세부 사유 (이동 중 분실·피킹 결품은 그 처리가 넣음) */
export const STOCKTAKE_REASON: CodeList = [
  ["LOSS", "분실"],
  ["DAMAGE", "파손"],
  ["FOUND", "초과 발견"],
  ["INPUT_ERROR", "입력 오류 정정"],
  ["UNKNOWN", "원인 불명"],
];

/** STOCK_COMMITMENT_STATUS_CD */
export const STOCK_COMMITMENT_STATUS: CodeList = [
  ["RESERVED", "예약"],
  ["RESERVED_INBOUND", "입고 예정 예약"],
  ["ALLOCATED", "할당"],
  ["WAITING_INBOUND", "입고 대기"],
  ["WAITING_INBOUND_PLAN", "차수 배정 대기"],
  ["CLOSED", "종결"],
];

/** RELEASE_REASON_CD (재고 확보 해제 사유) */
export const STOCK_RELEASE_REASON: CodeList = [
  ["PAYMENT_EXPIRED", "결제 만료"],
  ["PAYMENT_FAILED", "결제 실패"],
  ["REPLACED_BY_NEW_ORDER", "새 주문으로 대체"],
  ["ORDER_CANCELED", "주문 취소"],
  ["GIFT_OPTION_CHANGED", "선물 옵션 변경"],
  ["OPTION_CHANGED", "출고 전 옵션 변경"],
  ["GIFT_REJECTED", "선물 거절"],
  ["GIFT_TIMEOUT", "선물 입력 기한 경과"],
  ["OUT_OF_STOCK", "결품"],
  ["SHIPMENT_REQUEST_CANCELED", "출고 요청 취소"],
  ["SUPPLY_UNAVAILABLE", "공급 곤란"],
  ["INBOUND_PLAN_WAIT_EXPIRED", "차수 배정 대기 만료"],
  ["WAREHOUSE_TRANSFER", "창고 이동 전환"],
  ["ADMIN_CORRECTION", "관리자 정정"],
];

/** STYLE_COMPOSITION_TYPE_CD */
export const STOCK_COMPOSITION_TYPE: CodeList = [
  ["SINGLE", "단품"],
  ["MULTI_PACK", "멀티팩"],
  ["SET", "세트"],
];

/** STOCK_EXCEPTION_TYPE_CD */
export const STOCK_EXCEPTION_TYPE: CodeList = [
  ["INV_WMS_RECONCILIATION", "INV·WMS 대사 차이"],
  ["INTERNAL_RECONCILIATION_PHYSICAL", "내부 대사 ① 실물"],
  ["INTERNAL_RECONCILIATION_COMMITMENT", "내부 대사 ② 확보"],
  ["INTERNAL_RECONCILIATION_INBOUND_PLAN", "내부 대사 ③ 입고 예정"],
  ["INTERNAL_RECONCILIATION_HOLD", "내부 대사 ⑤ 보류"],
  ["INTERNAL_RECONCILIATION_TRANSFER", "내부 대사 ⑥ 창고 이동"],
  ["INTERNAL_RECONCILIATION_FREEBIE", "내부 대사 ⑦ 사은품 예약"],
  ["INTERNAL_RECONCILIATION_MONTHLY", "내부 대사 ④ 월 수불"],
  ["FIELD_DISCOVERY", "현장 발견"],
  ["EXPIRED_RESERVATION", "만료 지난 예약"],
  ["INSPECTION_BACKLOG", "검수 대기 적체"],
  ["OVERDUE_INBOUND_PLAN", "예정일 지난 미입고"],
  ["LONG_HOLD", "오래된 보류"],
  ["RESTOCK_DEMAND", "재입고 수요"],
  ["LOW_STOCK", "리오더 기준 도달"],
];

/** 1차에 생기는 재고 예외 유형 (검색 칸, IC-540 A) */
export const STOCK_EXCEPTION_TYPE_P1: CodeList = [
  ["INTERNAL_RECONCILIATION_COMMITMENT", "내부 대사 ② 확보"],
  ["INTERNAL_RECONCILIATION_INBOUND_PLAN", "내부 대사 ③ 입고 예정"],
  ["INTERNAL_RECONCILIATION_TRANSFER", "내부 대사 ⑥ 창고 이동"],
  ["FIELD_DISCOVERY", "현장 발견"],
  ["OVERDUE_INBOUND_PLAN", "예정일 지난 미입고"],
];

/** 1차 내부 대사 유형 3개 (IM-294 B) */
export const RECON_TYPE_P1: CodeList = [
  ["INTERNAL_RECONCILIATION_COMMITMENT", "내부 대사 ② 확보"],
  ["INTERNAL_RECONCILIATION_INBOUND_PLAN", "내부 대사 ③ 입고 예정"],
  ["INTERNAL_RECONCILIATION_TRANSFER", "내부 대사 ⑥ 창고 이동"],
];

/** STOCK_EXCEPTION_STATUS_CD */
export const STOCK_EXCEPTION_STATUS: CodeList = [
  ["CHECKING", "확인 중"],
  ["ADJUSTED", "조정 완료"],
  ["NO_ADJUSTMENT", "조정 없음"],
  ["RESOLVED", "처리 완료"],
];

/** RECONCILIATION_BUCKET_CD (대사 수량 구분) */
export const RECON_BUCKET: CodeList = [
  ["PHYSICAL_TOTAL", "실물 합계"],
  ["NORMAL", "정상"],
  ["INSPECTION_PENDING", "검수 대기"],
  ["DEFECTIVE", "불량"],
  ["HOLD", "보류"],
  ["RESERVED", "예약"],
  ["ALLOCATED", "할당"],
  ["INBOUND_PLAN_COMMITTED", "입고 예정 확보"],
  ["HOLD_SET", "보류 설정"],
  ["HOLD_RELEASE", "정상 해제"],
  ["HOLD_TO_DEFECT", "불량 전환"],
  ["TRANSFER_SHIPPED", "이동 출고"],
  ["TRANSFER_RECEIVED", "이동 입고"],
];

/** RECONCILIATION_RUN_STATUS_CD */
export const RECON_RUN_STATUS: CodeList = [
  ["RUNNING", "실행 중"],
  ["COMPLETED", "완료"],
  ["FAILED", "실패"],
];

/** RUN_OUTCOME_CD (대사 결과) */
export const RECON_OUTCOME: CodeList = [
  ["MATCHED", "일치"],
  ["DIFFERENCE_FOUND", "차이 발견"],
  ["NO_TARGET", "비교 대상 없음"],
  ["PARTIAL", "일부만 비교"],
];

/** INBOUND_PLAN_STATUS_CD (창고 이동 상태) */
export const INBOUND_PLAN_STATUS: CodeList = [
  ["PLANNED", "예정"],
  ["PARTIALLY_RECEIVED", "일부 입고"],
  ["COMPLETED", "완료"],
  ["CANCELED", "취소"],
];

/** INBOUND_PLAN_CLOSE_REASON_CD (창고 이동 종료 사유) */
export const INBOUND_CLOSE_REASON: CodeList = [
  ["FULL_RECEIPT", "전량 입고"],
  ["SUPPLY_SHORTAGE", "공급 수량 부족"],
  ["TRANSFER_SHORTAGE", "이동 도착 차이"],
  ["PLAN_REVOKED", "입고 계획 철회"],
  ["OTHER", "기타"],
];

/** DELAY_REASON_CD (도착 예정일을 늦춘 사유) */
export const DELAY_REASON: CodeList = [
  ["PRODUCTION_DELAY", "생산 지연"],
  ["CARGO_SHIPMENT_DELAY", "선적 지연"],
  ["QUALITY_ISSUE", "품질 문제"],
  ["OTHER", "기타"],
];

/** 세트 처리 종류 (원장 사유 SET_BREAKDOWN_OUT / SET_ASSEMBLY_IN) */
export const SET_KIND: CodeList = [
  ["BREAKDOWN", "풀기"],
  ["ASSEMBLY", "되묶기"],
];

/** BREAKDOWN_LABEL_ACTION_CD + REPACK_LABEL_ACTION_CD (세트 작업 라벨 처리) */
export const SET_LABEL_ACTION: CodeList = [
  ["KEEP_LABEL", "기존 라벨 유지"],
  ["APPLY_UNIT_LABEL", "낱개 라벨 새로 부착"],
  ["REPLACE_LABEL", "라벨 교체"],
  ["COVER_UNIT_BARCODE", "낱개 바코드 가림"],
  ["REMOVE_UNIT_LABEL", "낱개 라벨 제거"],
];

/** SKU SALE_STATUS_CD (상품 판매 상태, 재고 품절과 별개) */
export const SKU_SALE_STATUS: CodeList = [
  ["READY", "판매 준비"],
  ["ON_SALE", "판매 중"],
  ["SUSPENDED", "판매 중지"],
  ["DISCONTINUED", "단종"],
];

/** 재고 등급 (UNRATED는 검색 칸 전용: 산정 연월이 없음) */
export const STOCK_GRADE: CodeList = [
  ["A", "A"],
  ["B", "B"],
  ["C", "C"],
  ["UNRATED", "미산정"],
];

/** 재고 목록 정렬 (IM-506 A) */
export const STOCK_SORT: CodeList = [
  ["ORDERABLE", "일반 주문 가능 적은 순"],
  ["SOLD_OUT", "품절 오래된 순"],
  ["LAST_OUTBOUND", "오래 안 나간 순"],
  ["LAST_INBOUND", "최근 입고 순"],
];

/** 창고 (시드 SCM_WAREHOUSE: ID → 이름, 1차 2곳) */
export const WAREHOUSE: CodeList = [
  ["1", "이천 출고 센터 (ICH01)"],
  ["2", "부산 보관 센터 (BSN01)"],
];

export function label(list: CodeList, code: unknown): string {
  if (typeof code !== "string" || code === "") return "-";
  return list.find(([c]) => c === code)?.[1] ?? code;
}

// ---------------------------------------------------------------- 회원 (관리자 12, 회원 정의서 코드 값)
export const MEMBER_STATUS: CodeList = [
  ["ACTIVE", "정상"], ["DORMANT", "휴면"], ["WITHDRAWAL_PENDING", "탈퇴 유예"], ["WITHDRAWN", "탈퇴"], ["MERGED", "병합됨"], ["SUSPENDED", "정지"],
];
export const MEMBER_TYPE: CodeList = [["GENERAL", "일반"], ["INFLUENCER", "인플루언서·앰배서더"], ["VIP_MANUAL", "수동 지정 VIP"]];
export const CONSENT_ITEM: CodeList = [
  ["TERMS_OF_SERVICE", "이용약관"], ["PRIVACY_NOTICE", "개인정보 수집·이용 고지 확인"], ["PRIVACY_USAGE_NOTICE", "개인정보 이용·제공 내역 통지"],
  ["MARKETING_PRIVACY_COLLECTION", "마케팅 목적 개인정보 수집·이용"], ["ADVERTISING_SMS", "광고성 SMS·LMS"], ["ADVERTISING_EMAIL", "광고성 이메일"],
  ["ADVERTISING_PUSH", "광고성 앱 푸시"], ["NIGHT_ADVERTISING", "야간 광고성 정보"], ["BODY_INFORMATION", "체형 정보"],
  ["ADVERTISING_PLATFORM_SHARE", "맞춤형 광고 제3자 제공"], ["ANALYTICS_OVERSEAS_TRANSFER", "행동 분석 국외 이전"], ["REFUND_ACCOUNT_STORAGE", "환불 계좌 보관"],
];
export const CONSENT_PATH: CodeList = [
  ["JOIN", "가입"], ["MY_PAGE", "마이페이지"], ["EVENT", "이벤트"], ["RECONFIRMATION", "2년 재확인"], ["REGISTRATION", "계좌·결제수단 등록"],
  ["ADMIN_PROXY", "관리자 대리"], ["WITHDRAWAL", "탈퇴 처리"], ["MERGE", "계정 병합"], ["UNSUBSCRIBE_LINK", "수신거부 링크"],
];
export const GENDER: CodeList = [["MALE", "남성"], ["FEMALE", "여성"]];
export const MOBILE_CARRIER: CodeList = [
  ["SKT", "SK텔레콤"], ["KT", "KT"], ["LG_UPLUS", "LG유플러스"], ["SKT_MVNO", "SKT 알뜰폰"], ["KT_MVNO", "KT 알뜰폰"], ["LG_UPLUS_MVNO", "LG유플러스 알뜰폰"],
];
export const WITHDRAWAL_TYPE: CodeList = [["SELF", "본인 신청"], ["ADMIN", "운영자 직권"], ["DECEASED", "사망"]];
export const WITHDRAWAL_REASON: CodeList = [
  ["LOW_USAGE", "이용 빈도 낮음"], ["PRICE_BENEFIT_DISSATISFACTION", "가격·혜택 불만"], ["PRODUCT_DISSATISFACTION", "상품 품질 불만"],
  ["SIZE_FIT_DISSATISFACTION", "사이즈·핏 불만"], ["PRODUCT_ASSORTMENT_LACK", "원하는 상품 없음"], ["DELIVERY_DISSATISFACTION", "배송 불만"],
  ["RETURN_REFUND_DISSATISFACTION", "교환·반품·환불 불만"], ["SERVICE_DISSATISFACTION", "고객센터 불만"], ["APP_WEB_INCONVENIENCE", "앱·사이트 이용 불편"],
  ["SWITCH_TO_OTHER_MALL", "다른 쇼핑몰 이용"], ["PRIVACY_CONCERN", "개인정보 우려"], ["TOO_MANY_NOTIFICATIONS", "알림이 너무 많음"],
  ["REJOIN_PLANNED", "재가입 예정"], ["OTHER", "기타"],
];
export const GRADE_CHANGE_REASON: CodeList = [["JOIN", "가입"], ["BATCH", "월 산정"], ["MANUAL", "수동 지정"], ["MANUAL_EXPIRED", "수동 등급 끝남"], ["MERGE", "계정 병합"]];

// 관리자 13 운영 설정 (공통코드 그룹 OWNER_DOMAIN·ATTR_VALUE_TYPE·POLICY_UNIT·HOLIDAY_TYPE, V18 시드 값)
export const OWNER_DOMAIN: CodeList = [
  ["MBR", "회원"], ["PRD", "상품"], ["PRM", "마케팅·전시"], ["ORD", "주문"], ["PAY", "결제"],
  ["CLM", "고객 지원"], ["DLV", "배송"], ["INV", "재고"], ["SCM", "공급·정산"], ["SYS", "운영 기반"],
];
export const ATTR_VALUE_TYPE: CodeList = [
  ["TEXT", "문자"], ["INTEGER", "정수"], ["DECIMAL", "소수"], ["YN", "Y/N"], ["DATE", "일자"], ["TIME", "시각"], ["CODE", "코드"],
];
/** 정책값을 바꾸면 어디부터 적용되나 (공통코드 CM-59 A) */
export const POLICY_APPLY_SCOPE: CodeList = [
  ["NEW_TRANSACTION", "새 거래부터 적용됩니다. 이미 있는 거래는 그대로입니다."], ["NEXT_DECISION", "다음 판단부터 적용됩니다. 진행 중인 것에도 바뀐 값이 쓰입니다."], ["EXISTING_RECORD", "이미 쌓인 기록에도 적용됩니다. 줄이면 옛 기록이 지워지고 되돌릴 수 없습니다."],
];
/** 정책값을 화면에서 못 바꾸는 까닭 (공통코드 CM-61 A) */
export const POLICY_EDIT_LOCK: CodeList = [["APPROVAL_CRITERION", "승인 기준이라 화면에서 바꿀 수 없음. 배포로만"], ["MIGRATION_ONLY", "화면에서 바꿀 수 없음. 배포로만"]];
export const POLICY_UNIT: CodeList = [
  ["DAY", "일"], ["HOUR", "시간"], ["MINUTE", "분"], ["MONTH", "개월"], ["YEAR", "년"], ["COUNT", "회"], ["PIECE", "개"],
  ["PERCENT", "%"], ["KRW", "원"], ["TIME_OF_DAY", "시각"], ["SECOND", "초"], ["MULTIPLE", "배"], ["MEGABYTE", "메가바이트"],
];
export const HOLIDAY_TYPE: CodeList = [
  ["WEEKEND", "주말"], ["PUBLIC_HOLIDAY", "공휴일"], ["SUBSTITUTE_HOLIDAY", "대체 공휴일"],
  ["TEMPORARY_HOLIDAY", "임시 공휴일"], ["COMPANY_HOLIDAY", "회사 휴무"], ["COURIER_HOLIDAY", "택배 휴무"],
];

/** 관리자 15 계정·역할 (adm/data.py CODES) */
export const ADMIN_USER_STATUS: CodeList = [["PENDING", "대기"], ["ACTIVE", "사용"], ["LOCKED", "잠금"], ["RETIRED", "퇴사"]];
export const LOCK_REASON: CodeList = [["FAILED_ATTEMPT_LIMIT", "인증 실패 초과"], ["LONG_INACTIVE", "장기 미사용"], ["ADMIN_SUSPENDED", "관리자 정지"]];
export const SCOPE_TYPE: CodeList = [["WAREHOUSE", "창고"], ["BRAND", "브랜드"]];
/** 관리자가 고르는 회수 사유 (퇴사는 퇴사 처리만, AD-11 A) */
export const REVOKE_REASON: CodeList = [["DUTY_CHANGED", "업무 변경"], ["PERIOD_SHORTENED", "기간 단축"], ["SECURITY_ACTION", "보안 조치"], ["OTHER", "기타"]];
/** 관리자가 고르는 권한 변경 사유 (서버 MANUAL_REASONS, 기타면 상세 필수) */
export const PERMISSION_CHANGE_REASON: CodeList = [
  ["HIRED", "신규 입사"], ["DUTY_CHANGED", "업무 변경"], ["TEMPORARY_DUTY", "임시 업무"], ["SECURITY_ACTION", "보안 조치"],
  ["PERMISSION_STRUCTURE_CHANGED", "권한 체계 변경"], ["PERIODIC_REVIEW", "정기 점검"], ["OTHER", "기타"],
];
/** 이력에 보이는 모든 사유 (자동 처리 포함) */
export const PERMISSION_CHANGE_REASON_ALL: CodeList = [
  ...PERMISSION_CHANGE_REASON, ["RETIRED", "퇴사"], ["FAILED_ATTEMPT_LIMIT", "인증 실패 초과"], ["LONG_INACTIVE", "장기 미사용"],
];
export const PERMISSION_CHANGE_TYPE: CodeList = [
  ["ACCOUNT_CREATED", "계정 생성"], ["ROLE_GRANTED", "역할 부여"], ["ROLE_REVOKED", "역할 회수"], ["ROLE_PERIOD_CHANGED", "역할 기간 변경"],
  ["SCOPE_GRANTED", "범위 부여"], ["SCOPE_REVOKED", "범위 회수"], ["SCOPE_PERIOD_CHANGED", "범위 기간 변경"], ["ACCOUNT_LOCKED", "계정 잠금"],
  ["ACCOUNT_UNLOCKED", "잠금 해제"], ["ACCOUNT_RETIRED", "퇴사"], ["ROLE_PERMISSION_ADDED", "역할-권한 추가"], ["ROLE_PERMISSION_REMOVED", "역할-권한 삭제"],
  ["ROLE_CREATED", "역할 생성"], ["ROLE_STOPPED", "역할 사용 중지"], ["ROLE_RESUMED", "역할 사용 재개"],
];
export const PERMISSION_ACTION: CodeList = [
  ["READ", "조회"], ["WRITE", "등록·수정"], ["DELETE", "삭제"], ["APPROVE", "승인"], ["DOWNLOAD", "다운로드"], ["EXPORT", "자료 내려받기"], ["PII_UNMASK", "가림 해제"],
];

/** 관리자 16 감사 기록 (sys/data.py CODES) */
export const PII_ACCESS_TYPE: CodeList = [
  ["VIEW", "조회"], ["UNMASK", "가림 해제"], ["UPDATE", "수정"], ["DOWNLOAD", "다운로드"], ["DELETE", "삭제"], ["BULK_VIEW", "대량 조회"],
  ["LOGIN_SUCCESS", "로그인 성공"], ["LOGIN_FAILURE", "로그인 실패"], ["LOGOUT", "로그아웃"], ["MFA_SUCCESS", "2차 인증 성공"], ["MFA_FAILURE", "2차 인증 실패"],
];
export const AUDIT_RESULT: CodeList = [["SUCCESS", "성공"], ["FAILED", "실패"]];
export const PII_SUBJECT_TYPE: CodeList = [
  ["MEMBER", "회원"], ["GUEST_ORDER", "비회원 주문"], ["ADMIN_SELF", "관리자 본인"], ["AFFILIATE", "제휴처"], ["SUPPLIER", "생산 협력사"], ["NONE", "없음"],
];
export const PII_FAILURE_REASON: CodeList = [
  ["WRONG_PASSWORD", "비밀번호 불일치"], ["ACCOUNT_LOCKED", "계정 잠김"], ["ACCOUNT_INACTIVE", "사용 중지 계정"], ["UNKNOWN_LOGIN_ID", "없는 아이디"],
  ["MFA_CODE_MISMATCH", "인증번호 불일치"], ["MFA_CODE_EXPIRED", "인증번호 만료"], ["NO_PERMISSION", "권한 없음"],
];
export const ADMIN_ACTION_TYPE: CodeList = [
  ["CREATE", "등록"], ["UPDATE", "수정"], ["STATUS_CHANGE", "상태 변경"], ["DELETE", "삭제"], ["APPROVE", "승인"], ["REJECT", "반려"], ["RESEND", "재전송"],
  ["MANUAL_RESOLVE", "예외 수동 처리"], ["BULK_UPLOAD", "일괄 업로드"], ["PROXY_REQUEST", "대리 접수"], ["SETTING_CHANGE", "설정 변경"],
  ["PII_ACCESS_REVIEW", "접속 기록 점검 완료"], ["PERMISSION_REVIEW", "접근 권한 점검 완료"], ["PII_PURGE_REVIEW", "파기 결과 확인 완료"],
  ["PII_BREACH_RESPONSE", "개인정보 유출 대응"], ["STAT_DOWNLOAD", "통계 다운로드"], ["DATA_EXPORT", "자료 내려받기"],
];
export const CHANGE_CHANNEL: CodeList = [["SCREEN", "화면"], ["BATCH", "배치"], ["API", "API"]];

/** 공급 기한 막힌 이유 (백엔드 SupplyDeadlineService.REASONS와 같은 순서·글자, 관리자 22) */
export const SUPPLY_BLOCK_REASON: CodeList = [
  ["NO_REQUEST", "출고 요청 없음"],
  ["CONTRACT_NOT_ISSUED", "서면 미교부"],
  ["REQUEST_HELD", "출고 요청 보류"],
  ["WAITING_STOCK", "재고 입고 대기"],
  ["NOT_RELEASED", "작업 지시 전"],
  ["SHORTAGE_PENDING", "결품 대기"],
  ["WAREHOUSE_WORKING", "창고 작업 중"],
];

/** 공급 기한 시점 */
export const SUPPLY_TIMING: CodeList = [
  ["OVERDUE", "기한 지남"],
  ["DUE_TODAY", "오늘"],
  ["UPCOMING", "다음 영업일"],
];

/** 불량 사유 (공통코드 DEFECT_REASON, V24) */
export const DEFECT_REASON: CodeList = [
  ["STAIN", "오염"], ["DAMAGE", "파손·찢어짐"], ["SEWING", "봉제 불량"], ["FABRIC", "원단 불량"], ["PRINT", "인쇄·자수 불량"], ["HARDWARE", "부자재 불량"], ["OTHER", "기타"],
];

// 결제 PG 웹훅 수신함 (결제 pay/data.py, 운영 검토 탭 IM-904 A)
export const WEBHOOK_STATUS: CodeList = [
  ["RECEIVED", "수신"], ["APPLIED", "적용"], ["IGNORED", "무시"], ["INQUIRY_FAILED", "조회 실패"], ["SIGNATURE_INVALID", "서명 불일치"],
  ["WAITING_MATCH", "대상 매칭 대기"], ["NEEDS_REVIEW", "운영 검토 필요"],
];
export const WEBHOOK_REASON: CodeList = [
  ["ALREADY_APPLIED", "이미 반영"], ["UNSUPPORTED_EVENT", "미지원 이벤트"], ["TARGET_NOT_FOUND", "대상 미발견"], ["TARGET_MISMATCH", "대상 불일치"],
  ["RETRY_EXHAUSTED", "재시도 한도 초과"], ["DUPLICATE", "중복"],
];
export const WEBHOOK_FAILURE_STAGE: CodeList = [["VERIFY", "검증"], ["MATCH", "매칭"], ["INQUIRY", "PG 조회"], ["APPLY", "결제 반영"]];

/** 1차 고객 반품 신청 (클레임 CL-107~CL-116, 2026-12-20) */
export const RETURN_REASON: CodeList = [
  ["SIMPLE_CHANGE_OF_MIND", "단순 변심"],
  ["SIZE_TOO_SMALL", "사이즈 작음"],
  ["SIZE_TOO_LARGE", "사이즈 큼"],
  ["DEFECTIVE", "상품 불량·파손"],
  ["WRONG_DELIVERY", "오배송"],
  ["MISREPRESENTATION", "설명과 다름"],
  ["COLOR_DESIGN_DIFFERENT", "색상이 생각과 다름"],
  ["OTHER", "기타"],
];
export const CLAIM_STATUS: CodeList = [
  ["APPROVED", "진행 중 (도착 대기)"],
  ["COMPLETED", "완료"],
  ["WITHDRAWN", "철회"],
  ["REJECTED", "미도착 거절 (환불 없음)"],   // 반품에서 거절은 물건이 오지 않은 경우뿐이다 (STB-103)
];
export const CLAIM_APPLICANT: CodeList = [
  ["MEMBER", "회원"],
  ["ADMIN_PROXY", "관리자 대리"],
];
/** 반품 목록의 상품 상태·반송비 (관리자 35 IM-958 A, 클레임 귀책 CLAIM_FAULT_PARTY) */
export const RETURN_STATUS: CodeList = [["WAITING", "도착 대기"], ["COMPLETED", "완료"], ["WITHDRAWN", "철회"], ["NOT_ARRIVED", "미도착 거절 (미도착 수량 환불 없음)"]];
/** 반품이 오지 않은 까닭 (STB-103). 고객이 보내지 않은 것이 확인된 때만 신청이 닫힌다 */
export const NOT_ARRIVED_CAUSE: CodeList = [["CUSTOMER", "고객이 보내지 않음"], ["CARRIER", "택배사 (분실, 지연)"], ["SELLER", "회사 (접수나 창고 확인 누락)"], ["UNKNOWN", "아직 모름"]];
export const RETURN_FAULT: CodeList = [["CUSTOMER", "고객 부담"], ["SELLER", "판매자 부담"], ["UNDECIDED", "확정 전"]];

// ---------------------------------------------------------------- 회수 (22번, 배송 확정 설계 DC-237~DC-268, 값은 V51 공통코드와 같음)
export const PICKUP_REQUEST_STATUS: CodeList = [
  ["PICKUP_READY", "접수 대기"], ["PICKUP_BOOKED", "접수 완료"], ["PICKUP_FAILED", "회수 실패"], ["ARRIVAL_CHECKING", "수량 확인 중"], ["PICKUP_COMPLETED", "회수 완료"], ["CANCELED", "취소"],
];
export const PICKUP_REASON: CodeList = [["RETURN_PICKUP", "반품"], ["EXCHANGE_PICKUP", "교환"], ["REPAIR_PICKUP", "수선"]];
export const PICKUP_ITEM_STATUS: CodeList = [["WAITING", "접수 대기"], ["IN_PROGRESS", "회수 중"], ["EXCEPTION_CHECKING", "예외 확인 중"], ["COMPLETED", "완료"], ["CANCELED", "취소"]];
/** 택배 접수(DLV_PICKUP) 상태 */
export const PICKUP_STATUS: CodeList = [
  ["PICKUP_REQUESTED", "회수 접수"], ["PICKUP_FAILED", "회수 실패"], ["IN_TRANSIT", "배송 중"], ["DELIVERED", "창고 도착"], ["CANCELED", "취소"], ["LOST", "분실"], ["CLOSED_MIXED", "혼합 종결"],
];
/** 회수 박스(운송장) 상태 */
export const PICKUP_WAYBILL_STATUS: CodeList = [
  ["INVOICE_ISSUED", "송장 발번"], ["PICKED_UP", "집화"], ["IN_TRANSIT", "이동 중"], ["DELIVERED", "창고 도착"], ["PICKUP_FAILED", "회수 실패"], ["LOST", "분실"], ["INVOICE_CANCELED", "송장 취소"],
];
export const PICKUP_FAILURE_REASON: CodeList = [
  ["CUSTOMER_ABSENT", "고객 부재"], ["ITEM_NOT_READY", "상품 미준비"], ["ADDRESS_ERROR", "주소 오류"], ["CUSTOMER_REFUSED", "고객 거부"], ["COURIER_MISSED", "택배사 미방문"], ["OTHER", "기타"],
];
export const PICKUP_CANCEL_REASON: CodeList = [["CLAIM_WITHDRAWN", "고객 철회"], ["ADDRESS_CHANGED", "회수지 변경"], ["SPLIT_TO_NEW_RETURN", "새 반품으로 분리"], ["NOT_BOOKED_AT_COURIER", "택배사에 접수되지 않음"], ["CUSTOMER_SEND", "고객이 직접 보냄"], ["OTHER", "기타"]];
/** 취소 창에서 고를 까닭 (DC-273 B, 16번) */
export const PICKUP_CANCEL_CHOICE: Record<"cancel" | "cancelBooking", CodeList> = { cancel: [["CUSTOMER_SEND", "고객이 직접 보내기로 함"], ["OTHER", "기타"]], cancelBooking: [["ADDRESS_CHANGED", "회수지 변경"], ["OTHER", "기타"]] };
export const PICKUP_MANUAL_CHECK_REASON: CodeList = [["PICKUP_RETRY_LIMIT_EXCEEDED", "재접수 한도 초과"], ["INTERNAL_TARGET_EXCEEDED", "내부 목표 초과"], ["COURIER_INTERFACE_FAILED", "택배사 연동 실패"], ["OTHER", "기타"]];
export const PICKUP_CHANGE_REASON: CodeList = [
  ["PICKUP_REQUEST_CREATED", "요청 생성"], ["PICKUP_BOOKED", "택배 접수"], ["VISIT_FAILED", "방문 실패"], ["PICKUP_REBOOKED", "재접수"], ["PICKUP_DEPARTED", "회수 출발"], ["WAREHOUSE_ARRIVED", "창고 도착"],
  ["CLAIM_WITHDRAWN", "고객 철회"], ["ACCIDENT_RESULT", "사고 조사 결과"], ["ADMIN_ACTION", "관리자 처리"], ["CORRECTION", "정정"], ["OTHER", "기타"], ["COUNT_STARTED", "수량 확인 시작"],
  ["COUNT_COMPLETED", "수량 확인 완료"], ["PICKUP_CANCELED", "접수 취소"], ["SENDER_ADDRESS_CHANGED", "회수지 변경"], ["NOT_BOOKED_CONFIRMED", "접수되지 않음 확인"], ["LOSS_CONFIRMED", "분실 확정"], ["PICKUP_LINKED", "접수 연결"],
];
export const TRACKING_DECISION: CodeList = [
  ["APPLIED", "반영"], ["STATUS_UNCHANGED", "변경 없음"], ["STALE_EVENT", "지난 이벤트"], ["UNMAPPED_CODE", "대응 없음"], ["CANCELED_WAYBILL", "취소 송장"], ["INVALID_TRANSITION", "허용 안 되는 변경"], ["ORDER_UNCERTAIN", "순서 확인 필요"],
];
/** 사람이 고르는 세는 방법. 박스 분실(BOX_LOST)은 분실 확정 처리가 서버에서 넣음 */
export const COUNT_METHOD: CodeList = [["BARCODE_SCAN", "바코드 스캔"], ["MANUAL_COUNT", "수기 확인"]];
export const EXCESS_HANDLING: CodeList = [["RETURN_TO_CUSTOMER", "고객에게 반송"], ["REGISTER_NEW_RETURN", "새 반품으로 접수"]];

// ---------------------------------------------------------------- 상품평 (22번, 값은 리뷰 정의서와 3차재설계의 새 코드 값. 표가 만들어지면 공통코드와 다시 대조)
export const REVIEW_STATUS: CodeList = [["PUBLISHED", "게시"], ["HIDDEN", "숨김"], ["DELETED_BY_WRITER", "작성자 삭제"], ["DELETED_BY_ADMIN", "관리자 삭제"]];
export const REVIEW_HIDDEN_REASON: CodeList = [
  ["ABUSIVE", "욕설·비방"], ["PERSONAL_INFO_EXPOSED", "개인정보 노출"], ["ADVERTISEMENT", "광고·홍보"], ["UNRELATED", "상품과 무관"], ["COPYRIGHT_PORTRAIT", "저작권·초상권 침해"],
  ["REPORT_ACCUMULATED", "신고 누적"], ["ORDER_RETURNED", "반품 완료"], ["DELIVERY_REVERTED", "배송 완료 취소"], ["SANCTIONED", "작성 제한 제재"], ["RIGHTS_INFRINGEMENT_TEMP", "권리침해 임시조치"], ["OTHER", "기타"],
];
/** 관리자가 고르는 숨김 사유 6개. 나머지는 그 처리가 스스로 붙인다 */
export const REVIEW_HIDE_CHOICE: CodeList = REVIEW_HIDDEN_REASON.filter(([c]) => ["ABUSIVE", "PERSONAL_INFO_EXPOSED", "ADVERTISEMENT", "UNRELATED", "COPYRIGHT_PORTRAIT", "OTHER"].includes(c));
export const REVIEW_REPORT_TARGET: CodeList = [["BODY", "글"], ["MEDIA", "사진"], ["SELLER_REPLY", "답글"]];
export const REVIEW_REPORT_RESULT: CodeList = [["PENDING", "대기"], ["ACCEPTED", "인정"], ["DISMISSED", "기각"], ["CANCELED", "신고한 사람이 거둠"]];
export const REVIEW_OBJECTION_RESULT: CodeList = [["ACCEPTED", "인정 (다시 게시)"], ["REJECTED", "기각 (숨김 유지)"]];
export const REVIEW_SIZE_FEEDBACK: CodeList = [["SMALL", "작아요"], ["TRUE_TO_SIZE", "정사이즈"], ["LARGE", "커요"]];
export const REVIEW_MODERATION_TRIGGER: CodeList = [["REPORT_ACCUMULATED", "신고 누적 (자동)"], ["AUTO_CHECK", "자동 검사"], ["ADMIN", "관리자"], ["RIGHTS_REQUEST", "권리침해 요청"], ["ORDER_RETURNED", "반품 완료 (자동)"], ["SANCTIONED", "작성 제한 제재"]];
export const REVIEW_MODERATION_STATE: CodeList = [["ACTIVE", "진행 중"], ["REPUBLISHED", "다시 게시"], ["DELETION_CONFIRMED", "삭제 확정"], ["CLOSED_BY_WRITER_DELETION", "작성자 삭제로 끝남"], ["SUPERSEDED", "다른 제한으로 바뀜"]];
/** 자동 숨김에 세지 않은 까닭 (처리한 신고는 따로 적지 않음) */
export const REVIEW_NOT_COUNTED: CodeList = [["OLD_VERSION", "고치기 전 글의 신고"], ["FALSE_REPORTER", "허위 신고로 제한된 회원"], ["DUPLICATE", "같은 회원이 또 신고함"], ["NEW_MEMBER", "가입한 지 얼마 안 된 회원"]];
export const REVIEW_HELPFUL_EXCLUDED: CodeList = [["CONCENTRATED", "짧은 때에 몰림"], ["EXCESSIVE_REACTION", "되풀이하거나 하루 한도를 넘음"], ["SANCTIONED_MEMBER", "제재된 회원"], ["ADMIN_DECISION", "관리자 판단"]];
export const REVIEW_PRESERVED_FOR: CodeList = [["RIGHTS_REQUEST", "권리침해 요청"], ["REPORT_OR_OBJECTION", "신고나 이의"]];
export const REVIEW_RIGHTS_NOTIFY: CodeList = [["PHONE", "전화"], ["EMAIL", "이메일"]];
export const REVIEW_PHOTO_INSPECTION: CodeList = [["PENDING", "검사 중"], ["PASSED", "통과"], ["BLOCKED", "차단됨"]];

// 할인·쿠폰 (22번, 서버 com.shop.promotion). 첫 범위는 쿠폰 3종 (IM-1407 A). 고를 수 없는 값은 _PICK 목록에서 뺀다
export const DISCOUNT_TYPE: CodeList = [["PRODUCT_COUPON", "상품 쿠폰"], ["CART_COUPON", "장바구니 쿠폰"], ["DELIVERY_FEE_COUPON", "배송비 쿠폰"]];
export const DISCOUNT_BENEFIT: CodeList = [["FIXED_AMOUNT", "정액"], ["RATE", "정률"], ["FREE_SHIPPING", "무료배송"]];
export const DISCOUNT_STATUS: CodeList = [
  ["SCHEDULED", "시작 예정"], ["RUNNING", "진행 중"], ["ENDED", "종료"], ["STOPPED", "중지"], ["APPROVAL_PENDING", "결재 대기"], ["APPROVAL_REJECTED", "반려"], ["APPROVAL_REVOKED", "요청 거둠"], ["BUDGET_EXHAUSTED", "예산 소진"], ["ISSUE_EXHAUSTED", "발급 소진"],
];
export const DISCOUNT_APPROVAL_STATUS: CodeList = [["PENDING", "결재 대기"], ["APPROVED", "승인"], ["REJECTED", "반려"], ["REVOKED", "요청 거둠"]];
export const DISCOUNT_APPROVAL_TYPE: CodeList = [["INITIAL_START", "최초 시작"], ["CHANGE_BEFORE_START", "시작 전 변경"], ["CHANGE_AFTER_START", "시작 뒤 변경"]];
export const DISCOUNT_APPROVAL_TRIGGER: CodeList = [["RATE_EXCEEDED", "할인율이 기준을 넘음"], ["COST_EXCEEDED", "비용이 기준을 넘음"], ["COST_NOT_CALCULABLE", "비용을 계산할 수 없음"], ["RATE_COST_EXCEEDED", "할인율과 비용이 기준을 넘음"], ["RATE_EXCEEDED_COST_NOT_CALCULABLE", "할인율이 기준을 넘고 비용을 계산할 수 없음"]];
export const DISCOUNT_COST_BASIS: CodeList = [["BUDGET_AMOUNT", "예산 금액"], ["ISSUE_LIMIT", "총 발급 수 × 한 장의 최대 할인액"], ["NO_ISSUE_LIMIT", "총 발급 수를 정하지 않음"], ["NO_MAX_DISCOUNT", "한 장의 최대 할인액을 알 수 없음"], ["NO_BUDGET", "예산을 정하지 않음"]];
export const DISCOUNT_REJECTION_REASON: CodeList = [["DISCOUNT_TOO_HIGH", "할인 과다"], ["COST_TOO_HIGH", "비용 과다"], ["TARGET_INAPPROPRIATE", "대상 부적절"], ["INSUFFICIENT_BASIS", "근거 부족"], ["OTHER", "기타"]];
export const COUPON_PACK_TYPE: CodeList = [["GRADE_MONTHLY", "등급 월 쿠폰"], ["JOIN", "가입"], ["FIRST_PURCHASE", "첫 구매"]];
export const COUPON_PACK_STOP: CodeList = [["OPERATION_ENDED", "운영 종료"], ["INPUT_ERROR", "입력 오류"], ["REPLACED", "다른 팩으로 바꿈"], ["OTHER", "기타"]];
export const COUPON_PACK_ITEM_STOP: CodeList = [["INPUT_ERROR", "입력 오류"], ["POLICY_STOPPED", "쿠폰 정책이 멈춤"], ["BUDGET", "예산"], ["OTHER", "기타"]];
export const CAMPAIGN_TYPE: CodeList = [["SEASON_SALE", "시즌 할인"], ["NEW_ARRIVAL", "신상품"], ["BRAND", "브랜드"], ["ANNIVERSARY", "기념일"], ["CUSTOMER_RETENTION", "고객 유지"], ["STOCK_CLEARANCE", "재고 정리"]];
export const CAMPAIGN_STATUS: CodeList = [["PLANNING", "기획 중"], ["CONFIRMED", "확정"], ["CLOSED", "종료"], ["CANCELED", "취소"]];
export const CAMPAIGN_COST_BASIS: CodeList = [["BUDGET", "정책의 예산"], ["COMPUTED", "계산한 최대 비용"], ["UNCAPPED", "상한 없음"], ["STOPPED_USED", "중지하기 전에 쓴 금액"]];
export const DISCOUNT_STOP_REASON: CodeList = [["PLANNED_END", "정상 조기 종료"], ["INPUT_ERROR", "입력 오류"], ["OTHER", "기타"]];
export const COUPON_ISSUE_METHOD: CodeList = [["AUTO", "자동 발급"], ["DOWNLOAD", "다운로드"], ["CODE_ENTRY", "코드 입력"], ["ADMIN_GRANT", "관리자 지급"]];
export const COUPON_ISSUE_METHOD_PICK = COUPON_ISSUE_METHOD.filter(([c]) => c === "CODE_ENTRY" || c === "ADMIN_GRANT");
export const COUPON_USAGE_PERIOD: CodeList = [["FIXED_END", "정한 날까지"], ["DAYS_AFTER_ISSUE", "받은 날부터 며칠"]];
export const COUPON_LIMIT_PERIOD: CodeList = [["ALL", "전체 기간"], ["YEAR", "해마다"], ["MONTH", "달마다"]];
export const DISCOUNT_TARGET_TYPE: CodeList = [["STYLE", "상품"], ["STYLE_COLOR", "상품의 컬러"], ["CATEGORY", "관리 분류"], ["BRAND", "브랜드"], ["SEASON", "시즌"], ["MEMBER_GRADE", "회원 등급"]];
export const DISCOUNT_INCLUSION: CodeList = [["INCLUDE", "포함"], ["EXCLUDE", "제외"]];
export const COUPON_GRANT_RESULT: CodeList = [
  ["ISSUED", "지급함"], ["ALREADY_ISSUED", "이미 지급함 (이번 요청)"], ["MEMBER_NOT_FOUND", "없는 회원번호"], ["COUPON_MEMBER_NOT_ELIGIBLE", "이 쿠폰의 조건에 맞지 않는 회원"], ["COUPON_LIMIT_REACHED", "1인 한도만큼 받음"],
  ["COUPON_SOLD_OUT", "총 발급 수나 예산을 다 씀"], ["COUPON_NOT_ISSUABLE", "지금 발급할 수 없는 정책"], ["COUPON_ISSUE_CONFLICT", "같은 요청으로 다른 쿠폰이 있음"],
];
export const DISCOUNT_EXCLUSION_REASON: CodeList = [["NEW_ARRIVAL", "신상품"], ["LIMITED_EDITION", "한정판"], ["ALREADY_DISCOUNTED", "이미 특가"], ["LOW_MARGIN", "마진 부족"], ["BRAND_REQUEST", "브랜드 요청"], ["OTHER", "기타"]];
export const COUPON_STATUS: CodeList = [["AVAILABLE", "사용 가능"], ["RESERVED", "결제 대기 주문이 잡음"], ["USED", "사용함"], ["EXPIRED", "만료"], ["REVOKED", "거둠"]];
export const COUPON_ISSUE_ROUTE: CodeList = [
  ["JOIN", "가입"], ["FIRST_PURCHASE", "첫 구매"], ["BIRTHDAY", "생일"], ["GRADE_COUPON_PACK", "등급 쿠폰팩"], ["DOWNLOAD", "다운로드"], ["CODE_ENTRY", "코드 입력"], ["ADMIN_GRANT", "관리자 지급"], ["CLAIM_COMPENSATION", "클레임 보상"],
];
export const COUPON_EVENT: CodeList = [["ISSUED", "발급"], ["RESERVED", "주문이 잡음"], ["RESERVATION_RELEASED", "주문에서 풀림"], ["USED", "사용"], ["RESTORED", "복원"], ["EXPIRED", "만료"], ["REVOKED", "거둠"], ["MEMBER_MERGED", "회원 병합으로 옮김"]];
export const COUPON_EVENT_REASON: CodeList = [
  ["PAYMENT_EXPIRED", "결제 기한 지남"], ["PAYMENT_FAILED", "결제 실패"], ["CANCELED_BEFORE_PAYMENT", "결제 전 취소"], ["ORDER_CANCELED", "주문 취소"], ["ORDER_RETURNED", "반품"], ["MERGE_LIMIT", "병합 뒤 한도 넘음"], ["POLICY_STOPPED", "정책 중지"], ["ADMIN_REVOKED", "관리자가 거둠"],
];

// 고객센터 (22번, 서버 18번 V96·V97)
export const INQUIRY_STATUS: CodeList = [["RECEIVED", "접수"], ["IN_PROGRESS", "처리 중"], ["WAITING_CUSTOMER", "고객 답변 대기"], ["ANSWERED", "답변 완료"], ["CLOSED", "종료"], ["WITHDRAWN", "철회"]];
export const INQUIRY_CLOSE_REASON: CodeList = [["AGENT_CLOSED", "상담원 종료"], ["DUPLICATE_SPAM", "중복·스팸"], ["ANSWER_PERIOD_PASSED", "답변 뒤 기간 지남"], ["NO_CUSTOMER_RESPONSE", "고객 무응답"], ["MEMBER_WITHDRAWN", "회원 탈퇴"]];
/** 악성 표시의 까닭 (CL-224 A. 서버의 값이 정해지면 맞춤). 불만이나 낮은 만족도는 까닭이 아니다 */
export const INQUIRY_ABUSE_REASON: CodeList = [["INSULT", "욕설·비방"], ["THREAT", "협박"], ["SEXUAL", "성적인 말"], ["REPEATED", "같은 글 되풀이"], ["OTHER", "기타"]];
export const INQUIRY_KIND: CodeList = [["GENERAL", "일반"], ["RIGHTS_INFRINGEMENT", "권리침해 요청"], ["AFTER_SERVICE", "A/S 접수"], ["PRIVACY_REQUEST", "개인정보 요구"]];
export const INQUIRY_TYPE: CodeList = [
  ["DELIVERY_STATUS", "배송 조회·지연"], ["DELIVERY_ADDRESS_CHANGE", "배송지 변경"], ["DELIVERY_SHORTAGE_DAMAGE", "미수령·훼손 신고"], ["ORDER_CHANGE", "주문 변경·취소"], ["PAYMENT_REFUND", "결제·환불"], ["RETURN", "반품"], ["EXCHANGE", "교환"],
  ["PRODUCT_INFO", "상품 정보·사이즈"], ["AFTER_SERVICE", "A/S·수선"], ["ACCOUNT", "회원 정보·탈퇴"], ["BENEFIT", "등급·혜택"], ["PRIVACY_REQUEST", "개인정보 요구"], ["RIGHTS_INFRINGEMENT", "권리침해 요청"], ["OTHER_INQUIRY", "기타 문의"],
];
/** 문의 유형의 대분류. 자주 묻는 질문의 분류로도 쓴다 */
export const INQUIRY_GROUP: CodeList = [["DELIVERY", "배송"], ["ORDER_PAYMENT", "주문·결제"], ["CLAIM", "교환·반품"], ["PRODUCT", "상품"], ["MEMBER", "회원·혜택"], ["PRIVACY_RIGHTS", "개인정보·권리침해"], ["ETC", "기타"]];
export const INQUIRY_WRITER: CodeList = [["CUSTOMER", "고객"], ["AGENT", "상담원"], ["SYSTEM", "시스템"]];
export const QUESTION_TYPE: CodeList = [["SIZE", "사이즈"], ["MATERIAL", "소재"], ["CARE", "세탁·관리"], ["DELIVERY", "배송"], ["RESTOCK", "재입고"], ["OTHER", "기타"]];
export const QUESTION_HIDDEN_REASON: CodeList = [["ABUSIVE", "욕설·비방"], ["ADVERTISEMENT", "광고"], ["PERSONAL_INFO_EXPOSED", "개인정보 노출"], ["OTHER", "기타"], ["WRITER_REQUEST", "작성자가 지움"]];

// 기획전·공지 (22번, 서버 18번 V103). 상품 순서는 서버가 받는 셋만
export const EXHIBITION_TYPE: CodeList = [["CAMPAIGN", "일반 기획전"], ["COLLECTION", "컬렉션"], ["SALE", "세일"], ["BRAND_WEEK", "브랜드 위크"], ["NEW_ARRIVAL", "신상품"]];
export const NOTICE_TYPE: CodeList = [["GENERAL", "일반"], ["EVENT_RESULT", "이벤트 결과"], ["PII_BREACH", "개인정보 유출"], ["REVIEW_POLICY", "상품평 운영 정책"], ["TERMS_CHANGE", "약관·처리방침 변경"]];
export const DISPLAY_STATUS: CodeList = [["DRAFT", "작성"], ["IN_REVIEW", "검수 대기"], ["SCHEDULED", "예약"], ["PUBLISHED", "공개"], ["ENDED", "종료"], ["REVOKED", "철회"], ["EMERGENCY_HIDDEN", "긴급 숨김"]];
export const DISPLAY_SORT: CodeList = [["RECOMMEND", "정한 순서"], ["NEW", "신상품순"], ["PRICE_ASC", "낮은 가격순"]];
export const PUBLISH_CHANGE_REASON: CodeList = [["WORDING_CHANGE", "문구 수정"], ["BENEFIT_CHANGE", "혜택 변경"], ["ERROR_CORRECTION", "잘못된 내용 바로잡음"], ["INITIAL", "처음 공개"], ["REPUBLISHED", "다시 공개"]];
export const PUBLISH_END_REASON: CodeList = [["NEW_VERSION", "새 내용으로 바뀜"], ["PERIOD_ENDED", "기간 끝"], ["REVOKED", "철회"], ["EMERGENCY_HIDDEN", "긴급 숨김"]];
// 메인 화면 편성과 고객 메뉴 (22번, 서버 HomePageService·MenuAdminService)
export const HOME_SECTION: CodeList = [["BANNER", "배너"], ["PRODUCT_LIST", "상품 줄"], ["AUTO", "신상품 줄"], ["EXHIBITION_LIST", "기획전 줄"], ["TEXT", "글"]];
export const BANNER_LAYOUT: CodeList = [["HERO", "화면 가득 크게"], ["IMAGE_LEFT", "사진 왼쪽"], ["IMAGE_RIGHT", "사진 오른쪽"], ["TILE", "타일"]];
export const HOME_TARGET: CodeList = [["PRODUCT", "상품"], ["EXHIBITION", "기획전"], ["CONTENT", "매거진·룩북"], ["MENU", "고객 메뉴"], ["URL", "주소"]];
export const DISPLAY_GENDER: CodeList = [["MALE", "남성"], ["FEMALE", "여성"], ["UNISEX", "공용"]];
export const MENU_SORT: CodeList = [["NEW", "신상품순"], ["PRICE_ASC", "낮은 가격순"]];
export const MENU_RULE: CodeList = [["CATEGORY", "관리 분류"], ["GENDER", "성별"], ["BRAND", "브랜드"], ["SEASON", "시즌"]];
export const MENU_INCLUSION: CodeList = [["INCLUDE", "넣기"], ["EXCLUDE", "빼기"]];
export const MENU_STOP: CodeList = [["MERGED", "다른 메뉴와 합침"], ["RESTRUCTURED", "메뉴를 다시 짬"], ["SEASON_END", "시즌이 끝남"], ["OTHER", "기타"]];
export const DISPLAY_ITEM_KEY: CodeList = [
  ["name", "고객에게 보일 이름"], ["summary", "요약"], ["benefitNotice", "혜택과 유의 사항"], ["maxDiscountRt", "최대 할인율 문구"], ["pcImageUrl", "PC 이미지"], ["mobileImageUrl", "모바일 이미지"], ["startAt", "시작"], ["endAt", "종료"],
  ["channels", "보일 채널"], ["detailPriority", "상품 상세에 보임"], ["sections", "탭과 상품"], ["title", "제목"], ["body", "본문"], ["topFixed", "맨 위 고정"],
  ["thumbnail", "목록 사진"], ["thumbnailAlt", "목록 사진 설명"], ["blocks", "본문과 연결한 상품"], ["usageUntil", "사진을 쓸 수 있는 날"], ["sponsorText", "광고 표시 문구"], ["type", "종류"],
];
/** 매거진·룩북 (22번, PM-404 B, IM-1418 A. 서버의 값이 정해지면 맞춤) */
export const CONTENT_TYPE: CodeList = [["LOOK", "코디"], ["LOOKBOOK", "룩북"], ["MAGAZINE", "매거진"]];
export const CONTENT_BLOCK: CodeList = [["TEXT", "글"], ["PHOTO", "사진"], ["PRODUCTS", "상품 묶음"]];
export const CONTENT_USAGE: CodeList = [["NONE", "제한 없음"], ["OK", "쓸 수 있음"], ["ENDS_BEFORE_POST", "게시 종료보다 먼저 끝남"], ["EXPIRED", "지남"]];
// ---------------------------------------------------------------- 배송 사고 (13번, 값은 배송 정의서와 16번의 계약 5장)
export const ACCIDENT_KIND: CodeList = [["shipment", "출고 박스"], ["pickup", "회수 박스"]];
export const ACCIDENT_TYPE: CodeList = [["TOTAL_LOSS", "전부 분실"], ["PARTIAL_LOSS", "일부 분실"], ["DAMAGE", "훼손"], ["DELAY", "연착"], ["MISDELIVERY", "오배송"]];
/** 처리 순서 그대로 */
export const ACCIDENT_STATUS: CodeList = [
  ["RECEIVED", "접수"], ["COURIER_NOTIFIED", "택배사 통지"], ["COURIER_ACCEPTED", "접수 확인"], ["COMPENSATION_CLAIMED", "배상 청구"], ["COMPENSATION_DECIDED", "배상 결정"], ["CLOSED", "종결"],
];
export const ACCIDENT_DETECTION: CodeList = [["COURIER_NOTICE", "택배사가 알려 줌"], ["CUSTOMER_REPORT", "고객이 알려 줌"], ["RETURN_INSPECTION", "반품 확인 중 발견"], ["INTERNAL_CHECK", "우리가 확인"]];
export const ACCIDENT_METHOD: CodeList = [["BANK_TRANSFER", "계좌 이체"], ["FREIGHT_OFFSET", "운임에서 뺌"], ["MIXED", "섞어서"]];
export const ACCIDENT_DECISION: CodeList = [["APPROVED_FULL", "전액 승인"], ["APPROVED_PARTIAL", "일부 승인"], ["REJECTED", "거절"]];
export const ACCIDENT_CLOSE_REASON: CodeList = [
  ["CLAIM_WITHDRAWN", "청구 철회"], ["NO_LOSS", "손해 없음"], ["DUPLICATE_CASE", "중복 접수"], ["LIABILITY_EXPIRED", "책임 기간 지남"],
  ["SETTLEMENT_CONFIRMED", "승인액을 모두 받음"], ["REJECTION_ACCEPTED", "거절을 받아들임"],
];
/** 사고 승인 요청의 유형과 상태 (배송 DC-281 A, DC-282 A) */
export const APPROVAL_TYPE: CodeList = [["REDUCED_SETTLEMENT", "덜 받기"], ["CLAIM_AMOUNT_REDUCTION", "청구액 낮추기"], ["CLAIM_WITHDRAWAL", "청구 철회"], ["DUPLICATE_CLAIM", "다시 청구"], ["COMPENSATION_REPAYMENT", "배상금 돌려주기"]];
export const APPROVAL_STATUS: CodeList = [["PENDING", "대기"], ["APPROVED", "승인"], ["REJECTED", "반려"], ["WITHDRAWN", "철회"], ["INVALIDATED", "무효"]];
/** 상태 이력에 남는 배상 처리 (서버 CompensationService의 까닭 코드) */
export const ACCIDENT_EVENT: CodeList = [
  ["COMPENSATION_CLAIMED", "배상 청구"], ["COURIER_DECIDED", "택배사 결정"], ["DECISION_CORRECTED", "결정 고침"], ["OBJECTION_FILED", "이의 제기"], ["REDUCTION_APPROVED", "덜 받기로 승인"], ["DUPLICATE_CLAIM_APPROVED", "다시 청구 승인"],
  ["COMPENSATION_REPAYMENT_APPROVED", "배상금 반환 승인"],
];
export const ACCIDENT_DEADLINE: CodeList = [["NOTICE", "통지"], ["SUPPLEMENT", "서류 보완"], ["COMPENSATION", "배상"], ["LIABILITY", "책임 소멸"]];

/** 자주 쓰는 제조국 (ISO 3166-1 alpha-2). 국가 공통코드 그룹(COUNTRY)은 파일 적재 예정이라 화면 목록 + 직접 입력 (반영 해석). 목록에 없는 코드의 이름은 countryName */
export const COUNTRY: CodeList = [
  ["KR", "대한민국"], ["CN", "중국"], ["VN", "베트남"], ["IT", "이탈리아"], ["PT", "포르투갈"], ["IN", "인도"],
  ["BD", "방글라데시"], ["ID", "인도네시아"], ["TR", "튀르키예"], ["JP", "일본"], ["FR", "프랑스"], ["US", "미국"], ["GB", "영국"], ["ES", "스페인"],
];

/** 나라 이름: 목록에 없는 나라도 코드 대신 이름으로 (STB-107). ISO가 나라에 주지 않는 코드(ZZ, XA 등)와 코드가 아닌 값은 그대로 */
const REGION = new Intl.DisplayNames(["ko"], { type: "region", fallback: "none" });
export function countryName(c: string): string {
  const own = COUNTRY.find(([k]) => k === c)?.[1];
  return own ?? (/^(?!AA|ZZ|Q[M-Z]|X[A-JL-Z])[A-Z]{2}$/.test(c) ? REGION.of(c) ?? c : c);
}

/** 글을 AI가 쓰지 않는 도우미의 표지 (AI-141 B, AI-표지 B): AI가 한 일이 무엇인지 그대로 적는다. 나머지는 "AI 제안 · 확정 전" */
export const AI_BADGE: Record<string, string> = {
  AD_LABEL_REVIEW: "AI가 선택한 확인 항목",
  PRICE_REVIEW: "시스템 검증 결과 및 AI 분석 참고 정보",
};
// 오지 않은 반품 상품의 심사 (22번, CL-220). 단계는 목록의 STAGE, 한 일은 이력의 사유 코드
export const LOST_CLAIM_STAGE: CodeList = [["START", "심사 시작 전"], ["REVIEW", "결정 대기"], ["REJECTED", "거절함"], ["APPROVED", "승인함"]];
export const LOST_CLAIM_STEP: CodeList = [["LOST_CLAIM_REVIEW_REQUESTED", "심사 요청"], ["LOST_CLAIM_APPROVED", "승인"], ["LOST_CLAIM_REJECTED", "거절"], ["LOST_CLAIM_OBJECTED", "고객의 이의"]];
export const LOST_CLAIM_OPINION: CodeList = [["ACCEPT", "환불해 주는 것이 맞음"], ["REJECT", "환불하지 않는 것이 맞음"]];

// 어울리는 상품 (22번, PC-406 A, 서버 18번)
export const RELATION_TYPE: CodeList = [["COORDINATION", "함께 입기"], ["SETUP_PAIR", "셋업 짝"], ["SUBSTITUTE", "품절 때 대신"], ["SUCCESSOR", "후속 상품"]];
export const RELATION_STATUS: CodeList = [
  ["VISIBLE", "보임"], ["HIDDEN", "숨김"], ["BEFORE_PERIOD", "기간 전"], ["ENDED", "끝남"], ["WAITING", "기준 상품이 품절되면 보임"], ["SOLD_OUT", "품절"], ["SUSPENDED", "판매 중지"], ["DISCONTINUED", "단종"], ["NOT_DISPLAYED", "진열하지 않음"],
];
/** 목록에 없는 코드가 이미 쓰이고 있으면 (상품 고시, 저장된 값) 그 코드도 고를 수 있게 뒤에 붙인다 */
export const countriesWith = (used: readonly (string | null | undefined)[]): CodeList =>
  [...COUNTRY, ...[...new Set(used)].filter((c): c is string => !!c && !COUNTRY.some(([k]) => k === c)).map((c): readonly [string, string] => [c, c])];

/** 4차 협력사·발주 (30번, 설계 원본 sou/data.py CODES) */
export const SUPPLIER_TRADE_STATUS: CodeList = [["REVIEWING", "신규 검토"], ["ACTIVE", "거래 중"], ["NEW_ORDER_HOLD", "신규 발주 보류"], ["TERMINATED", "거래 종료"]];
export const COMPANY_SIZE: CodeList = [["SME", "중소기업"], ["MIDSIZE", "중견기업"], ["LARGE", "대기업"], ["OVERSEAS", "해외 법인"]];
/** 선급과 잔금(PREPAID_BALANCE), 임가공(CMT)은 처음에 열지 않아 고를 수 없다 (WC-435 A) */
export const PAYMENT_TERM: CodeList = [["MONTH_END", "월말 마감"], ["SHIPMENT_BASED", "선적 기준"], ["RECEIPT_BASED", "입고 기준"]];
export const PRODUCTION_METHOD: CodeList = [["FOB", "완사입"], ["ODM", "ODM"]];
export const PURCHASE_ORDER_STATUS: CodeList = [
  ["DRAFT", "작성 중"], ["APPROVAL_PENDING", "결재 대기"], ["CONFIRMED", "발주 확정"], ["RECEIVED", "입고 완료"], ["CANCELING", "취소 정산 중"], ["CANCELED", "취소"],
];
/** 거래 종료를 막는 남은 일 (서버 openWork의 종류) */
export const SUPPLIER_OPEN_WORK: CodeList = [["PURCHASE_ORDER", "끝나지 않은 발주"], ["PURCHASE_ORDER_CHANGE", "끝나지 않은 발주 변경"], ["RECEIPT", "끝나지 않은 입고·검수"]];
export const PURCHASE_ORDER_CHANGE_REASON: CodeList = [
  ["QTY_CHANGE", "수량 변경"], ["DUE_CHANGE", "납기 변경"], ["PRICE_CHANGE", "단가 변경"], ["OVER_DELIVERY_ACCEPTED", "초과분 수락"], ["REMAINDER_CANCELED", "잔량 취소"],
  ["COST_ADJUSTMENT_REQUEST", "공급원가 변동 조정 신청"], ["ORDER_CANCEL", "발주 취소"], ["OTHER", "기타"],
];
export const PURCHASE_ORDER_CHANGE_STATUS: CodeList = [["REQUESTED", "요청"], ["AGREED", "협력사 합의"], ["APPROVED", "결재"], ["APPLIED", "반영"], ["REJECTED", "반려"]];
export const CHANGE_REQUEST_SIDE: CodeList = [["COMPANY", "본사"], ["SUPPLIER", "협력사"]];
/** 납기를 늦출 때의 까닭. 입고 예정(INV_INBOUND_PLAN)에 저장되는 값 4개. 납기 확인·공정 일정의 까닭 7개와 다른 목록이다 */
export const DUE_DELAY_REASON: CodeList = [["PRODUCTION_DELAY", "생산 지연"], ["CARGO_SHIPMENT_DELAY", "선적 지연"], ["QUALITY_ISSUE", "품질 문제"], ["OTHER", "기타"]];
export const ORDER_DOCUMENT_KIND: CodeList = [["INITIAL", "최초"], ["CHANGE", "변경"]];
export const ORDER_DOCUMENT_STATUS: CodeList = [["DRAFT", "작성 중"], ["ISSUED", "지금 효력 있음"], ["SUPERSEDED", "대체됨"]];
export const DOCUMENT_ISSUE_METHOD: CodeList = [["E_CONTRACT", "전자계약"], ["EMAIL", "이메일"], ["PAPER", "종이"]];
export const DOCUMENT_SIGN_METHOD: CodeList = [["E_SIGNATURE", "전자서명"], ["SEAL", "기명날인"]];
export const PRICE_LINKAGE: CodeList = [["LINKED", "연동"], ["EXEMPT_90_DAYS", "기재 예외 90일 이내"], ["EXEMPT_100M", "기재 예외 1억 이하"], ["NOT_LINKED_AGREED", "미연동 합의"]];
/** 발주서를 발급하려면 있어야 하는데 빈 칸 (서버 missing의 이름) */
export const ORDER_TERM_MISSING: CodeList = [
  ["file", "발주서 파일"], ["issueMethodCd", "발급 방법"], ["signMethodCd", "서명 방법"], ["inspectionMethodCn", "검사 방법과 시기"], ["paymentMethodCn", "대금 지급 방법과 기일"], ["priceLinkageCd", "하도급 대금 연동"],
];
/** 입고 작업의 상태 */
export const RECEIPT_WORK_STATUS: CodeList = [["WAITING", "대기"], ["IN_PROGRESS", "진행 중"], ["COMPLETED", "완료"], ["CANCELED", "취소"]];

/** 4차 협력사 대금·업체 반품·입고 원가 (30번, V134 공통코드와 같은 이름) */
export const SUPPLIER_PAYMENT_STATUS: CodeList = [
  ["DRAFT", "작성"], ["SUPPLIER_CONFIRMED", "협력사 확인"], ["REQUESTED", "지급 요청"], ["APPROVED", "승인"], ["SENDING", "송금 중"], ["RESULT_UNKNOWN", "결과 불명"], ["FAILED", "송금 실패"],
  ["PAID", "지급 완료 (사람이 확인함)"], ["RECONCILED", "은행과 맞춤"], ["CANCELED", "취소"],
];
/** 선급과 지연 이자는 아직 열지 않아 작성 화면의 선택지에서 뺀다 */
export const SUPPLIER_PAYMENT_TYPE: CodeList = [["MONTHLY", "월 정산"], ["BALANCE", "잔금"], ["NETTING", "서로 지움"], ["PREPAYMENT", "선급"], ["LATE_INTEREST", "지연 이자"]];
export const SUPPLIER_PAYMENT_DUE_BASE: CodeList = [["RECEIPT_DATE", "받은 날"], ["TAX_INVOICE_DATE", "약정한 세금계산서 발행일"]];
export const SUPPLIER_EVIDENCE_TYPE: CodeList = [["TAX_INVOICE", "전자 세금계산서"], ["INVOICE_EXEMPT", "계산서 (면세)"]];
export const FOREIGN_EVIDENCE_TYPE: CodeList = [["FOREIGN_INVOICE", "해외 거래명세서"]];
export const PURCHASE_LEDGER_EVENT: CodeList = [["CONFIRM", "매입 확정"], ["DEDUCTION", "차감"], ["CORRECTION", "정정"], ["SUPPLIER_REFUND", "협력사 반환"], ["PREPAYMENT_OFFSET", "선급 상계"], ["PREPAYMENT_REFUND", "선급 반환"]];
export const PURCHASE_DEDUCTION_REASON: CodeList = [["DEFECT", "불량 차감"], ["DELAY_PENALTY", "납기 지연 배상"], ["AGREED_REDUCTION", "합의 감액"], ["OTHER", "기타"]];
/** 받은 회사 계좌 (공통코드 COMPANY_BANK_ACCOUNT, V159) */
export const COMPANY_BANK_ACCOUNT: CodeList = [["OPERATING", "운영 계좌"], ["REFUND", "환불·출금 계좌"]];
export const VENDOR_RETURN_STATUS: CodeList = [["DRAFT", "작성"], ["APPROVED", "승인"], ["CARRIED_OUT", "반출됨"], ["COMPLETED", "완료"], ["CANCELED", "취소"]];
export const VENDOR_RETURN_TYPE: CodeList = [["RETURN_DEDUCT", "반품 후 차감"], ["RETURN_REPLACE", "반품 후 대체 납품"], ["DEDUCT_ONLY", "반품 없이 차감"]];
export const VENDOR_RETURN_FAULT: CodeList = [["SUPPLIER", "협력사"], ["COMPANY_MATERIAL_DEFECT", "회사가 준 원재료 불량"], ["COMPANY_MATERIAL_DELAY", "회사의 원재료 공급 지연"], ["OTHER", "기타"]];
export const RECEIPT_COST_STATUS: CodeList = [["PROVISIONAL", "임시"], ["CONFIRMED", "확정"]];
// 운영자재 (4차, 30번, IM-1597 A)
export const SUPPLY_TYPE: CodeList = [["BOX", "택배 박스"], ["POLY_BAG", "폴리백"], ["CUSHIONING", "완충재"], ["TAPE", "테이프"], ["LABEL", "라벨"], ["BUTTON", "단추"], ["THREAD", "실"], ["ZIPPER", "지퍼"], ["OTHER_REPAIR_MATERIAL", "기타 수선 부자재"]];
export const SUPPLY_UNIT: CodeList = [["PIECE", "개"], ["ROLL", "롤"], ["SHEET", "장"]];
export const SUPPLY_ITEM_STOP: CodeList = [["PREPARING", "사용 시작 전"], ["OPERATION_ENDED", "더 쓰지 않음"], ["REPLACED", "다른 품목으로 바꿈"], ["OTHER", "기타"]];
export const SUPPLY_LEDGER_REASON: CodeList = [
  ["OPENING_STOCK", "처음 수량"], ["PURCHASE_INBOUND", "구매 입고"], ["PACKAGING_USE", "포장에 씀"], ["REPAIR_MATERIAL_USE", "수선에 씀"], ["STOCKTAKE_ADJUSTMENT", "실사 조정"], ["DISPOSAL", "폐기"], ["VENDOR_RETURN", "업체 반품"], ["BULK_SALE", "매각"],
  ["TRANSFER_OUT", "다른 창고로 보냄"], ["TRANSFER_IN", "다른 창고에서 받음"],
];
export const SUPPLY_PURCHASE_STATUS: CodeList = [["PLANNED", "오는 중"], ["PARTIALLY_RECEIVED", "일부 받음"], ["COMPLETED", "끝남"], ["CANCELED", "취소"]];
export const SUPPLY_TRANSFER_STATUS: CodeList = [["IN_TRANSIT", "이동 중"], ["DONE", "끝남"], ["CANCELED", "취소"]];
/** 인도 조건: 어디서 물건이 우리 것이 되나 (외화 거래에서만 국내 납품이 아닌 것을 고른다) */
export const INCOTERMS: CodeList = [["DOMESTIC", "국내 납품"], ["FOB", "선적항에서 배에 실을 때 (FOB)"], ["CIF", "운임·보험료 포함 (CIF)"], ["DDP", "관세까지 내고 우리 창고로 (DDP)"]];
// 생산 계획과 진행 (4차, 30번, IM-1593 A)
export const PRODUCTION_PLAN_STATUS: CodeList = [["DRAFT", "작성"], ["APPROVED", "승인"], ["ORDERED", "발주함"], ["CLOSED", "끝남"], ["CANCELED", "취소"]];
export const COST_METHOD: CodeList = [["FOB", "완사입"], ["CMT", "임가공"], ["ODM", "ODM"]];
export const PRODUCTION_STEP: CodeList = [["FABRIC_INBOUND", "원단 입고"], ["CUTTING", "재단"], ["SEWING", "봉제"], ["FINISHING", "마무리"], ["FINAL_INSPECTION", "최종 검품"], ["EX_FACTORY", "공장 출고"], ["SHIPPING", "선적"]];
export const PRODUCTION_DELAY: CodeList = [["FABRIC_DELAY", "원단 입고 지연"], ["PRODUCTION_DELAY", "생산 지연"], ["QUALITY_REWORK", "품질 재작업"], ["SHIPPING_DELAY", "선적 지연"], ["CUSTOMS_DELAY", "통관 지연"], ["COMPANY_CAUSE", "우리 쪽 까닭"], ["OTHER", "기타"]];
export const CONFIRM_CHANNEL: CodeList = [["PHONE", "전화"], ["EMAIL", "이메일"], ["MESSENGER", "메신저"], ["VISIT", "방문"]];
export const FACTORY_INSPECTION_KIND: CodeList = [["INLINE", "중간 검품"], ["FINAL", "최종 검품"]];
export const FACTORY_JUDGMENT: CodeList = [["PASSED", "합격"], ["FAILED", "불합격"], ["CONDITIONAL", "조건부 합격"]];
export const SWATCH_STATUS: CodeList = [["STORED", "보관"], ["LENT", "빌려줌"], ["DISPOSED", "폐기"]];
// 해외 조달 (4차, 30번, IM-1594 A·IM-1595 A)
export const CARGO_STAGE: CodeList = [["SHIPPED", "운송 중"], ["ARRIVED", "도착"], ["DECLARED", "통관 중"], ["CLEARED", "통관 완료"]];
export const TRANSPORT_MODE: CodeList = [["SEA", "해상"], ["AIR", "항공"], ["EXPRESS", "특송"]];
export const LANDED_COST_TYPE: CodeList = [["SEA_FREIGHT", "해상 운임"], ["AIR_FREIGHT", "항공 운임"], ["DOMESTIC_FREIGHT", "국내 운임"], ["CUSTOMS_FEE", "통관 수수료"], ["CUSTOMS_DUTY", "관세"], ["INSURANCE", "보험료"], ["INSPECTION_FEE", "검사비"], ["OTHER", "기타"]];
export const LANDED_CHARGE_STATUS: CodeList = [["RECEIVED", "받음"], ["ALLOCATED", "원가에 나눔"], ["CANCELED", "취소"]];
export const RATE_TYPE: CodeList = [["BASE_RATE", "매매기준율"], ["CUSTOMS_RATE", "과세환율"]];
// 해외 운송 손실 청구 (4차, 30번, IM-1607 A)
export const LOSS_CLAIM_TYPE: CodeList = [["INSURANCE", "보험금"], ["DUTY_REFUND", "관세 환급"], ["CARRIER_COMPENSATION", "운송사 배상"]];
export const LOSS_CLAIM_STATUS: CodeList = [["DRAFT", "작성 중"], ["SUBMITTED", "청구함"], ["DECIDED", "답 받음"], ["PARTIALLY_RECEIVED", "일부 받음"], ["RECEIVED", "모두 받음"], ["OVER_RECEIVED", "더 받음"], ["CLOSED_SHORT", "덜 받고 끝냄"], ["CANCELED", "취소"]];
export const LOSS_EVIDENCE_KIND: CodeList = [["LOSS_REPORT", "손실 보고서"], ["INSURANCE_POLICY", "보험 증권"], ["TRANSPORT_DOCUMENT", "운송 서류"], ["CUSTOMS_DOCUMENT", "통관 서류"], ["DECISION", "상대의 답"], ["OTHER", "그 밖"]];
// 협력사 지급 계좌 (4차, 30번, IM-1599 A). 은행은 시드 BANK 그룹(금융결제원 표준 코드)
export const SUPPLIER_ACCOUNT_STATUS: CodeList = [["REGISTERED", "확인 대기"], ["VERIFIED", "승인 대기"], ["APPROVED", "사용 중"], ["SUSPENDED", "멈춤"], ["ENDED", "끝남"], ["REJECTED", "반려"]];
export const ACCOUNT_VERIFY_METHOD: CodeList = [["PHONE", "전화"], ["VISIT", "방문"], ["VIDEO_CALL", "화상 통화"]];
export const ACCOUNT_CONTACT_SOURCE: CodeList = [["SUPPLIER_CONTACT", "저장된 담당자"], ["CONTRACT", "계약서"], ["OFFICIAL_REGISTRY", "공공 등록 정보"]];
export const TRADE_CURRENCY: CodeList = [["KRW", "원화 (KRW)"], ["USD", "미국 달러 (USD)"], ["CNY", "중국 위안 (CNY)"], ["VND", "베트남 동 (VND)"], ["EUR", "유로 (EUR)"], ["JPY", "일본 엔 (JPY)"]];
export const BANK: CodeList = [["002", "KDB산업은행"], ["003", "IBK기업은행"], ["004", "KB국민은행"], ["007", "수협은행"], ["011", "NH농협은행"], ["020", "우리은행"], ["023", "SC제일은행"], ["027", "한국씨티은행"], ["031", "iM뱅크"], ["032", "부산은행"], ["034", "광주은행"], ["035", "제주은행"], ["037", "전북은행"], ["039", "경남은행"], ["045", "새마을금고"], ["048", "신협"], ["071", "우체국"], ["081", "하나은행"], ["088", "신한은행"], ["089", "케이뱅크"], ["090", "카카오뱅크"], ["092", "토스뱅크"]];

// 4차 정산 (30번, docs/db/4차재설계/확정_정산20표.md의 값 목록)
export const SETTLEMENT_CLOSING_STATUS: CodeList = [["OPEN", "미마감"], ["PRE_CLOSED", "가마감"], ["CLOSED", "마감"], ["FINALIZED", "결산 확정"]];
export const SETTLEMENT_BALANCE_TYPE: CodeList = [["DEPOSIT", "예치금"], ["POINT_CONFIRMED", "적립금 확정"], ["POINT_EXPECTED", "적립금 예정"], ["UNRECOGNIZED_FREIGHT", "아직 비용이 아닌 운임"]];
export const VAT_EVIDENCE_TYPE: CodeList = [["CARD_SLIP", "카드전표"], ["CASH_RECEIPT", "현금영수증"], ["TAX_INVOICE", "세금계산서"], ["NONE", "증빙 없음"], ["IMPORT_TAX_INVOICE", "수입세금계산서"]];
export const VAT_LINE_KIND: CodeList = [["SALES", "일반 매출"], ["EMPLOYEE_DISCOUNT", "임직원 할인 차액"], ["FREE_SUPPLY", "무상 제공"], ["IMPORT_PURCHASE", "수입 매입"], ["DOMESTIC_PURCHASE", "국내 매입"], ["EXPENSE_PURCHASE", "경비 매입"]];
export const RECONCILIATION_KIND: CodeList = [["PG_FEE", "PG 정산·수수료"], ["PG_DEPOSIT", "PG 입금"], ["ESCROW_PAYOUT", "결제대금예치 지급"], ["BANK_WITHDRAWAL", "회사 계좌 출금"], ["COURIER_BILL", "택배 청구"], ["NOTIFICATION_BILL", "알림 청구"], ["EASY_PAY_PROMOTION", "외부 적립 청구"], ["STATISTICS", "통계 순매출"]];
export const DIFFERENCE_TYPE: CodeList = [["AMOUNT_MISMATCH", "금액 다름"], ["FEE_MISMATCH", "수수료 다름"], ["FEE_CONTRACT_MISSING", "수수료 계약 없음"], ["BOX_SIZE_MISMATCH", "박스 규격 다름"], ["COUNT_MISMATCH", "건수 다름"], ["ONLY_COUNTERPART", "상대에만 있음"], ["ONLY_OURS", "우리에만 있음"], ["COMPENSATION_MISMATCH", "배상 상계 다름"], ["ESCROW_OVERDUE", "예치 지급 지연"], ["UNIDENTIFIED_WITHDRAWAL", "주인 없는 출금"], ["STAT_NOT_DELIVERED", "통계: 배송 완료 전"], ["STAT_PRIOR_PAYMENT", "통계: 지난 달 결제분"], ["STAT_POINT_USED", "통계: 적립금 사용"], ["STAT_RETURN_TIMING", "통계: 반품 반영일"], ["STAT_OTHER", "통계: 기타"], ["STAT_UNEXPLAINED", "통계: 설명 안 되는 차이"], ["DUPLICATE_BILLED", "두 번 청구됨"], ["PAYEE_ACCOUNT_MISMATCH", "받은 계좌가 다름"]];
export const DIFFERENCE_STATUS: CodeList = [["OPEN", "미처리"], ["IN_PROGRESS", "처리 중"], ["RESOLVED", "해결"], ["EXPLAINED", "설명됨"]];
export const ADJUSTMENT_STATUS: CodeList = [["REQUESTED", "승인 대기"], ["APPROVED", "승인"], ["REJECTED", "반려"], ["WITHDRAWN", "거둠"]];
export const ADJUSTMENT_TYPE: CodeList = [
  ["CLOSED_MONTH_ADJUSTMENT", "마감 뒤 조정 (지난달 누락)"], ["REFUND_OVERPAYMENT_LOSS", "과다 환불 손실"], ["INVENTORY_VALUATION", "재고 평가 차이"], ["OTHER", "기타"], ["CHARGEBACK_LOSS", "차지백 손실"], ["LOSS_RECOVERY", "손실 회수"],
  ["COURIER_COMPENSATION", "택배사 배상"], ["AFFILIATE_CARRYOVER_LOSS", "제휴 이월 손실"], ["LATE_LANDED_COST", "늦은 부대비"], ["FOREIGN_EXCHANGE_DIFFERENCE", "환차손익"], ["BULK_SALE", "창고 일괄 매각"], ["TRANSIT_LOSS", "운송 중 손실"],
];
export const DIFFERENCE_RESOLUTION: CodeList = [["OUR_RECORD_FIXED", "우리 기록을 고침"], ["COUNTERPART_CORRECTED", "상대가 고침"], ["LOSS_POSTED", "손실로 처리"], ["ACCEPTED", "차이를 인정"], ["NEXT_PERIOD_MATCHED", "다음 기간에 맞음"]];
export const COST_BASIS_STATUS: CodeList = [["CONFIRMED", "확인됨"], ["ESTIMATED", "추정 승인"], ["UNKNOWN", "미확인"]];
export const TAXATION: CodeList = [["TAXABLE", "과세"], ["TAX_EXEMPT", "면세"]];
export const SETTLEMENT_FILE_TYPE: CodeList = [["PG_SETTLEMENT", "PG 정산"], ["COURIER_BILL", "택배 청구서"], ["NOTIFICATION_BILL", "알림 업체 청구서"], ["EASY_PAY_PROMOTION_BILL", "외부 적립 청구서"], ["BANK_STATEMENT", "은행 거래 내역"]];
export const SETTLEMENT_FILE_STATUS: CodeList = [["RECEIVED", "받음"], ["LOADED", "읽음"], ["FAILED", "읽지 못함"], ["SUPERSEDED", "새 파일로 바뀜"]];
export const SETTLEMENT_RUN_STATUS: CodeList = [["RUNNING", "도는 중"], ["COMPLETED", "끝남"], ["FAILED", "실패"]];
export const BANK_DIRECTION: CodeList = [["DEPOSIT", "입금"], ["WITHDRAWAL", "출금"]];
export const SETTLEMENT_MATCH_STATUS: CodeList = [["UNMATCHED", "안 맞춤"], ["MATCHED", "맞음"], ["DIFFERENT", "금액 다름"], ["EXCLUDED", "대상 아님"], ["RETURNED", "되돌아옴"]];
export const BANK_MATCH_TARGET: CodeList = [["PG_PAYOUT", "PG 지급"], ["DEPOSIT_WITHDRAWAL", "예치금 출금"], ["REFUND_TRANSFER", "계좌 송금 환불"], ["AFFILIATE_PAYOUT", "제휴 지급"], ["VENDOR_BILL", "업체 대금"], ["SUPPLIER_PAYMENT", "생산 협력사 대금"], ["COMPANY_TRANSFER", "회사 계좌 간 이체"], ["COURIER_COMPENSATION", "택배사 배상"], ["OTHER", "기타"], ["SUPPLIER_REFUND", "협력사 환급"]];
