package com.shop.courier.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 택배사 운임표 한 행 (배송 DC-252 A). 무게는 하한 초과, 상한 이하이고 상한이 없으면 제한 없음 */
public class CourierRate extends Audited {
    public Long courierRateId;
    public long externalVendorId;
    public String courierContractNo;
    public String shipPickupTypeCd;
    public String deliveryServiceTypeCd;
    public String boxSizeCd;
    public String remoteAreaCd;
    public int minWeightGramVal;
    public Integer maxWeightGramVal;
    public long baseFreightAmt;
    public long surchargeFreightAmt;
    public Long courierReturnFreightAmt;
    public String vatIncludedYn;
    public LocalDate applyStartDt;
    public LocalDate applyEndDt;
    public Long previousCourierRateId;
    public String rateChangeReasonCd;
    public String rateChangeReasonCn;
    public String contractDocumentRefVal;
    public long registeredByAdminUserId;
    public Long verifiedByAdminUserId;
    public LocalDateTime verifiedAt;
    public Long verifiedRowVer;
    public LocalDateTime firstAppliedAt;
    public long rowVer;
    /** 조회 때만: 이 행을 고친 입력 정정 행 */
    public Long correctedByCourierRateId;
}
