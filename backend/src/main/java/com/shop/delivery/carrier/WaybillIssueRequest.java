package com.shop.delivery.carrier;

/**
 * 발번 요청. 보내는 곳은 출고 창고 행 값(DC-189 A), 고객 코드·집화 영업소도 창고 행 (DC-190 A, WMS WC-5 A).
 *
 * @param requestKey ISSUE:{출고 번호}:{박스 순번} (중복 접수 방지, 세부 3-10)
 */
public record WaybillIssueRequest(String requestKey, String customerCd, String pickupBranchCd,
                                  String senderNm, String senderPostalCode, String senderAddr, String senderPhone,
                                  String receiverNm, String receiverPhone, String receiverPostalCode, String receiverAddr,
                                  String boxSizeCd, int itemQty) {
}
