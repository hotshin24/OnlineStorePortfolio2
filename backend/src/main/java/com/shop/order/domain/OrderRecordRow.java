package com.shop.order.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 주문 처리 기록 1행 (주문 OC-376 A, 1차는 배송지 변경·보류·해제 변경 행만, 구현 IM-456 A) */
public class OrderRecordRow extends Audited {
    public Long orderRecordId;
    public long orderId;
    /** 대상 주문 상품: 출고·배송 완료 일시 정정만 (OC-277 B, CK_ORD_ORDER_RECORD_ORDER_ITEM) */
    public Long orderItemId;
    public String orderChangeTypeCd;
    public LocalDateTime recordedAt;
    public String beforeValueJson;
    public String afterValueJson;
    public byte[] beforePersonalValueEnc;
    public Long supersededOrderRecordId;
    public Long paymentAdjustmentAmt;
    public String beforeRemoteAreaCd;
    public String afterRemoteAreaCd;
    public Long targetOrderRecordId;
    public Long paymentId;
    public String requesterTypeCd;
    public String requestChannelCd;
    public String requesterVerificationMethodCd;
    public String changeReasonCd;
    public String changeReasonCn;
}
