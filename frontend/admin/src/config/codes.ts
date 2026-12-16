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
  ["CUSTOMER_WITHDRAWN", "고객 요청 철회"],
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

/** IDENTITY_CHECK_METHOD_CD */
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
  ["CANCEL_PENDING", "취소 처리 중"],
  ["CANCELED", "전체 취소"],
  ["PARTIALLY_CANCELED", "부분 취소"],
  ["PAID", "결제 완료"],
];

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

/** WAYBILL_STATUS_CD */
export const WAYBILL_STATUS: CodeList = [
  ["INVOICE_ISSUED", "송장 발번"],
  ["PICKED_UP", "집화"],
  ["IN_TRANSIT", "이동 중"],
  ["OUT_FOR_DELIVERY", "배송 출발"],
  ["DELIVERED", "배송 완료"],
  ["DELIVERY_FAILED", "배송 실패 (부재 등)"],
  ["RETURNING", "반송 중"],
  ["RETURNED", "반송 완료"],
  ["LOST", "분실"],
  ["INVOICE_CANCELED", "송장 취소"],
];

/** SHIPMENT_STATUS_CD */
export const SHIPMENT_STATUS: CodeList = [
  ["AWAITING_DISPATCH", "출발 대기"],
  ["SHIPPED", "출고 (창고 출발)"],
  ["IN_TRANSIT", "배송 중"],
  ["PARTIALLY_DELIVERED", "일부 배송 완료"],
  ["DELIVERED", "배송 완료"],
  ["RETURNING", "반송 중"],
  ["RETURNED", "반송 완료"],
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
  ["DLV_DELIVERED", "배송 완료 안내"],
  ["PAY_ABNORMAL_APPROVAL_CANCELED", "이상 승인 자동 취소 안내"],
  ["PAY_REFUND_COMPLETED", "환불 완료 안내"],
];

/** 코드 → 이름 (모르는 값은 코드 그대로) */
export function label(list: CodeList, code: unknown): string {
  if (typeof code !== "string" || code === "") return "-";
  return list.find(([c]) => c === code)?.[1] ?? code;
}
