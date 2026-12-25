package com.shop.importing.domain;

import com.shop.common.persistence.Audited;

/** 선적 1행 (SCM_CARGO_SHIPMENT) */
public class CargoShipmentRow extends Audited {
    /** 선적 고유 식별 번호 */
    public Long cargoShipmentId;
    /** B/L 번호 */
    public String billOfLadingNo;
    /** 포워더 식별 번호 */
    public Long forwarderVendorId;
    /** 운송 수단 코드 */
    public String transportModeCd;
    /** 선적항 */
    public String loadingPortNm;
    /** 도착항 */
    public String dischargePortNm;
    /** 출항 일시 */
    public java.time.LocalDateTime departedAt;
    /** 도착 예정 일시 */
    public java.time.LocalDateTime expectedArrivalAt;
    /** 도착 일시 */
    public java.time.LocalDateTime arrivedAt;
    /** 컨테이너 수 */
    public Integer containerCnt;
    /** 박스 수 */
    public Integer boxCnt;
    /** 수입신고번호 */
    public String importDeclarationNo;
    /** 수입신고 일자 */
    public java.time.LocalDate declaredDt;
    /** 수입신고 수리 일자 */
    public java.time.LocalDate clearedDt;
    /** 과세환율 식별 번호 */
    public Long customsExchangeRateId;
    /** 과세환율 사본 */
    public java.math.BigDecimal customsExchangeRateVal;
    /** 과세가격 (원화) */
    public java.math.BigDecimal customsValueKrwAmt;
    /** 관세 */
    public java.math.BigDecimal customsDutyAmt;
    /** 수입 부가세 */
    public java.math.BigDecimal importVatAmt;
    /** 수입세금계산서 번호 */
    public String importTaxInvoiceNo;
    /** 관세사 식별 번호 */
    public Long customsBrokerVendorId;
}
