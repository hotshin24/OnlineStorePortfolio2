package com.shop.delivery.carrier;

/**
 * 발번 요청. 보내는 곳은 출고 창고 행 값(DC-189 A), 고객 코드·집화 영업소도 창고 행 (DC-190 A, WMS WC-5 A).
 *
 * @param requestKey ISSUE:{출고 번호}:{박스 순번} (중복 접수 방지, 세부 3-10)
 * @param declaredValueAmt 신고 가액 (원). 기준 금액을 넘지 않으면 NULL이고 택배사 기본 한도로 배상받는다 (DC-10 B)
 * @param deliveryPlaceCd 수령 장소, deliveryRequest 배송 요청 사항, entranceAccessMethodCd·entranceAccess 공동현관 출입 방법과 비밀번호 등. 고객이 적지 않았으면 NULL (DC-7 A, STB-79)
 */
public record WaybillIssueRequest(String requestKey, String customerCd, String pickupBranchCd,
                                  String senderNm, String senderPostalCode, String senderAddr, String senderPhone,
                                  String receiverNm, String receiverPhone, String receiverPostalCode, String receiverAddr,
                                  String boxSizeCd, int itemQty, Long declaredValueAmt,
                                  String deliveryPlaceCd, String deliveryRequest, String entranceAccessMethodCd, String entranceAccess) {

    /** 받는 사람과 공동현관 비밀번호가 로그에 찍히지 않게 */
    @Override
    public String toString() { return "WaybillIssueRequest[" + requestKey + "]"; }
}
