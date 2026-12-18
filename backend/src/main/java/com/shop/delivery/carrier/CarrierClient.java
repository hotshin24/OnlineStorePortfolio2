package com.shop.delivery.carrier;

/**
 * 택배사 API 어댑터 (IM-67 A). 송장번호는 포장할 때 택배사 API로 받는다 (T-6 A). 같은 요청 키로 다시 보내면 같은 송장번호를 돌려줘야 한다(세부 3-10).
 * 실제 업체 구현은 계약 뒤 [확인 필요: 택배사 계약, 응답 모양].
 */
public interface CarrierClient {

    /** 접수·발번. 거절이나 응답 없음은 CarrierException */
    String issue(WaybillIssueRequest request);

    /**
     * 송장 취소 (출발 전 취소·재발번 때, IM-797 A). 실패·응답 없음은 CarrierException. 이미 취소한 송장을 다시 취소해도 성공이어야 한다
     * (중간에 실패하면 처음부터 다시 보내기 때문) [확인 필요: 택배사 계약].
     */
    void cancel(String trackingNo);
}
