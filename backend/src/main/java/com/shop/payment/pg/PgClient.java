package com.shop.payment.pg;

/**
 * PG 승인·조회·취소 API (IM-54 A, IM-90 A). 토스페이먼츠 흐름을 기준으로 한다: 결제창 → 브라우저 복귀(paymentKey, orderId, amount) → 승인 API.
 * 응답 모양은 토스 Payment 객체의 필드 이름을 따른다 (결제 정의서·정책명세가 토스 필드를 기준으로 적혀 있음, PYC-174 A·PYC-176 A).
 * 다른 PG(나이스 등)는 어댑터가 응답을 이 모양으로 바꾼다. 테스트 토스 구현은 명시적으로 선택할 때만 사용한다.
 */
public interface PgClient {

    /** 결제를 시작할 때 기록하는 연결 구분 (WC-462 A) */
    String environmentCode();

    /** 이 어댑터가 맡는 PG 업체 코드 (PAY_PG_SETTING.PG_CD) */
    boolean supports(String pgCd);

    /**
     * 결제 승인. orderId는 우리 결제번호(PAY_PAYMENT.PAYMENT_NO)다.
     *
     * @throws PgDeclinedException      PG가 실패를 응답함 (카드사 거절 등)
     * @throws PgUnknownResultException 응답을 받지 못함 (시간 초과, 연결 끊김, 5xx) → 결과 불명
     */
    PgPayment confirm(String pgCd, String paymentKey, String orderId, long amount);

    /**
     * 인증이 끝난 카드 결제의 카드 식별 값 (PG_CARD_IDENTIFIER_VAL, 9-2 A, 구현 IM-876 A). 승인을 요청하기 전에 불러 카드별 반복 실패를 센다.
     * 같은 카드면 늘 같은 값이어야 하고 카드번호 원문이면 안 된다. 실제 PG가 승인 전 조회에서 이 값을 주는지는 [확인 필요: 계약 PG].
     *
     * @return PG가 값을 주지 않으면 null (카드별 제한 없이 진행)
     * @throws RuntimeException 조회 실패. 부르는 쪽이 막지 않고 진행한다
     */
    String cardIdentifier(String pgCd, String paymentKey, String orderId);

    /**
     * 인증이 끝난 카드의 카드사 코드(PG가 준 값 그대로). 결제 수단 할인을 받은 주문만 승인 전에 묻고, 조건과 다르면 승인을 요청하지 않는다 (PYC-254 A).
     * PG가 승인 전에 이 값을 주는지는 [확인 필요: 계약 PG]. 주지 않으면 null이고, 승인 응답으로 다시 확인한다.
     */
    default String cardIssuer(String pgCd, String paymentKey, String orderId) { return null; }

    /**
     * 결제 조회 (3-7 A 결과 불명 조회, 7-2 A 웹훅 뒤 조회, IM-78 A). 결제 키가 있으면 결제 키로, 없으면 우리 결제번호(orderId)로 찾는다.
     * 토스: GET /v1/payments/{paymentKey} 또는 /v1/payments/orders/{orderId}.
     *
     * @throws PgNotFoundException      PG에 거래가 없음 (승인 요청이 PG에 닿지 않음)
     * @throws PgUnknownResultException 응답을 받지 못함 → 다음 조회로 미룸
     */
    PgPayment inquire(String pgCd, String paymentKey, String orderId);

    /**
     * 결제 취소 (IM-90 A, 5-9 A). 취소번호(결제번호 + -C + 순번)를 PG 중복 방지 키로 보낸다 (토스 헤더 Idempotency-Key).
     * 같은 취소 행의 재시도·조회 뒤 재요청은 항상 같은 번호다. 토스: POST /v1/payments/{paymentKey}/cancel
     * (cancelAmount, cancelReason, taxFreeAmount).
     *
     * @param taxFreeAmount 이번 취소의 면세 금액 (IM-91 B)
     * @throws PgDeclinedException      PG가 실패를 응답함 (명확한 실패 → 재시도 대상)
     * @throws PgUnknownResultException 응답을 받지 못함 → 결과 불명, 같은 취소번호로 조회
     */
    PgCancel cancel(String pgCd, String paymentKey, String cancelNo, long amount, long taxFreeAmount, String reason);

    /**
     * 취소 결과 조회 (IM-90 A, 5-9 A): 이 취소번호로 보낸 취소가 PG에 있는지. 실제 토스 연동에서 취소번호로 찾는 방법은
     * [확인 필요: 계약 PG] (결제 조회 응답의 cancels[]에서 찾거나 같은 멱등 키 재요청).
     *
     * @throws PgNotFoundException      이 취소번호의 취소가 PG에 없음 → 같은 번호로 다시 요청
     * @throws PgUnknownResultException 응답을 받지 못함 → 다음 조회로 미룸
     */
    PgCancel inquireCancel(String pgCd, String paymentKey, String cancelNo);
}
