package com.shop.delivery.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/**
 * 운송장 상품의 미수령·훼손 확정 칸과 재발송 캐시 (DC-73 B, DC-123 A, DC-162 A). 잠글 때 요청 상품·요청 값을 함께 읽는다.
 * 확정 갱신은 행 버전 조건 (DC-112 A).
 */
public class WaybillShortageLine extends Audited {
    public long shipmentWaybillId;
    public long shipmentRequestItemId;
    public int packedQty;
    public int confirmedShortageQty;
    public int previousConfirmedShortageQty;
    public int confirmedDamagedQty;
    public LocalDateTime shortageDamageConfirmedAt;
    public Long shortageDamageConfirmedByAdminUserId;
    public String shortageCauseCd;
    public String damageCauseCd;
    public String shortageDamageConfirmationBasisCn;
    public int shortageReshipmentRequestQty;
    public int damageReshipmentRequestQty;
    public int wholeBoxReshipmentRequestQty;
    public int canceledInsteadOfReshipmentQty;
    public int shipmentReversedQty;
    public long rowVer;
    /** 요청 상품·요청에서 함께 읽는 값 */
    public Long orderItemId;
    public Long freebieOrderId;
    public Long orderId;
    public Long skuId;
    public String bundleDeliveryYn;
    public String shipmentRequestReasonCd;
    public Long stockCommitmentId;
    public long shipmentRequestId;

    public long expectRowVer;
}
