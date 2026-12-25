package com.shop.common.history;

import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Set;

/**
 * 범용 상태 이력 기록 (SYS_STATUS_HIST, 선행 6, SY-1 B·SY-2 A, 구현 IM-178 A, 회원 상태 IM-238 A). 호출자 트랜잭션 안에서 상태 컬럼 UPDATE와 함께 쓴다.
 * 대상 테이블은 공통코드 STATUS_HIST_TARGET 값만 쓴다(앱 검사, CM-12 A). 공통코드 시드 전이라 지금 쓰는 대상만 상수로 둔다.
 */
@Component
public class StatusHistory {

    /** 공통코드 STATUS_HIST_TARGET 중 지금 쓰는 값 (공통코드 시드가 생기면 DB를 읽는다) */
    static final Set<String> TARGETS = Set.of("PRD_STYLE", "PRD_STYLE_COLOR", "PRD_SKU", "MBR_MEMBER", "PRD_SEASON", "PRD_STYLE_FUNCTIONAL_CLAIM",   // 기능성 표시 (PC-401 A), 시즌 운영 상태 (PC-240 A, 구현 IM-481 A)
            "INV_MONTHLY_CLOSING",   // 재고 월 마감 (IC-256 A, V217)
            "SCM_SETTLEMENT_MONTHLY_CLOSING",
            "PRM_CAMPAIGN",   // 캠페인 상태 (PM-170 A, V67)
            "MBR_MEMBER_ELIGIBILITY", "MBR_EMPLOYEE_ELIGIBILITY_TERMINATION",   // 임직원 자격과 그 종료 (C-351 A)
            "MBR_ACCOUNT_MERGE_HIST", "MBR_PROFILE_IMAGE",   // 계정 병합, 프로필 이미지 검수 (2차)
            "DLV_WAYBILL_ACCIDENT", "DLV_PICKUP_WAYBILL_ACCIDENT", "PRM_REVIEW", "CLM_INQUIRY", "PRM_EXHIBITION", "PRM_NOTICE", "PRM_DISPLAY_CONTENT", "PRM_DISPLAY_PAGE", "MBR_SANCTION",   // 배송 사고 (2차, SY-64 A), 상품평·1:1 문의·기획전·공지 (3차, SY-57 A), 제재 해제 요청 (C-325 A)
            "SCM_SUPPLIER", "SCM_PURCHASE_ORDER", "SCM_RECEIPT", "SCM_RECEIPT_INSPECTION", "INV_INBOUND_PLAN",   // 협력사, 발주, 입고, 검수, 운영자재 구매 예정 (4차)
            "SCM_SUPPLIER_PAYMENT", "SCM_SUPPLIER_BANK_ACCOUNT", "SCM_VENDOR_RETURN", "SCM_DISPOSAL_WORK", "SCM_PRODUCTION_PLAN", "SCM_COLOR_SWATCH", "SCM_CARGO_LOSS_CLAIM");   // 지급, 계좌, 반품, 처분, 생산 계획, 견본 (4차)

    private final StatusHistMapper mapper;

    public StatusHistory(StatusHistMapper mapper) {
        this.mapper = mapper;
    }

    public StatusHistRow record(String table, long targetId, String column, String before, String after, String reasonDesc, LocalDateTime at) {
        return record(table, targetId, column, before, after, null, reasonDesc, at);
    }

    /** 사유 코드가 있는 행: 수정 검수 반려·철회처럼 상태 컬럼은 이전 값으로 돌아가는 되돌림 (구현 IM-193 A 반영 해석) */
    public StatusHistRow record(String table, long targetId, String column, String before, String after, String reasonCd, String reasonDesc, LocalDateTime at) {
        return record(table, targetId, column, before, after, reasonCd, reasonDesc, at, null);
    }

    /** @param sourceRef 앞선 이력 행을 가리킬 때 "STATUS_HIST:번호" (C-325 A) */
    public StatusHistRow record(String table, long targetId, String column, String before, String after, String reasonCd, String reasonDesc, LocalDateTime at, String sourceRef) {
        if (!TARGETS.contains(table)) throw new IllegalArgumentException("상태 이력 대상이 아닌 테이블: " + table);
        StatusHistRow r = new StatusHistRow();
        r.targetTableNm = table;
        r.targetRowId = targetId;
        r.statusColumnNm = column;
        r.beforeStatusCd = before;
        r.afterStatusCd = after;
        r.statusChangeReasonCd = reasonCd;
        r.statusChangeReasonCn = reasonDesc;
        r.changedAt = at;
        r.sourceRefVal = sourceRef;
        mapper.insert(r);
        return r;
    }

    /** 사유 코드가 없는 마지막 전이 (되돌림 행은 빼서 승인 근거를 찾을 때 쓴다) */
    public StatusHistRow last(String table, long targetId, String column, String after) {
        return mapper.findLast(table, targetId, column, after);
    }
}
