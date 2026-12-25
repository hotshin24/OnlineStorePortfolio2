package com.shop.sourcing.domain;

import com.shop.common.persistence.Audited;

/** 발주서 1행 (SCM_PURCHASE_ORDER_DOCUMENT) */
public class PurchaseOrderDocumentRow extends Audited {
    /** 발주서 발급 고유 식별 번호 */
    public Long purchaseOrderDocumentId;
    /** 발주 식별 번호 */
    public Long purchaseOrderId;
    /** 발주서 버전 번호 */
    public Integer documentVer;
    /** 발주서 구분 코드 */
    public String documentKindCd;
    /** 발주 변경 식별 번호 */
    public Long purchaseOrderChangeId;
    /** 발주서 상태 코드 */
    public String documentStatusCd;
    /** 문서 파일 경로 */
    public String fileUrl;
    /** 문서 해시 */
    public byte[] fileHash;
    /** 발급 일시 */
    public java.time.LocalDateTime issuedAt;
    /** 발급 방법 코드 */
    public String issueMethodCd;
    /** 발급 관리자 식별 번호 */
    public Long issuedByAdminUserId;
    /** 서명 방법 코드 */
    public String signMethodCd;
    /** 본사 서명 일시 */
    public java.time.LocalDateTime companySignedAt;
    /** 협력사 서명 일시 */
    public java.time.LocalDateTime supplierSignedAt;
    /** 협력사 수신 확인 일시 */
    public java.time.LocalDateTime supplierReceivedAt;
    /** 사급 원재료 목록 */
    public String providedMaterialJson;
    /** 검사 방법·시기 */
    public String inspectionMethodCn;
    /** 대금 지급 방법·지급기일 */
    public String paymentMethodCn;
    /** 감액 조건 목록 */
    public String deductionConditionJson;
    /** 견적서·산정 기준 서류 */
    public String quotationFileJson;
    /** 하도급대금 연동 구분 코드 */
    public String priceLinkageCd;
    /** 미연동 합의 사유 */
    public String priceLinkageReasonCn;
    /** 연동 조건 */
    public String priceLinkageJson;
    /** 하도급법 적용 여부 */
    public String subcontractActAppliedYn;
    /** 행 버전 */
    public Long rowVer;
}
