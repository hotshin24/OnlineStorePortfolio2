package com.shop.sourcing.domain;

import com.shop.common.persistence.Audited;

/** 생산 협력사 상세 1행 (SCM_SUPPLIER) */
public class SupplierRow extends Audited {
    /** 외부 업체 식별 번호 */
    public Long externalVendorId;
    /** 봉제 역할 여부 */
    public String sewingRoleYn;
    /** 원단 공급 역할 여부 */
    public String fabricRoleYn;
    /** 부자재 공급 역할 여부 */
    public String trimRoleYn;
    /** 완사입 역할 여부 */
    public String fullPackageRoleYn;
    /** 생산 국가 코드 */
    public String productionCountryCd;
    /** 거래 통화 코드 */
    public String tradeCurrencyCd;
    /** 결제 조건 코드 */
    public String paymentTermCd;
    /** 지급 일수 */
    public Integer paymentDayCnt;
    /** 선급 비율 */
    public java.math.BigDecimal prepaymentRt;
    /** 기본 인도 조건 코드 */
    public String incotermsCd;
    /** 기본 생산 방식 코드 */
    public String defaultProductionMethodCd;
    /** 대표자 이름 */
    public String representativeNm;
    /** 세금계산서 발행일 약정 여부 */
    public String taxInvoiceDayAgreedYn;
    /** 약정 세금계산서 발행일 */
    public Integer taxInvoiceAgreedDayNo;
    /** 기업 규모 구분 코드 */
    public String companySizeCd;
    /** 기업 규모 확인 일자 */
    public java.time.LocalDate companySizeConfirmedDt;
    /** 직전 사업연도 매출액 */
    public java.math.BigDecimal priorYearRevenueAmt;
    /** 약정 리드타임 일수 */
    public Integer agreedLeadDayCnt;
    /** 기본 컬러당 최소 생산 수량 */
    public Integer defaultMoqPerColorQty;
    /** 기본 발주당 최소 생산 수량 */
    public Integer defaultMoqPerOrderQty;
    /** 거래 상태 코드 */
    public String tradeStatusCd;
    /** 거래 상태 변경 일시 */
    public java.time.LocalDateTime tradeStatusChangedAt;
    /** 거래 종료 일자 */
    public java.time.LocalDate tradeEndDt;
    /** 평가 등급 코드 */
    public String evaluationGradeCd;
    /** 평가 일자 */
    public java.time.LocalDate evaluatedDt;
    /** 협력사 담당자 연락처 암호문 */
    public byte[] contactJsonEnc;
    /** 행 버전 */
    public Long rowVer;
    /** 개인정보 보유 사유 코드 */
    public String piiRetentionReasonCd;
    /** 개인정보 보유 기산일 */
    public java.time.LocalDate piiRetentionBaseDt;
    /** 개인정보 보유 만료일 */
    public java.time.LocalDate piiRetentionEndDt;
    /** 개인정보 파기 완료 일시 */
    public java.time.LocalDateTime piiPurgedAt;
}
