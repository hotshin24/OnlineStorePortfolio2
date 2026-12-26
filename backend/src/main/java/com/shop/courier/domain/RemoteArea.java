package com.shop.courier.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 도서산간 우편번호 기준 한 행 (배송 DC-253 B~DC-256 A). 법정동이 있으면 그 동만의 예외다. 출처가 "확인 필요"면 조건을 모두 비운다 */
public class RemoteArea extends Audited {
    public Long remoteAreaPostcodeId;
    public String postalCodeVal;
    public String legalDongCd;
    public String remoteAreaCd;
    public String regionNm;
    public LocalDate applyStartDt;
    public LocalDate applyEndDt;
    public String deliveryAvailableYn;
    public String pickupAvailableYn;
    public String unavailableReasonCd;
    public Integer deliveryAdditionalDayCnt;
    public Integer pickupAdditionalDayCnt;
    public String guaranteedArrivalAvailableYn;
    public String basisSourceCd;
    public String basisDocumentRefVal;
    public String basisDesc;
    public LocalDate basisVerifiedDt;
    public long registeredByAdminUserId;
    public Long verifiedByAdminUserId;
    public LocalDateTime verifiedAt;
    public Long verifiedRowVer;
    public long rowVer;
}
