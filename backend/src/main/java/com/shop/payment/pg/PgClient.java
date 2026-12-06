package com.shop.payment.pg;

/**
 * PG 승인 API (IM-54 A). 토스페이먼츠 흐름을 기준으로 한다: 결제창 → 브라우저 복귀(paymentKey, orderId, amount) → 승인 API.
 * 응답 모양은 토스 Payment 객체의 필드 이름을 따른다 (결제 정의서·정책명세가 토스 필드를 기준으로 적혀 있음, PYC-174 A·PYC-176 A).
 * 다른 PG(나이스 등)는 어댑터가 응답을 이 모양으로 바꾼다. 실제 토스 구현은 PG 계약 뒤에 끼운다.
 */
public interface PgClient {

    /** 이 어댑터가 맡는 PG 업체 코드 (PAY_PG_SETTING.PG_CD) */
    boolean supports(String pgCd);

    /**
     * 결제 승인. orderId는 우리 결제번호(PAY_PAYMENT.PAYMENT_NO)다.
     *
     * @throws PgDeclinedException      PG가 실패를 응답함 (카드사 거절 등)
     * @throws PgUnknownResultException 응답을 받지 못함 (시간 초과, 연결 끊김, 5xx) → 결과 불명
     */
    PgPayment confirm(String pgCd, String paymentKey, String orderId, long amount);
}
