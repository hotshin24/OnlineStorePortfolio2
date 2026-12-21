package com.shop.delivery.domain;

import java.time.LocalDateTime;

/** 배송 완료 판정에 더하는 줄: 배송 완료 운송장의 운송장 상품 (DC-68 A, DC-72 A, DC-106 A) */
public class DeliveredLine {
    public long orderItemId;
    public long shipmentWaybillId;
    public long shipmentId;
    public LocalDateTime deliveredAt;
    /** 실제 인도 수량 = 담은 수량 − 확정 미수령 수량 (생성 컬럼) */
    public int netDeliveredQty;
    public int confirmedShortageQty;
    /** 재발송 근거 SHORTAGE / DAMAGE_REPLACEMENT / WHOLE_BOX, 원래 줄은 NULL */
    public String reshipmentBasisCd;
}
