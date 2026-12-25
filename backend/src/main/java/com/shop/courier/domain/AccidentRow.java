package com.shop.courier.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 배송 사고 한 건. 출고와 회수의 표가 칸까지 같아 한 벌로 다룬다. waybillId는 출고 운송장이거나 회수 운송장이다 */
public class AccidentRow extends Audited {
    public Long accidentId;
    public long waybillId;
    public String accidentTypeCd;
    public String accidentStatusCd;
    public LocalDateTime statusChangedAt;
    public String detectionMethodCd;
    public LocalDateTime detectedAt;
    public String accidentCn;
    public String courierCaseNo;
    public LocalDateTime courierCaseAcceptedAt;
    public Long responsibleAdminUserId;
    public LocalDateTime nextFollowupAt;
    public LocalDate courierNoticeDeadlineDt;
    public LocalDateTime courierNotifiedAt;
    public LocalDate deadlineBaseDt;
    public LocalDate liabilityExpiryDt;
    public Long compensationClaimAmt;
    public LocalDateTime compensationClaimedAt;
    public LocalDateTime proofSubmittedAt;
    public LocalDate compensationDueDt;
    public LocalDateTime supplementRequestedAt;
    public LocalDate supplementDueDt;
    public LocalDateTime supplementSubmittedAt;
    public LocalDateTime compensationDecidedAt;
    public String compensationDecisionCd;
    public Long compensationApprovedAmt;
    public String compensationRejectionReasonCn;
    public LocalDateTime objectionAt;
    public String expectedCompensationMethodCd;
    public Long compensationReceivedAmt;
    public LocalDateTime compensationReceivedAt;
    public String accidentCloseReasonCd;
    public Long sourceInquiryId;
    public long rowVer;

    /** 사고가 난 박스. 날짜와 신고 가액을 읽는다 */
    public static class Box {
        public long waybillId;
        public String trackingNo;
        public String statusCd;
        public long warehouseId;
        public LocalDate expectedDeliveryDt;
        public LocalDateTime deliveredAt;
        public Long declaredValueAmt;
    }

    /** 박스 안의 상품 줄. 개인정보는 없다 */
    public static class BoxLine extends Audited {
        public long waybillId;
        public long requestItemId;
        /** 주문 상품, 사은품 등. 사은품은 이름이 없다(사은품 표가 아직 없다) */
        public String targetTypeCd;
        public String orderNo;
        public String itemNm;
        public String colorNm;
        public String sizeNm;
        /** 담은(접수한) 수량 */
        public int qty;
        /** 택배사 분실로 확정한 수량과 훼손으로 확정한 수량 */
        public int lostQty;
        public int damagedQty;
        public Long lossAccidentId;
        public Long damageAccidentId;
        public long rowVer;
    }
}
