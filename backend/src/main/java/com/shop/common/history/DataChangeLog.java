package com.shop.common.history;

import com.shop.common.persistence.Audited;
import com.shop.common.actor.ActorContext;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorType;
import com.shop.admin.domain.ActionLogRow;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.ArrayList;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 데이터 변경 로그 SYS_DATA_CHANGE_LOG (시스템 SY-5 A~SY-8 A, 구현 IM-239 A). 지정 항목을 바꾼 저장 1번마다 1행을 바뀐 행과 같은 트랜잭션에서 넣는다.
 * 지정 항목과 기록 방식은 공통코드 DATA_CHANGE_TARGET이다(SY-6 A). 공통코드 시드 전이라 지금 쓰는 항목만 상수로 둔다.
 * 기록 방식 값(VALUE)은 이전·이후 값을, 변경 사실(FACT)은 키만 두고 값은 null로 넣는다 (회원 26-1, C-16).
 * LOGGED_AT은 언제나 직접 넣는다 (MySQL 8.4.13 다값 인덱스 오류 3903, SY-36 A).
 */
@Component
public class DataChangeLog {

    /** 상품 판매 상세의 지정 항목 (구현 IM-274 A) */
    public static final java.util.List<String> SALE_DETAIL_COLUMNS = java.util.List.of("PURCHASE_TARGET_CD", "MIN_PURCHASE_GRADE_CD", "PER_ORDER_LIMIT_QTY", "DAILY_LIMIT_QTY", "PER_MEMBER_TOTAL_LIMIT_QTY", "COUPON_EXCLUDED_YN", "POINT_USE_EXCLUDED_YN", "POINT_EARN_EXCLUDED_YN", "EMPLOYEE_DISCOUNT_EXCLUDED_YN", "GRADE_DISCOUNT_EXCLUDED_YN", "CONSUMER_WITHDRAWAL_RESTRICTION_CD", "CONSUMER_WITHDRAWAL_RESTRICTION_NOTICE_CN");

    /** 세트 구성의 지정 항목 (구현 IM-274 A) */
    public static final java.util.List<String> SET_COMPONENT_COLUMNS = java.util.List.of("COMPONENT_ROLE_CD", "COMPONENT_DISPLAY_NM", "COMPONENT_DISPLAY_SORT_SN", "COMPONENT_PURCHASE_LINK_YN", "SET_PURCHASE_LINK_YN", "COMPONENT_PREVIEW_STYLE_MEDIA_ID", "BREAKDOWN_LABEL_ACTION_CD", "BREAKDOWN_LABEL_POSITION_CN", "REPACK_LABEL_ACTION_CD", "BREAKDOWN_WORK_SORT_SN", "REPACK_WORK_SORT_SN", "BREAKDOWN_WORK_INSTRUCTION_CN", "REPACK_WORK_INSTRUCTION_CN");

    static final JsonMapper JSON = JsonMapper.builder().build();

    /** DATA_CHANGE_TARGET 중 지금 쓰는 (테이블, 컬럼) → 기록 방식 (sys/data.py DCT_0001~, C-257 B) */
    static final Map<String, String> TARGETS = Map.ofEntries(
            Map.entry("MBR_TAG.ASSIGNMENT_RULE_JSON", "VALUE"),
            Map.entry("MBR_MEMBER_DETAIL.NICKNAME_NM", "VALUE"),
            Map.entry("MBR_MEMBER_SETTING.PREFERENCE_RESET_AT", "VALUE"),   // 취향 점수 초기화 (C-407 A, V195)
            // 배송 사고 12칸 (2차, SY-65 A·차수-16 A)
            Map.entry("DLV_WAYBILL_ACCIDENT.RESPONSIBLE_ADMIN_USER_ID", "VALUE"),
            Map.entry("DLV_WAYBILL_ACCIDENT.COMPENSATION_DECIDED_AT", "VALUE"),
            Map.entry("DLV_WAYBILL_ACCIDENT.COMPENSATION_DECISION_CD", "VALUE"),
            Map.entry("DLV_WAYBILL_ACCIDENT.COMPENSATION_APPROVED_AMT", "VALUE"),
            Map.entry("DLV_WAYBILL_ACCIDENT.SUPPLEMENT_REQUESTED_AT", "VALUE"),
            Map.entry("DLV_WAYBILL_ACCIDENT.COMPENSATION_RECEIVED_AMT", "VALUE"),
            Map.entry("DLV_PICKUP_WAYBILL_ACCIDENT.RESPONSIBLE_ADMIN_USER_ID", "VALUE"),
            Map.entry("DLV_PICKUP_WAYBILL_ACCIDENT.COMPENSATION_DECIDED_AT", "VALUE"),
            Map.entry("DLV_PICKUP_WAYBILL_ACCIDENT.COMPENSATION_DECISION_CD", "VALUE"),
            Map.entry("DLV_PICKUP_WAYBILL_ACCIDENT.COMPENSATION_APPROVED_AMT", "VALUE"),
            Map.entry("DLV_PICKUP_WAYBILL_ACCIDENT.SUPPLEMENT_REQUESTED_AT", "VALUE"),
            Map.entry("DLV_PICKUP_WAYBILL_ACCIDENT.COMPENSATION_RECEIVED_AMT", "VALUE"),
            // 현재고 대표 로케이션 (재고 IC-357 C), 창고 7칸 (시스템 SY-69 A), 구현 IM-619 A
            Map.entry("INV_STOCK.WAREHOUSE_LOCATION_ID", "VALUE"),
            // 협력사 거래 조건 (SY-67 A)
            Map.entry("SCM_SUPPLIER.PRODUCTION_COUNTRY_CD", "VALUE"),
            Map.entry("SCM_SUPPLIER.TRADE_CURRENCY_CD", "VALUE"),
            Map.entry("SCM_SUPPLIER.PAYMENT_TERM_CD", "VALUE"),
            Map.entry("SCM_SUPPLIER.PAYMENT_DAY_CNT", "VALUE"),
            Map.entry("SCM_SUPPLIER.PREPAYMENT_RT", "VALUE"),
            Map.entry("SCM_SUPPLIER.INCOTERMS_CD", "VALUE"),
            Map.entry("SCM_SUPPLIER.CONTACT_JSON_ENC", "FACT"),
            Map.entry("SCM_SUPPLIER.DEFAULT_PRODUCTION_METHOD_CD", "VALUE"),
            Map.entry("SCM_SUPPLIER.TAX_INVOICE_DAY_AGREED_YN", "VALUE"),
            Map.entry("SCM_SUPPLIER.TAX_INVOICE_AGREED_DAY_NO", "VALUE"),
            Map.entry("SCM_FREEBIE_ITEM.USE_YN", "VALUE"),
            Map.entry("SCM_FREEBIE_ITEM.ITEM_STOP_REASON_CD", "VALUE"),
            Map.entry("SCM_FREEBIE_ITEM.ITEM_STOP_REASON_CN", "VALUE"),
            Map.entry("SCM_SUPPLY_ITEM.USE_YN", "VALUE"),
            Map.entry("SCM_SUPPLY_ITEM.ITEM_STOP_REASON_CD", "VALUE"),
            Map.entry("SCM_WAREHOUSE.USE_YN", "VALUE"),
            Map.entry("SCM_WAREHOUSE.RESPONSIBLE_ADMIN_USER_ID", "VALUE"),
            Map.entry("SCM_WAREHOUSE.WAYBILL_DISPLAY_NM", "VALUE"),
            Map.entry("SCM_WAREHOUSE.POSTAL_CODE_VAL", "VALUE"),
            Map.entry("SCM_WAREHOUSE.ROAD_ADDR", "VALUE"),
            Map.entry("SCM_WAREHOUSE.DETAIL_ADDR", "VALUE"),
            Map.entry("SCM_WAREHOUSE.REPRESENTATIVE_PHONE_NO", "VALUE"),
            Map.entry("MBR_MEMBER_DETAIL.EMAIL_ENC", "FACT"),
            Map.entry("MBR_LOGIN_ACCOUNT.PASSWORD_HASH", "FACT"),
            // 본인 정보 갱신·휴대폰 재할당 (C-14~C-18, sys/data.py 회원 대상, 구현 IM-377 A·IM-379 B).
            // 생년월일은 회원 행 컬럼이지만 시스템 설계 대상이 회원 상세로 적혀 있어 그대로 쓴다(설계 넘김)
            Map.entry("MBR_MEMBER.MEMBER_NM", "FACT"),
            Map.entry("CLM_INQUIRY.ASSIGNED_ADMIN_USER_ID", "VALUE"),   // 문의 담당 (DCT_0083, 고객센터 CL-61 A)
            // 수동 등급 3칸 (DCT_0018~DCT_0020, C-257 B, 구현 IM-670 A)
            Map.entry("MBR_MEMBER.MANUAL_GRADE_YN", "VALUE"), Map.entry("MBR_MEMBER.MANUAL_GRADE_END_DT", "VALUE"),
            Map.entry("MBR_MEMBER.MANUAL_GRADE_REASON_CN", "VALUE"),
            Map.entry("MBR_MEMBER_DETAIL.MOBILE_PHONE_NUMBER_ENC", "FACT"),
            Map.entry("MBR_MEMBER_DETAIL.IDENTITY_REVERIFICATION_REQUIRED_YN", "VALUE"),
            Map.entry("MBR_MEMBER.BIRTH_DT", "FACT"),
            Map.entry("MBR_MEMBER_DETAIL.GENDER_CD", "FACT"),
            Map.entry("MBR_MEMBER_DETAIL.FOREIGNER_YN", "FACT"),
            // 상품 29개 (sys/data.py DCT_LATE4, PC-325 A, 구현 IM-274 A),
            Map.entry("PRD_STYLE.STYLE_NM", "VALUE"),
            Map.entry("PRD_STYLE.DISCOUNT_LIMIT_RT", "VALUE"), Map.entry("PRD_STYLE.DISCOUNT_LIMIT_APPLY_END_AT", "VALUE"),   // STB-123
            Map.entry("PRD_STYLE_CONTENT.ITEM_NOTICE_JSON", "FACT"),
            Map.entry("PRD_STYLE_SALE_DETAIL.PURCHASE_TARGET_CD", "VALUE"),
            Map.entry("PRD_STYLE_SALE_DETAIL.MIN_PURCHASE_GRADE_CD", "VALUE"),
            Map.entry("PRD_STYLE_SALE_DETAIL.PER_ORDER_LIMIT_QTY", "VALUE"),
            Map.entry("PRD_STYLE_SALE_DETAIL.DAILY_LIMIT_QTY", "VALUE"),
            Map.entry("PRD_STYLE_SALE_DETAIL.PER_MEMBER_TOTAL_LIMIT_QTY", "VALUE"),
            Map.entry("PRD_STYLE_SALE_DETAIL.COUPON_EXCLUDED_YN", "VALUE"),
            Map.entry("PRD_STYLE_SALE_DETAIL.POINT_USE_EXCLUDED_YN", "VALUE"),
            Map.entry("PRD_STYLE_SALE_DETAIL.POINT_EARN_EXCLUDED_YN", "VALUE"),
            Map.entry("PRD_STYLE_SALE_DETAIL.EMPLOYEE_DISCOUNT_EXCLUDED_YN", "VALUE"),
            Map.entry("PRD_STYLE_SALE_DETAIL.GRADE_DISCOUNT_EXCLUDED_YN", "VALUE"),
            Map.entry("PRD_STYLE_SALE_DETAIL.CONSUMER_WITHDRAWAL_RESTRICTION_CD", "VALUE"),
            Map.entry("PRD_STYLE_SALE_DETAIL.CONSUMER_WITHDRAWAL_RESTRICTION_NOTICE_CN", "VALUE"),
            Map.entry("PRD_SKU.SIZE_NOTICE_CN", "VALUE"),
            Map.entry("PRD_SKU.SIZE_MEASUREMENT_OVERRIDE_JSON", "VALUE"),
            Map.entry("PRD_SET_COMPONENT.COMPONENT_ROLE_CD", "VALUE"),
            Map.entry("PRD_SET_COMPONENT.COMPONENT_DISPLAY_NM", "VALUE"),
            Map.entry("PRD_SET_COMPONENT.COMPONENT_DISPLAY_SORT_SN", "VALUE"),
            Map.entry("PRD_SET_COMPONENT.COMPONENT_PURCHASE_LINK_YN", "VALUE"),
            Map.entry("PRD_SET_COMPONENT.SET_PURCHASE_LINK_YN", "VALUE"),
            Map.entry("PRD_SET_COMPONENT.COMPONENT_PREVIEW_STYLE_MEDIA_ID", "VALUE"),
            Map.entry("PRD_SET_COMPONENT.BREAKDOWN_LABEL_ACTION_CD", "VALUE"),
            Map.entry("PRD_SET_COMPONENT.BREAKDOWN_LABEL_POSITION_CN", "VALUE"),
            Map.entry("PRD_SET_COMPONENT.REPACK_LABEL_ACTION_CD", "VALUE"),
            Map.entry("PRD_SET_COMPONENT.BREAKDOWN_WORK_SORT_SN", "VALUE"),
            Map.entry("PRD_SET_COMPONENT.REPACK_WORK_SORT_SN", "VALUE"),
            Map.entry("PRD_SET_COMPONENT.BREAKDOWN_WORK_INSTRUCTION_CN", "VALUE"),
            Map.entry("PRD_SET_COMPONENT.REPACK_WORK_INSTRUCTION_CN", "VALUE"),
            Map.entry("PRD_STYLE_MEDIA.USAGE_STOPPED_AT", "FACT"),
            Map.entry("PRD_PRICE_HIST.APPLY_END_AT", "VALUE"),   // 가격 이력 종료 일시 (SY-69 A, 구현 IM-327 A)
            // 상품 마스터 4개 (시스템 SY-69 A, 구현 IM-481 A)
            Map.entry("PRD_BRAND.USE_YN", "VALUE"),
            Map.entry("PRD_BRAND.RESPONSIBLE_ADMIN_USER_ID", "VALUE"),
            Map.entry("PRD_BRAND.QUALITY_ASSURANCE_STANDARD_CN", "VALUE"),
            Map.entry("PRD_BRAND.AFTER_SERVICE_MANAGER_NM", "VALUE"),
            Map.entry("PRD_BRAND.AFTER_SERVICE_PHONE_NO", "VALUE"),
            Map.entry("PRD_SEASON.USE_YN", "VALUE"),
            Map.entry("PRD_SEASON.RESPONSIBLE_ADMIN_USER_ID", "VALUE"),
            Map.entry("PRD_SEASON.STYLE_NO_ISSUE_UNTIL_DT", "VALUE"),
            Map.entry("PRD_SEASON.FIRST_RELEASE_TARGET_DT", "VALUE"),
            Map.entry("PRD_SEASON.LAST_RELEASE_TARGET_DT", "VALUE"),
            Map.entry("PRD_SEASON.SEASON_OFF_START_DT", "VALUE"),
            Map.entry("PRD_SEASON.SEASON_OFF_END_DT", "VALUE"),
            Map.entry("PRD_SEASON.POST_SEASON_STOCK_REVIEW_DUE_DT", "VALUE"),
            Map.entry("PRD_SEASON.RELEASE_PLAN_CN", "VALUE"),
            Map.entry("PRD_SEASON.TARGET_NET_SALES_AMT", "VALUE"),
            Map.entry("PRD_SEASON.TARGET_SELL_THROUGH_RT", "VALUE"),
            Map.entry("PRD_SEASON.TARGET_GROSS_MARGIN_RT", "VALUE"),
            Map.entry("PRD_CATEGORY.USE_YN", "VALUE"),
            Map.entry("PRD_CATEGORY.RESPONSIBLE_ADMIN_USER_ID", "VALUE"),
            Map.entry("PRD_COLOR.USE_YN", "VALUE"),
            Map.entry("PRD_COLOR.RESPONSIBLE_ADMIN_USER_ID", "VALUE"),
            Map.entry("PRD_COLOR.COLOR_HEX_VAL", "VALUE"),
            Map.entry("PRD_COLOR.EXTERNAL_COLOR_STANDARD_CD", "VALUE"),
            Map.entry("PRD_COLOR.EXTERNAL_COLOR_REFERENCE_NO", "VALUE"),
            Map.entry("PRD_COLOR.REFERENCE_CIELAB_L_VAL", "VALUE"),
            Map.entry("PRD_COLOR.REFERENCE_CIELAB_A_VAL", "VALUE"),
            Map.entry("PRD_COLOR.REFERENCE_CIELAB_B_VAL", "VALUE"),
            Map.entry("PRD_COLOR.COLOR_MEASUREMENT_CONDITION_CD", "VALUE"),
            Map.entry("PRD_COLOR.REFERENCE_SWATCH_IMAGE_URL", "VALUE"),
            // 할인 정책 4칸, 적용 규칙 2칸 (프로모션 PM-37 A·PM-47 A, 시스템 SY-53 A)
            Map.entry("PRM_DISCOUNT_POLICY.POLICY_END_AT", "VALUE"), Map.entry("PRM_DISCOUNT_POLICY.USE_YN", "VALUE"),
            Map.entry("PRM_DISCOUNT_POLICY.CUSTOMER_DISPLAY_NM", "VALUE"), Map.entry("PRM_DISCOUNT_POLICY.NOTICE_DESC", "VALUE"),
            Map.entry("PRM_DISCOUNT_POLICY_RULE.MAX_ISSUE_QTY", "VALUE"), Map.entry("PRM_DISCOUNT_POLICY_RULE.BUDGET_AMT", "VALUE"),
            // 생산 계획 수량과 목표일, 시즌 매입 예산 (4차, 생산·소싱 WC-415 A)
            Map.entry("SCM_PRODUCTION_PLAN.PLANNED_QTY", "VALUE"), Map.entry("SCM_PRODUCTION_PLAN.TARGET_INBOUND_DT", "VALUE"), Map.entry("SCM_SEASON_PLAN.PURCHASE_BUDGET_AMT", "VALUE"),
            // 업체 반품의 감액 서면 (4차, 업체반품칸 A. 코드 행은 V151)
            Map.entry("SCM_VENDOR_RETURN.DEDUCTION_CONDITION_KEY_VAL", "VALUE"), Map.entry("SCM_VENDOR_RETURN.DEDUCTION_NOTICE_ISSUED_AT", "VALUE"), Map.entry("SCM_VENDOR_RETURN.DEDUCTION_NOTICE_FILE_URL", "VALUE"),
            // 공통코드 (공통 CM-16 A·CM-20 A 추가 속성 5개, 시스템 SY-78 A 이름·설명·정렬·사용 여부 9개, 구현 IM-572 A)
            Map.entry("SYS_CODE.ATTR1_VAL", "VALUE"), Map.entry("SYS_CODE.ATTR2_VAL", "VALUE"), Map.entry("SYS_CODE.ATTR3_VAL", "VALUE"),
            Map.entry("SYS_CODE.ATTR4_VAL", "VALUE"), Map.entry("SYS_CODE.ATTR5_VAL", "VALUE"),
            Map.entry("PRM_REVIEW.SELLER_REPLY_CN", "VALUE"),   // 판매자 답글 (SY-59 A, PM-431 A)
            Map.entry("SYS_CODE.CODE_NM", "VALUE"), Map.entry("SYS_CODE.CODE_ENGLISH_NM", "VALUE"), Map.entry("SYS_CODE.CODE_DESC", "VALUE"),
            Map.entry("SYS_CODE.SORT_SN", "VALUE"), Map.entry("SYS_CODE.USE_YN", "VALUE"),
            Map.entry("SYS_CODE_GROUP.CODE_GROUP_NM", "VALUE"), Map.entry("SYS_CODE_GROUP.CODE_GROUP_ENGLISH_NM", "VALUE"),
            Map.entry("SYS_CODE_GROUP.CODE_GROUP_DESC", "VALUE"), Map.entry("SYS_CODE_GROUP.USE_YN", "VALUE"));   // 가격 이력 종료 일시 (SY-69 A, 구현 IM-327 A)

    /** 데이터 변경 대상 항목인가 (상품 마스터 API가 바뀐 칸 중 대상만 고를 때, 구현 IM-481 A) */
    public static boolean isTarget(String table, String column) {
        return TARGETS.containsKey(table + "." + column);
    }

    public static final Set<String> CHANNELS = Set.of("SCREEN", "BATCH", "API");

    private final DataChangeLogMapper mapper;

    public DataChangeLog(DataChangeLogMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * @param changes 컬럼 → {이전 값, 이후 값}. 변경 사실 항목은 값을 넘겨도 null로 바꿔 넣는다
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(String table, long targetRowId, Map<String, Object[]> changes, String channelCd, Long adminActionLogId,
                       String reasonDesc, LocalDateTime at) {
        if (!CHANNELS.contains(channelCd)) throw new IllegalArgumentException("변경 경로: " + channelCd);
        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        for (Map.Entry<String, Object[]> e : changes.entrySet()) {
            String mode = TARGETS.get(table + "." + e.getKey());
            if (mode == null) throw new IllegalArgumentException("데이터 변경 대상이 아닌 항목: " + table + "." + e.getKey());
            boolean value = "VALUE".equals(mode);
            before.put(e.getKey(), value ? e.getValue()[0] : null);
            after.put(e.getKey(), value ? e.getValue()[1] : null);
        }
        Row r = new Row();
        r.loggedAt = at;
        r.targetTableNm = table;
        r.targetRowId = targetRowId;
        r.changedColumnJson = JSON.writeValueAsString(List.copyOf(changes.keySet()));
        r.beforeValueJson = JSON.writeValueAsString(before);
        r.afterValueJson = JSON.writeValueAsString(after);
        r.changeChannelCd = channelCd;
        r.adminActionLogId = adminActionLogId;
        r.changeReasonCn = reasonDesc;
        if (adminActionLogId == null && ActorContext.current().type() == ActorType.ADMIN
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            pending().changes.add(new PendingChange(mapper, r, ActorContext.current().id()));
        } else {
            mapper.insert(r);
        }
    }

    /** 같은 트랜잭션의 작업 로그만 연결한다. 다른 요청이나 REQUIRES_NEW의 로그를 가져오지 않는다. */
    public static void actionWritten(ActionLogRow action) {
        if ("SUCCESS".equals(action.resultCd) && TransactionSynchronizationManager.isSynchronizationActive()) {
            pending().actions.add(action);
        }
    }

    private static Pending pending() {
        for (var synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            if (synchronization instanceof Pending p) return p;
        }
        Pending p = new Pending();
        TransactionSynchronizationManager.registerSynchronization(p);
        return p;
    }

    private record PendingChange(DataChangeLogMapper mapper, Row row, String adminId) {}

    /** INSERT 전까지 행을 보관하므로 로그 UPDATE 권한이 필요 없고 업무 롤백도 그대로 따른다. */
    private static final class Pending implements TransactionSynchronization {
        final List<PendingChange> changes = new ArrayList<>();
        final List<ActionLogRow> actions = new ArrayList<>();

        @Override public void beforeCommit(boolean readOnly) {
            for (PendingChange change : changes) {
                List<ActionLogRow> candidates = actions.stream()
                        .filter(a -> change.adminId.equals(String.valueOf(a.adminUserId))).toList();
                List<ActionLogRow> exact = candidates.stream().filter(a ->
                        change.row.targetTableNm.equals(a.targetTableNm)
                                && Long.valueOf(change.row.targetRowId).equals(a.targetRowId)).toList();
                // 작업 대상과 변경 대상이 다를 수 있다(스타일의 콘텐츠, 할인 정책의 규칙 등).
                List<ActionLogRow> matched = exact.isEmpty() ? candidates : exact;
                if (matched.size() != 1 || matched.getFirst().adminActionLogId == null) {
                    throw new IllegalStateException("관리자 변경과 같은 트랜잭션의 작업 로그가 하나로 정해지지 않았습니다.");
                }
                change.row.adminActionLogId = matched.getFirst().adminActionLogId;
                try (var ignored = ActorContext.open(Actor.admin(Long.parseLong(change.adminId)))) {
                    change.mapper.insert(change.row);
                }
            }
        }
    }

    public static class Row extends Audited {
        public Long dataChangeLogId;
        public LocalDateTime loggedAt;
        public String targetTableNm;
        public long targetRowId;
        public String changedColumnJson;
        public String beforeValueJson;
        public String afterValueJson;
        public String changeChannelCd;
        public Long adminActionLogId;
        public String changeReasonCn;
    }
}
