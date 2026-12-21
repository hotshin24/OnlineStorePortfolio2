package com.shop.product.service;

import com.shop.admin.service.AdminAuthorization;
import com.shop.common.history.DataChangeLog;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.Audited;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.domain.MasterInsertRow;
import com.shop.product.mapper.ProductMasterMapper;
import com.shop.product.service.MasterRows.Field;
import com.shop.product.service.MasterRows.Kind;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.shop.product.service.MasterRows.at;
import static com.shop.product.service.MasterRows.fields;
import static com.shop.product.service.MasterRows.id;
import static com.shop.product.service.MasterRows.same;
import static com.shop.product.service.MasterRows.str;

/**
 * 상품 마스터 관리자 API: 브랜드·라인, 시즌, 관리 분류, 컬러 (상품 PC-209 A~PC-263 A, PC-353 A, PC-354 A, 구현 IM-481 A~IM-488 A).
 * <ul>
 *   <li>권한(IM-482 A): 조회 READ, 승인·반려 말고 모두 WRITE(컨트롤러). 담당 범위는 브랜드만: 수정·중지·재개는 그 브랜드(라인이면 상위 포함),
 *       라인 만들기는 상위가 범위 안, 새 브랜드는 브랜드 전체 범위만. 시즌·분류·컬러는 범위를 보지 않는다.</li>
 *   <li>동시 수정(IM-483 A): 행 버전 칸이 없어 화면에서 본 수정 일시(새 행은 비어 있음)가 잠근 행과 같을 때만 바꾼다. 다르면 409 MASTER_CHANGED.</li>
 *   <li>데이터 변경 로그(시스템 SY-69 A): 정의서가 "옛 값은 변경 로그"라고 적은 칸이 바뀌면 같은 트랜잭션에서 1행.</li>
 *   <li>상위·하위 잠금 순서: 중지는 자기 행 FOR UPDATE → 사용 중인 하위 잠금 읽기, 재개는 상위 행 FOR SHARE → 자기 행 FOR UPDATE.</li>
 * </ul>
 */
@Service
public class ProductMasterService {

    static final String BRAND = "PRD_BRAND", SEASON = "PRD_SEASON", CATEGORY = "PRD_CATEGORY", COLOR = "PRD_COLOR";
    static final Set<String> CONTROL = Set.of("expectUpdatedAt");

    // ---------------------------------------------------------------- 칸 허용 목록

    static final Map<String, Field> BRAND_FIELDS = fields(
            "BRAND_NM", Kind.STR, "BRAND_ENGLISH_NM", Kind.STR, "BRAND_SHORT_NM", Kind.STR, "RESPONSIBLE_ADMIN_USER_ID", Kind.ID, "SORT_SN", Kind.INT,
            "QUALITY_ASSURANCE_STANDARD_CN", Kind.STR, "AFTER_SERVICE_MANAGER_NM", Kind.STR, "AFTER_SERVICE_PHONE_NO", Kind.STR,
            "AFTER_SERVICE_EMAIL_VAL", Kind.STR, "AFTER_SERVICE_HOURS_CN", Kind.STR, "AFTER_SERVICE_REQUEST_URL", Kind.STR,
            "AFTER_SERVICE_ACCEPTANCE_GUIDE_CN", Kind.STR, "QUALITY_ASSURANCE_POLICY_URL", Kind.STR,
            "BRAND_SLUG_VAL", Kind.STR, "BRAND_TAGLINE_CN", Kind.STR, "BRAND_INTRODUCTION_CN", Kind.STR, "BRAND_LAUNCH_DT", Kind.DATE,
            "BRAND_LOGO_URL", Kind.STR, "BRAND_DARK_BACKGROUND_LOGO_URL", Kind.STR, "BRAND_SQUARE_LOGO_URL", Kind.STR,
            "BRAND_PRIMARY_COLOR_HEX_VAL", Kind.STR, "DEFAULT_STYLE_MOOD_CD", Kind.STR);
    static final Map<String, Field> BRAND_CREATE = merge(BRAND_FIELDS, fields("BRAND_CD", Kind.STR, "BRAND_TYPE_CD", Kind.STR, "PARENT_BRAND_ID", Kind.ID));
    /** 고시 기본값 3개: 하나라도 바뀌면 개정 번호 +1 (PC-230 A), 열려면 모두 필요 (IM-485 A) */
    static final List<String> NOTICE = List.of("QUALITY_ASSURANCE_STANDARD_CN", "AFTER_SERVICE_MANAGER_NM", "AFTER_SERVICE_PHONE_NO");

    static final List<String> PLAN = List.of("FIRST_RELEASE_TARGET_DT", "LAST_RELEASE_TARGET_DT", "SEASON_OFF_START_DT", "SEASON_OFF_END_DT",
            "POST_SEASON_STOCK_REVIEW_DUE_DT", "RELEASE_PLAN_CN", "TARGET_NET_SALES_AMT", "TARGET_SELL_THROUGH_RT", "TARGET_GROSS_MARGIN_RT");
    static final Map<String, Field> SEASON_FIELDS = fields(
            "SEASON_NM", Kind.STR, "SEASON_ENGLISH_NM", Kind.STR, "RESPONSIBLE_ADMIN_USER_ID", Kind.ID, "SEASON_START_DT", Kind.DATE, "SEASON_END_DT", Kind.DATE,
            "STYLE_NO_ISSUE_UNTIL_DT", Kind.DATE, "SEASON_PLAN_CONFIRMATION_TARGET_DT", Kind.DATE, "USE_YN", Kind.YN,
            "FIRST_RELEASE_TARGET_DT", Kind.DATE, "LAST_RELEASE_TARGET_DT", Kind.DATE, "SEASON_OFF_START_DT", Kind.DATE, "SEASON_OFF_END_DT", Kind.DATE,
            "POST_SEASON_STOCK_REVIEW_DUE_DT", Kind.DATE, "RELEASE_PLAN_CN", Kind.STR, "TARGET_NET_SALES_AMT", Kind.DEC,
            "TARGET_SELL_THROUGH_RT", Kind.DEC, "TARGET_GROSS_MARGIN_RT", Kind.DEC);
    static final Map<String, Field> SEASON_CREATE = merge(without(SEASON_FIELDS, "useYn"), fields("SEASON_YEAR_VAL", Kind.INT, "SEASON_TYPE_CD", Kind.STR));

    static final List<String> SMALL_ONLY = List.of("SIZE_MEASUREMENT_PART_JSON", "REQUIRED_DETAIL_ATTRIBUTE_JSON", "DEFAULT_BOX_SIZE_CD");
    static final Map<String, Field> CATEGORY_FIELDS = fields(
            "CLASSIFICATION_CRITERIA_CN", Kind.STR, "CLASSIFICATION_EXCLUSION_CN", Kind.STR, "RESPONSIBLE_ADMIN_USER_ID", Kind.ID,
            "NEXT_REVIEW_DUE_DT", Kind.DATE, "SORT_SN", Kind.INT,
            "SIZE_MEASUREMENT_PART_JSON", Kind.JSON, "REQUIRED_DETAIL_ATTRIBUTE_JSON", Kind.JSON, "DEFAULT_BOX_SIZE_CD", Kind.STR);

    /** 표준 기준: 승인된 컬러에서 바뀌면 개정 번호 +1 (PC-254 A) */
    static final List<String> COLOR_STANDARD = List.of("COLOR_HEX_VAL", "EXTERNAL_COLOR_STANDARD_CD", "EXTERNAL_COLOR_REFERENCE_NO",
            "REFERENCE_CIELAB_L_VAL", "REFERENCE_CIELAB_A_VAL", "REFERENCE_CIELAB_B_VAL", "COLOR_MEASUREMENT_CONDITION_CD");
    static final Map<String, Field> COLOR_FIELDS = fields(
            "COLOR_CD", Kind.STR, "COLOR_NM", Kind.STR, "COLOR_ENGLISH_NM", Kind.STR, "COLOR_FAMILY_CD", Kind.STR, "COLOR_PALETTE_TYPE_CD", Kind.STR,
            "COLOR_LIGHTNESS_BAND_CD", Kind.STR, "COLOR_SATURATION_BAND_CD", Kind.STR, "COLOR_UNDERTONE_CD", Kind.STR, "RESPONSIBLE_ADMIN_USER_ID", Kind.ID,
            "COLOR_HEX_VAL", Kind.STR, "EXTERNAL_COLOR_STANDARD_CD", Kind.STR, "EXTERNAL_COLOR_REFERENCE_NO", Kind.STR,
            "REFERENCE_CIELAB_L_VAL", Kind.DEC, "REFERENCE_CIELAB_A_VAL", Kind.DEC, "REFERENCE_CIELAB_B_VAL", Kind.DEC, "COLOR_MEASUREMENT_CONDITION_CD", Kind.STR,
            "REFERENCE_SWATCH_IMAGE_URL", Kind.STR, "REFERENCE_SWATCH_STORAGE_LOCATION_CN", Kind.STR, "REFERENCE_SWATCH_VERIFIED_AT", Kind.STR,
            "REFERENCE_SWATCH_REVIEW_DUE_DT", Kind.DATE, "COLOR_SEARCH_ALIAS_JSON", Kind.JSON, "COLOR_SELECTION_CRITERIA_CN", Kind.STR,
            "DYE_TRANSFER_CAUTION_YN", Kind.YN, "METAMERISM_CHECK_YN", Kind.YN, "SORT_SN", Kind.INT);
    static final int ALIAS_MAX = 10, ALIAS_LEN = 30;

    static final Set<String> CATEGORY_JSON = Set.of("SIZE_MEASUREMENT_PART_JSON", "REQUIRED_DETAIL_ATTRIBUTE_JSON");
    static final Set<String> COLOR_JSON = Set.of("COLOR_SEARCH_ALIAS_JSON");

    private final ProductMasterMapper mapper;
    private final AdminAuthorization auth;
    private final DataChangeLog changes;
    private final StatusHistory history;
    private final Clock clock;
    private final com.shop.common.code.CodeCache codes;
    private final DisplayPublisher publisher;
    private final DisplayVersioner versioner;

    public ProductMasterService(ProductMasterMapper mapper, AdminAuthorization auth, DataChangeLog changes, StatusHistory history, Clock clock,
                                com.shop.common.code.CodeCache codes, DisplayPublisher publisher, DisplayVersioner versioner) {
        this.codes = codes;
        this.publisher = publisher;
        this.versioner = versioner;
        this.mapper = mapper;
        this.auth = auth;
        this.changes = changes;
        this.history = history;
        this.clock = clock;
    }

    // ================================================================ 브랜드·라인

    @Transactional(readOnly = true)
    public List<Map<String, Object>> brands(String useYn) {
        return MasterRows.views(mapper.brands(useYn), Set.of());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> brand(long id) {
        Map<String, Object> r = mustFind(BRAND, "BRAND_ID", id);
        Map<String, Object> v = MasterRows.view(r, Set.of());
        v.put("slugLocked", brandPublished(r));
        if ("BRAND".equals(str(r, "BRAND_TYPE_CD"))) v.put("lines", MasterRows.views(mapper.lines(id), Set.of()));
        if (id(r, "PARENT_BRAND_ID") != null) v.put("parent", codeName(BRAND, "BRAND_ID", "BRAND_CD", "BRAND_NM", id(r, "PARENT_BRAND_ID")));
        if (id(r, "SUCCESSOR_BRAND_ID") != null) v.put("successor", codeName(BRAND, "BRAND_ID", "BRAND_CD", "BRAND_NM", id(r, "SUCCESSOR_BRAND_ID")));
        return names(v, r);
    }

    /** 새 행은 사용 안 함·사용 시작 전 (PC-227 A, PC-353 A). 라인은 상위가 담당 범위 안, 새 브랜드는 브랜드 전체 범위만 */
    @Transactional
    public long createBrand(long adminId, Map<String, Object> body) {
        LocalDateTime now = now();
        LinkedHashMap<String, Object> v = MasterRows.pick(body, BRAND_CREATE, CONTROL);
        String kind = (String) v.get("BRAND_TYPE_CD");
        required(v, "BRAND_CD", "BRAND_TYPE_CD", "BRAND_NM", "BRAND_ENGLISH_NM");
        if ("LINE".equals(kind)) {
            Long parentId = (Long) v.get("PARENT_BRAND_ID");
            if (parentId == null) throw invalid("라인은 상위 브랜드가 필요합니다.");
            Map<String, Object> p = mapper.shareRow(BRAND, "BRAND_ID", parentId);
            if (p == null || !"BRAND".equals(str(p, "BRAND_TYPE_CD"))) throw invalid("상위 브랜드가 없거나 라인입니다.");
            if ("N".equals(str(p, "USE_YN")) && !"PREPARING".equals(str(p, "BRAND_STOP_REASON_CD")))
                throw state("사용 중지된 브랜드에는 새 라인을 만들 수 없습니다 (PC-225 A).");
            auth.requireBrands(adminId, List.of(parentId));
        } else if ("BRAND".equals(kind)) {
            if (v.get("PARENT_BRAND_ID") != null) throw invalid("브랜드에는 상위가 없습니다.");
            if (mapper.countAllBrandScope(adminId, now) == 0)
                throw new BusinessException(ErrorCode.ADMIN_SCOPE_DENIED, "새 브랜드는 브랜드 전체 담당 범위가 있는 관리자만 만듭니다 (PC-353 A).");
        } else throw invalid("구분은 BRAND·LINE입니다.");
        notReserved("BRAND_ABBREVIATION", (String) v.get("BRAND_CD"));
        if (v.get("BRAND_SLUG_VAL") != null) notReserved("BRAND_SHOP_PATH_KEY", (String) v.get("BRAND_SLUG_VAL"));
        v.put("USE_YN", "N");
        v.put("BRAND_STOP_REASON_CD", "PREPARING");
        v.put("USE_STATUS_CHANGED_AT", now);
        if (NOTICE.stream().anyMatch(c -> v.get(c) != null)) v.put("NOTICE_DEFAULT_CHANGED_AT", now);
        return insert(BRAND, v);
    }

    @Transactional
    public void updateBrand(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> r = lock(BRAND, "BRAND_ID", id);
        auth.requireBrands(adminId, List.of(id));
        expect(r, body);
        LinkedHashMap<String, Object> sets = changed(r, MasterRows.pick(body, BRAND_FIELDS, CONTROL));
        if (sets.containsKey("BRAND_SLUG_VAL")) {
            if (r.get("BRAND_SLUG_VAL") != null && brandPublished(r))
                throw state("고객에게 공개된 브랜드관 경로 키는 바꿀 수 없습니다 (PC-223 A, IM-484 A).");
            if (sets.get("BRAND_SLUG_VAL") != null) notReserved("BRAND_SHOP_PATH_KEY", (String) sets.get("BRAND_SLUG_VAL"));
        }
        if (NOTICE.stream().anyMatch(sets::containsKey)) {
            boolean wasEmpty = NOTICE.stream().allMatch(c -> r.get(c) == null);
            boolean nowEmpty = NOTICE.stream().allMatch(c -> sets.containsKey(c) ? sets.get(c) == null : r.get(c) == null);
            if (nowEmpty && "Y".equals(str(r, "USE_YN"))) throw state("사용 중인 브랜드의 고시 기본값을 모두 비울 수 없습니다 (IM-485 A).");
            sets.put("NOTICE_DEFAULT_CHANGED_AT", nowEmpty ? null : now);
            if (!wasEmpty) sets.put("NOTICE_DEFAULT_VER", ((Number) r.get("NOTICE_DEFAULT_VER")).intValue() + 1);
        }
        apply(BRAND, "BRAND_ID", id, r, sets, null, now);
        // 고시 기본값이 바뀌면 공개된 그 브랜드 상품의 고시 표시 버전을 같은 트랜잭션에서 바꾼다 (PC-199 A, PC-230 A).
        // 라인은 고시 기본값을 물려받지 않아(PC-222 A) 이 브랜드 행을 쓰는 스타일만. 스타일 ID 순으로 잠근다
        if (NOTICE.stream().anyMatch(sets::containsKey))
            for (long styleId : mapper.publishedStyleIds(id))
                versioner.refresh(publisher.lock(styleId), new DisplayVersioner.Meta("SOURCE_VALUE_CHANGED", "브랜드 고시 기본값 변경", adminId, null, null));
    }

    /** 중지 (PC-225 A, PC-226 A, PC-228 A): 사유 필수, 사용 중인 라인이 있으면 상위 브랜드는 중지 불가 */
    @Transactional
    public void stopBrand(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> r = lock(BRAND, "BRAND_ID", id);
        auth.requireBrands(adminId, List.of(id));
        expect(r, body);
        if (!"Y".equals(str(r, "USE_YN"))) throw state("이미 사용 중지된 브랜드입니다.");
        String reason = text(body, "stopReasonCd");
        if (!Set.of("TEMPORARY_HOLD", "REBRANDING", "OPERATION_ENDED", "OTHER").contains(reason)) throw invalid("중지 사유는 TEMPORARY_HOLD·REBRANDING·OPERATION_ENDED·OTHER입니다.");
        Long successor = longValue(body, "successorBrandId");
        if (successor != null) {
            if (!Set.of("REBRANDING", "OPERATION_ENDED").contains(reason)) throw invalid("후속 브랜드는 개편·운영 종료일 때만 지정합니다.");
            if (successor == id || mapper.findRow(BRAND, "BRAND_ID", successor) == null) throw invalid("후속 브랜드가 없습니다.");
        }
        if ("BRAND".equals(str(r, "BRAND_TYPE_CD")) && mapper.countActiveLines(id) > 0)
            throw state("사용 중인 라인이 있어 상위 브랜드를 중지할 수 없습니다. 라인부터 중지하세요 (PC-225 A).");
        LinkedHashMap<String, Object> sets = new LinkedHashMap<>();
        sets.put("USE_YN", "N");
        sets.put("BRAND_STOP_REASON_CD", reason);
        sets.put("BRAND_STOP_REASON_CN", reasonText(body, reason));
        sets.put("SUCCESSOR_BRAND_ID", successor);
        sets.put("USE_STATUS_CHANGED_AT", now);
        apply(BRAND, "BRAND_ID", id, r, sets, reasonText(body, reason), now);
    }

    /** 재개 (IM-485 A): 라인은 상위가 사용 중일 때만, 고시 기본값 3개가 모두 있어야 함. 상위 FOR SHARE → 자기 행 */
    @Transactional
    public void resumeBrand(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> peek = mustFind(BRAND, "BRAND_ID", id);
        Long parentId = id(peek, "PARENT_BRAND_ID");
        if (parentId != null) {
            Map<String, Object> p = mapper.shareRow(BRAND, "BRAND_ID", parentId);
            if (p == null || !"Y".equals(str(p, "USE_YN"))) throw state("상위 브랜드가 사용 중일 때만 라인을 열 수 있습니다 (IM-485 A).");
        }
        Map<String, Object> r = lock(BRAND, "BRAND_ID", id);
        auth.requireBrands(adminId, List.of(id));
        expect(r, body);
        if (!"N".equals(str(r, "USE_YN"))) throw state("이미 사용 중인 브랜드입니다.");
        if (NOTICE.stream().anyMatch(c -> r.get(c) == null))
            throw state("고시 기본값(품질보증기준·A/S 책임자·A/S 전화번호)을 모두 채운 뒤 열 수 있습니다 (IM-485 A).");
        apply(BRAND, "BRAND_ID", id, r, reopen("BRAND_STOP_REASON_CD", "BRAND_STOP_REASON_CN", "SUCCESSOR_BRAND_ID", now), null, now);
    }

    /** 공개 판단 (IM-484 A): 그 브랜드(라인) 스타일이 고객에게 공개됐거나 최초 공개일이 오늘 이전 */
    private boolean brandPublished(Map<String, Object> r) {
        LocalDate launch = MasterRows.date(r, "BRAND_LAUNCH_DT");
        if (launch != null && !launch.isAfter(now().toLocalDate())) return true;
        return mapper.countPublishedStyles(id(r, "BRAND_ID")) > 0;
    }

    // ================================================================ 시즌

    @Transactional(readOnly = true)
    public List<Map<String, Object>> seasons(String statusCd) {
        return MasterRows.views(mapper.seasons(statusCd), Set.of());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> season(long id) {
        Map<String, Object> r = mustFind(SEASON, "SEASON_ID", id);
        return names(MasterRows.view(r, Set.of()), r);
    }

    /** 새 시즌은 기획 중 (PC-240 A). 약어 = 연도 끝 2자리 + 구분 (PC-237 A, CHECK), 재사용 금지 */
    @Transactional
    public long createSeason(long adminId, Map<String, Object> body) {
        LocalDateTime now = now();
        LinkedHashMap<String, Object> v = MasterRows.pick(body, SEASON_CREATE, CONTROL);
        required(v, "SEASON_YEAR_VAL", "SEASON_TYPE_CD", "SEASON_NM", "SEASON_START_DT", "SEASON_END_DT");
        int year = (Integer) v.get("SEASON_YEAR_VAL");
        String type = (String) v.get("SEASON_TYPE_CD");
        if (!Set.of("SS", "FW").contains(type)) throw invalid("시즌 구분은 SS·FW입니다.");
        String cd = String.format("%02d%s", year % 100, type);
        notReserved("SEASON_ABBREVIATION", cd);
        LinkedHashMap<String, Object> row = new LinkedHashMap<>();
        row.put("SEASON_CD", cd);
        row.putAll(v);
        row.put("SEASON_STATUS_CD", "PLANNING");
        row.put("SEASON_STATUS_CHANGED_AT", now);
        return insert(SEASON, row);
    }

    /**
     * 수정 (IM-485 A, IM-486 A): 사용 여부는 기획 중·운영 중만 수동으로. 계획 항목을 고치면 기획 중은 확정을 비우고,
     * 운영 중·마감 검토 중은 이 저장이 다시 확정(고친 사람·시각). 운영 마감·기획 취소는 계획 항목을 고칠 수 없다.
     */
    @Transactional
    public void updateSeason(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> r = lock(SEASON, "SEASON_ID", id);
        expect(r, body);
        String status = str(r, "SEASON_STATUS_CD");
        LinkedHashMap<String, Object> sets = changed(r, MasterRows.pick(body, SEASON_FIELDS, CONTROL));
        if (sets.containsKey("USE_YN") && !Set.of("PLANNING", "OPERATING").contains(status))
            throw state("사용 여부는 기획 중·운영 중 시즌만 바꿉니다. 운영 마감·기획 취소는 사용 안 함으로 고정입니다 (IM-485 A).");
        if (PLAN.stream().anyMatch(sets::containsKey)) {
            if (Set.of("CLOSED", "CANCELED").contains(status)) throw state("운영 마감·기획 취소 시즌의 계획은 고칠 수 없습니다 (IM-486 A).");
            boolean planning = "PLANNING".equals(status);
            sets.put("SEASON_PLAN_CONFIRMED_AT", planning ? null : now);
            sets.put("SEASON_PLAN_CONFIRMED_BY_ADMIN_USER_ID", planning ? null : adminId);
        }
        apply(SEASON, "SEASON_ID", id, r, sets, null, now);
    }

    /** 운영 계획 확정 (PC-242 A): 운영 마감·기획 취소가 아니면, 확정 일시·관리자를 덮어씀 */
    @Transactional
    public void confirmSeasonPlan(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> r = lock(SEASON, "SEASON_ID", id);
        expect(r, body);
        if (Set.of("CLOSED", "CANCELED").contains(str(r, "SEASON_STATUS_CD"))) throw state("운영 마감·기획 취소 시즌은 계획을 확정하지 않습니다.");
        LinkedHashMap<String, Object> sets = new LinkedHashMap<>();
        sets.put("SEASON_PLAN_CONFIRMED_AT", now);
        sets.put("SEASON_PLAN_CONFIRMED_BY_ADMIN_USER_ID", adminId);
        apply(SEASON, "SEASON_ID", id, r, sets, null, now);
    }

    static final Map<String, Set<String>> SEASON_NEXT = Map.of("PLANNING", Set.of("OPERATING", "CANCELED"), "OPERATING", Set.of("CLOSING"),
            "CLOSING", Set.of("CLOSED"));

    /** 상태 전이 (PC-240 A, PC-241 A): 앞으로만, 운영 시작은 계획 확정 뒤, 기획 취소는 살아 있는 스타일이 없을 때, 전이마다 상태 이력 */
    @Transactional
    public String transitSeason(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> r = lock(SEASON, "SEASON_ID", id);
        expect(r, body);
        String from = str(r, "SEASON_STATUS_CD");
        String to = text(body, "toStatusCd");
        if (to == null || !SEASON_NEXT.getOrDefault(from, Set.of()).contains(to))
            throw state("시즌 상태는 기획 중 → 운영 중 → 마감 검토 중 → 운영 마감, 또는 기획 중 → 기획 취소로만 바뀝니다. 지금 " + from);
        LinkedHashMap<String, Object> sets = new LinkedHashMap<>();
        sets.put("SEASON_STATUS_CD", to);
        sets.put("SEASON_STATUS_CHANGED_AT", now);
        if ("OPERATING".equals(to) && r.get("SEASON_PLAN_CONFIRMED_AT") == null) throw state("운영 계획을 확정한 뒤 운영을 시작합니다 (PC-242 A).");
        if (Set.of("CLOSED", "CANCELED").contains(to)) {
            String reason = text(body, "endReasonCd");
            Set<String> ok = "CLOSED".equals(to) ? Set.of("PLANNED_CLOSE", "EARLY_CLOSE", "OTHER") : Set.of("PLAN_CANCELED", "OTHER");
            if (!ok.contains(reason)) throw invalid("사유는 " + String.join("·", ok) + " 중 하나입니다.");
            String cn = text(body, "endReasonCn");
            if (Set.of("EARLY_CLOSE", "OTHER").contains(reason) && cn == null) throw invalid("조기 마감·기타는 상세 사유가 필요합니다.");
            if ("CANCELED".equals(to) && mapper.countLiveSeasonStyles(id) > 0)
                throw state("이 시즌을 가리키는 스타일 중 출시 전 취소가 아닌 것이 있어 기획 취소할 수 없습니다 (PC-240 A).");
            sets.put("SEASON_END_REASON_CD", reason);
            sets.put("SEASON_END_REASON_CN", cn);
            sets.put("USE_YN", "N");
        }
        apply(SEASON, "SEASON_ID", id, r, changed(r, sets), null, now);
        history.record(SEASON, id, "SEASON_STATUS_CD", from, to, text(body, "endReasonCn"), now);
        return to;
    }

    // ================================================================ 관리 분류

    @Transactional(readOnly = true)
    public List<Map<String, Object>> categories(boolean reviewDueOnly) {
        return MasterRows.views(mapper.categories(reviewDueOnly ? now().toLocalDate() : null), Set.of());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> category(long id) {
        Map<String, Object> r = mustFind(CATEGORY, "CATEGORY_ID", id);
        Map<String, Object> v = names(MasterRows.view(r, CATEGORY_JSON), r);
        if (id(r, "SUCCESSOR_CATEGORY_ID") != null)
            v.put("successor", codeName(CATEGORY, "CATEGORY_ID", "CATEGORY_PATH_KEY_VAL", "CATEGORY_NM", id(r, "SUCCESSOR_CATEGORY_ID")));
        return v;
    }

    /** 운영 칸만 (PC-211 A): 행 추가·코드·품번 약어·고시 품목군·사이즈 체계는 Flyway */
    @Transactional
    public void updateCategory(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> r = lock(CATEGORY, "CATEGORY_ID", id);
        expect(r, body);
        LinkedHashMap<String, Object> sets = changed(r, MasterRows.pick(body, CATEGORY_FIELDS, CONTROL));
        if (((Number) r.get("CATEGORY_LEVEL_VAL")).intValue() != 3 && SMALL_ONLY.stream().anyMatch(c -> sets.get(c) != null))
            throw invalid("실측 부위·필수 속성·기본 박스 규격은 소분류만 가집니다 (PC-219 A, PC-220 A).");
        apply(CATEGORY, "CATEGORY_ID", id, r, sets, null, now);
    }

    /** 검토 완료 (PC-218 A): 검토만 해도 마지막 검토 일시·관리자를 남기고 다음 검토 예정일을 받는다 */
    @Transactional
    public void reviewCategory(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> r = lock(CATEGORY, "CATEGORY_ID", id);
        expect(r, body);
        LinkedHashMap<String, Object> sets = new LinkedHashMap<>();
        sets.put("LAST_REVIEWED_AT", now);
        sets.put("LAST_REVIEWED_BY_ADMIN_USER_ID", adminId);
        if (body.containsKey("nextReviewDueDt")) {
            LocalDate due = (LocalDate) MasterRows.convert("nextReviewDueDt", body.get("nextReviewDueDt"), Kind.DATE);
            if (due != null && !due.isAfter(now.toLocalDate())) throw invalid("다음 검토 예정일은 오늘 뒤입니다.");
            sets.put("NEXT_REVIEW_DUE_DT", due);
        }
        apply(CATEGORY, "CATEGORY_ID", id, r, sets, null, now);
    }

    /** 중지 (PC-212 C, PC-213 A, PC-214 A): 사용 중인 하위가 있으면 불가, 통합이면 후속 분류(같은 단계, 사용 중) 필수 */
    @Transactional
    public void stopCategory(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> r = lock(CATEGORY, "CATEGORY_ID", id);
        expect(r, body);
        if (!"Y".equals(str(r, "USE_YN"))) throw state("이미 사용 중지된 분류입니다.");
        String reason = text(body, "stopReasonCd");
        if (!Set.of("TEMPORARY_REVIEW", "MERGED", "RETIRED", "OTHER").contains(reason)) throw invalid("중지 사유는 TEMPORARY_REVIEW·MERGED·RETIRED·OTHER입니다.");
        Long successor = longValue(body, "successorCategoryId");
        if ("MERGED".equals(reason)) {
            Map<String, Object> s = successor == null || successor == id ? null : mapper.findRow(CATEGORY, "CATEGORY_ID", successor);
            if (s == null || !"Y".equals(str(s, "USE_YN")) || !Objects.equals(s.get("CATEGORY_LEVEL_VAL"), r.get("CATEGORY_LEVEL_VAL")))
                throw invalid("통합이면 같은 단계의 사용 중인 후속 분류가 필요합니다 (PC-214 A).");
        } else if (successor != null) throw invalid("후속 분류는 통합일 때만 지정합니다.");
        if (((Number) r.get("CATEGORY_LEVEL_VAL")).intValue() < 3 && mapper.countActiveChildren(str(r, "CATEGORY_PATH_KEY_VAL")) > 0)
            throw state("사용 중인 하위 분류가 있어 중지할 수 없습니다. 하위부터 중지하세요 (PC-212 C).");
        LinkedHashMap<String, Object> sets = new LinkedHashMap<>();
        sets.put("USE_YN", "N");
        sets.put("CATEGORY_STOP_REASON_CD", reason);
        sets.put("CATEGORY_STOP_REASON_CN", reasonText(body, reason));
        sets.put("SUCCESSOR_CATEGORY_ID", successor);
        sets.put("USE_STATUS_CHANGED_AT", now);
        apply(CATEGORY, "CATEGORY_ID", id, r, sets, reasonText(body, reason), now);
    }

    /** 재개 (IM-485 A): 상위가 사용 중일 때만. 미리 넣은 사용 시작 전 분류도 이것으로 연다 */
    @Transactional
    public void resumeCategory(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> peek = mustFind(CATEGORY, "CATEGORY_ID", id);
        String parentKey = str(peek, "PARENT_CATEGORY_PATH_KEY_VAL");
        if (parentKey != null) {
            Long pid = mapper.findCategoryIdByPath(parentKey);
            Map<String, Object> p = pid == null ? null : mapper.shareRow(CATEGORY, "CATEGORY_ID", pid);
            if (p == null || !"Y".equals(str(p, "USE_YN"))) throw state("상위 분류가 사용 중일 때만 열 수 있습니다 (IM-485 A).");
        }
        Map<String, Object> r = lock(CATEGORY, "CATEGORY_ID", id);
        expect(r, body);
        if (!"N".equals(str(r, "USE_YN"))) throw state("이미 사용 중인 분류입니다.");
        apply(CATEGORY, "CATEGORY_ID", id, r, reopen("CATEGORY_STOP_REASON_CD", "CATEGORY_STOP_REASON_CN", "SUCCESSOR_CATEGORY_ID", now), null, now);
    }

    // ================================================================ 컬러

    @Transactional(readOnly = true)
    public List<Map<String, Object>> colors(String useYn, String familyCd, String q) {
        return MasterRows.views(mapper.colors(useYn, familyCd, q == null || q.isBlank() ? null : q.strip()), COLOR_JSON);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> color(long id) {
        Map<String, Object> r = mustFind(COLOR, "COLOR_ID", id);
        Map<String, Object> v = names(MasterRows.view(r, COLOR_JSON), r);
        if (id(r, "SUCCESSOR_COLOR_ID") != null) v.put("successor", codeName(COLOR, "COLOR_ID", "COLOR_CD", "COLOR_NM", id(r, "SUCCESSOR_COLOR_ID")));
        return v;
    }

    // ================================================================ 관리자 10 고를 값·이름 (IM-641 A, IM-643 A)

    /** 고를 값: columns "테이블.컬럼" → 코드 그룹, codes 그룹 → [코드, 이름], 담당 관리자 후보, 이 관리자의 브랜드 범위 */
    public record Options(Map<String, String> columns, Map<String, List<List<String>>> codes, List<Map<String, Object>> admins,
                          boolean allBrandScope, List<Long> scopeBrandIds) {}

    @Transactional(readOnly = true)
    public Options options(long adminId) {
        LocalDateTime now = now();
        Map<String, String> columns = new LinkedHashMap<>();
        for (Map<String, Object> r : mapper.codeColumns()) columns.put((String) r.get("COL"), (String) r.get("CODE_GROUP_CD"));
        Map<String, List<List<String>>> out = new LinkedHashMap<>();
        for (String g : new java.util.LinkedHashSet<>(columns.values())) {
            List<List<String>> vals = new java.util.ArrayList<>();
            for (com.shop.common.code.CodeRows.Value cv : codes.values(g).values())
                if ("Y".equals(cv.useYn)) vals.add(java.util.Arrays.asList(cv.codeCd, cv.codeNm));
            out.put(g, vals);
        }
        return new Options(columns, out, mapper.adminCandidates(now), mapper.countAllBrandScope(adminId, now) > 0, mapper.scopeBrandIds(adminId, now));
    }

    /** 상세에 관리자 이름: "…_ADMIN_ID" 칸 → "…_ADMIN_NM", 관리자가 만든 행은 등록자 ID·이름 (IM-643 A) */
    private Map<String, Object> names(Map<String, Object> v, Map<String, Object> r) {
        Map<String, Long> ids = new LinkedHashMap<>();
        r.forEach((k, val) -> { if (k.endsWith("_ADMIN_ID") && val instanceof Number n) ids.put(k, n.longValue()); });
        Long creator = null;
        if ("ADMIN".equals(str(r, "CREATED_BY_TYPE_CD"))) {
            try { creator = Long.valueOf(str(r, "CREATED_BY")); } catch (NumberFormatException ignored) { }
        }
        Set<Long> all = new HashSet<>(ids.values());
        if (creator != null) all.add(creator);
        if (all.isEmpty()) return v;
        Map<Long, String> nm = new HashMap<>();
        for (Map<String, Object> a : mapper.adminNames(all)) nm.put(((Number) a.get("ADMIN_USER_ID")).longValue(), (String) a.get("ADMIN_NM"));
        ids.forEach((k, i) -> v.put(MasterRows.camel(k.substring(0, k.length() - 3) + "_NM"), nm.get(i)));
        if (creator != null) {
            v.put("createdByAdminId", creator);
            v.put("createdByAdminNm", nm.get(creator));
        }
        return v;
    }

    private Map<String, Object> codeName(String table, String idCol, String codeCol, String nameCol, long id) {
        Map<String, Object> r = mapper.rowCodeName(table, idCol, codeCol, nameCol, id);
        if (r == null) return null;
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", id);
        o.put("cd", r.get("CD"));
        o.put("nm", r.get("NM"));
        return o;
    }

    /** 초안 (PC-250 A, PC-255 A, PC-256 A): 사용 안 함·사용 시작 전, 이름·별칭 겹침 검사(IM-487 A) */
    @Transactional
    public long createColor(long adminId, Map<String, Object> body) {
        LocalDateTime now = now();
        LinkedHashMap<String, Object> v = MasterRows.pick(body, COLOR_FIELDS, CONTROL);
        required(v, "COLOR_CD", "COLOR_NM", "COLOR_ENGLISH_NM", "COLOR_FAMILY_CD");
        if ("NONE".equals(v.get("COLOR_CD")) || "NONE".equals(v.get("COLOR_FAMILY_CD"))) throw invalid("가상 컬러 NONE은 시드만 씁니다 (PC-263 A).");
        notReserved("COLOR_CD", (String) v.get("COLOR_CD"));
        checkNames(null, (String) v.get("COLOR_NM"), (String) v.get("COLOR_SEARCH_ALIAS_JSON"));
        v.put("USE_YN", "N");
        v.put("COLOR_STOP_REASON_CD", "PREPARING");
        v.put("USE_STATUS_CHANGED_AT", now);
        return insert(COLOR, v);
    }

    /**
     * 수정 (IM-487 A, IM-488 A): 코드는 첫 사용 전이면 승인 전후 모두 바꾸고 옛 코드는 재사용 금지 값으로. 승인된 컬러의 표준 기준이 바뀌면 개정 번호 +1.
     */
    @Transactional
    public void updateColor(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> r = lock(COLOR, "COLOR_ID", id);
        expect(r, body);
        if ("NONE".equals(str(r, "COLOR_CD"))) throw state("가상 컬러 NONE은 고치지 않습니다 (PC-263 A).");
        LinkedHashMap<String, Object> sets = changed(r, MasterRows.pick(body, COLOR_FIELDS, CONTROL));
        if ("NONE".equals(sets.get("COLOR_FAMILY_CD"))) throw invalid("계열 NONE은 가상 컬러만 씁니다.");
        if (sets.containsKey("COLOR_CD")) {
            if (r.get("FIRST_USED_AT") != null) throw state("이미 스타일에 쓴 컬러의 코드는 바꿀 수 없습니다 (PC-263 A).");
            String code = (String) sets.get("COLOR_CD");
            if (code == null || "NONE".equals(code)) throw invalid("컬러 코드가 필요합니다.");
            notReserved("COLOR_CD", code);
            mapper.insertReserved("COLOR_CD", str(r, "COLOR_CD"), COLOR, id, "MASTER_PHYSICAL_DELETE", at(r, "CREATED_AT"), new Audited() {});
        }
        if (sets.containsKey("COLOR_NM") || sets.containsKey("COLOR_SEARCH_ALIAS_JSON"))
            checkNames(id, sets.containsKey("COLOR_NM") ? (String) sets.get("COLOR_NM") : str(r, "COLOR_NM"),
                    sets.containsKey("COLOR_SEARCH_ALIAS_JSON") ? (String) sets.get("COLOR_SEARCH_ALIAS_JSON") : str(r, "COLOR_SEARCH_ALIAS_JSON"));
        if (r.get("COLOR_APPROVED_AT") != null && COLOR_STANDARD.stream().anyMatch(sets::containsKey)) {
            sets.put("COLOR_STANDARD_VER", ((Number) r.get("COLOR_STANDARD_VER")).intValue() + 1);
            sets.put("COLOR_STANDARD_CHANGED_AT", now);
        }
        apply(COLOR, "COLOR_ID", id, r, sets, null, now);
    }

    /** 승인 (PC-250 A, PC-354 A): 승인 전 초안만, 등록한 관리자가 아닌 사람 */
    @Transactional
    public void approveColor(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> r = draft(adminId, id, body);
        LinkedHashMap<String, Object> sets = reopen("COLOR_STOP_REASON_CD", "COLOR_STOP_REASON_CN", "SUCCESSOR_COLOR_ID", now);
        sets.put("COLOR_APPROVED_AT", now);
        sets.put("COLOR_APPROVED_BY_ADMIN_USER_ID", adminId);
        apply(COLOR, "COLOR_ID", id, r, sets, null, now);
    }

    /** 반려 (PC-250 A): 초안을 지우고 코드는 재사용 금지 값으로 */
    @Transactional
    public String rejectColor(long adminId, long id, Map<String, Object> body) {
        Map<String, Object> r = draft(adminId, id, body);
        mapper.insertReserved("COLOR_CD", str(r, "COLOR_CD"), COLOR, id, "PRE_APPROVAL_DELETE", at(r, "CREATED_AT"), new Audited() {});
        mapper.deleteRow(COLOR, "COLOR_ID", id);
        return str(r, "COLOR_CD");
    }

    /** 중지 (PC-251 A, PC-252 A): 승인된 사용 중 컬러, 중복 통합이면 후속 컬러(승인·사용 중) 필수. 기존 스타일 컬러는 옮기지 않는다 */
    @Transactional
    public void stopColor(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> r = lock(COLOR, "COLOR_ID", id);
        expect(r, body);
        if ("NONE".equals(str(r, "COLOR_CD"))) throw state("가상 컬러 NONE은 중지하지 않습니다 (PC-263 A).");
        if (!"Y".equals(str(r, "USE_YN"))) throw state("사용 중인 컬러만 중지합니다.");
        String reason = text(body, "stopReasonCd");
        if (!Set.of("DUPLICATE_MERGED", "PALETTE_RETIRED", "REFERENCE_REVIEW", "OTHER").contains(reason))
            throw invalid("중지 사유는 DUPLICATE_MERGED·PALETTE_RETIRED·REFERENCE_REVIEW·OTHER입니다.");
        Long successor = longValue(body, "successorColorId");
        if (successor != null || "DUPLICATE_MERGED".equals(reason)) {
            if (!Set.of("DUPLICATE_MERGED", "PALETTE_RETIRED").contains(reason)) throw invalid("후속 컬러는 중복 통합·팔레트 종료일 때만 지정합니다.");
            Map<String, Object> s = successor == null || successor == id ? null : mapper.findRow(COLOR, "COLOR_ID", successor);
            if (s == null || !"Y".equals(str(s, "USE_YN"))) throw invalid("후속 컬러는 승인된 사용 중 컬러입니다 (PC-252 A).");
        }
        LinkedHashMap<String, Object> sets = new LinkedHashMap<>();
        sets.put("USE_YN", "N");
        sets.put("COLOR_STOP_REASON_CD", reason);
        sets.put("COLOR_STOP_REASON_CN", reasonText(body, reason));
        sets.put("SUCCESSOR_COLOR_ID", successor);
        sets.put("USE_STATUS_CHANGED_AT", now);
        apply(COLOR, "COLOR_ID", id, r, sets, reasonText(body, reason), now);
    }

    /** 재개 (IM-485 A): 승인된 컬러만. 승인 전 초안은 승인으로만 연다 */
    @Transactional
    public void resumeColor(long adminId, long id, Map<String, Object> body) {
        LocalDateTime now = now();
        Map<String, Object> r = lock(COLOR, "COLOR_ID", id);
        expect(r, body);
        if (r.get("COLOR_APPROVED_AT") == null) throw state("승인 전 컬러는 승인으로 엽니다 (IM-485 A).");
        if (!"N".equals(str(r, "USE_YN"))) throw state("이미 사용 중인 컬러입니다.");
        apply(COLOR, "COLOR_ID", id, r, reopen("COLOR_STOP_REASON_CD", "COLOR_STOP_REASON_CN", "SUCCESSOR_COLOR_ID", now), null, now);
    }

    private Map<String, Object> draft(long adminId, long id, Map<String, Object> body) {
        Map<String, Object> r = lock(COLOR, "COLOR_ID", id);
        expect(r, body);
        if (r.get("COLOR_APPROVED_AT") != null || !"PREPARING".equals(str(r, "COLOR_STOP_REASON_CD")))
            throw state("승인 전 초안만 승인·반려합니다.");
        if ("ADMIN".equals(str(r, "CREATED_BY_TYPE_CD")) && String.valueOf(adminId).equals(str(r, "CREATED_BY")))
            throw new BusinessException(ErrorCode.MASTER_SELF_APPROVAL, "초안을 등록한 관리자는 승인·반려할 수 없습니다 (PC-354 A).");
        return r;
    }

    /**
     * 겹침 검사 (IM-487 A): 지우지 않은 모든 컬러의 표준 이름·별칭과, 앞뒤 공백을 지우고 영문 소문자로 바꿔 비교한다.
     * 별칭은 1개 30자까지·10개까지이고 자기 행 안 중복도 거부한다. 일부만 같은 것은 겹침이 아니다.
     */
    private void checkNames(Long selfId, String name, String aliasesJson) {
        Set<String> mine = new HashSet<>();
        mine.add(norm(name));
        JsonNode aliases = MasterRows.tree(aliasesJson);
        if (aliases != null) {
            if (!aliases.isArray() || aliases.size() > ALIAS_MAX) throw invalid("검색 별칭은 문자열 배열이고 " + ALIAS_MAX + "개까지입니다.");
            for (JsonNode a : aliases) {
                if (!a.isString() || a.asString().isBlank() || a.asString().strip().length() > ALIAS_LEN)
                    throw invalid("검색 별칭은 1~" + ALIAS_LEN + "자 글자입니다.");
                if (!mine.add(norm(a.asString()))) throw new BusinessException(ErrorCode.COLOR_NAME_DUPLICATE, "이름·별칭 안에 같은 값이 있습니다: " + a.asString());
            }
        }
        for (Map<String, Object> o : mapper.colorNames()) {
            if (selfId != null && selfId.equals(id(o, "COLOR_ID"))) continue;
            Set<String> theirs = new HashSet<>();
            theirs.add(norm(str(o, "COLOR_NM")));
            JsonNode ta = MasterRows.tree(o.get("COLOR_SEARCH_ALIAS_JSON"));
            if (ta != null) for (JsonNode a : ta) theirs.add(norm(a.asString()));
            for (String m : mine)
                if (theirs.contains(m))
                    throw new BusinessException(ErrorCode.COLOR_NAME_DUPLICATE, "다른 컬러(" + str(o, "COLOR_CD") + ")의 이름·별칭과 겹칩니다: " + m,
                            Map.of("duplicateColorCd", str(o, "COLOR_CD")));
        }
    }

    private static String norm(String s) {
        return s == null ? null : s.strip().toLowerCase(Locale.ROOT);
    }

    // ================================================================ 공통

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private Map<String, Object> mustFind(String table, String idCol, long id) {
        Map<String, Object> r = mapper.findRow(table, idCol, id);
        if (r == null) throw new BusinessException(ErrorCode.MASTER_NOT_FOUND, "없는 행입니다: " + table + " " + id);
        return r;
    }

    private Map<String, Object> lock(String table, String idCol, long id) {
        Map<String, Object> r = mapper.lockRow(table, idCol, id);
        if (r == null) throw new BusinessException(ErrorCode.MASTER_NOT_FOUND, "없는 행입니다: " + table + " " + id);
        return r;
    }

    /** 화면에서 본 수정 일시와 같아야 한다 (IM-483 A). 새 행은 비어 있으므로 null로 보낸다 */
    private static void expect(Map<String, Object> r, Map<String, Object> body) {
        if (!body.containsKey("expectUpdatedAt")) throw invalid("화면에서 본 수정 일시(expectUpdatedAt, 새 행이면 null)가 필요합니다.");
        Object e = body.get("expectUpdatedAt");
        LocalDateTime expected = e == null ? null : LocalDateTime.parse(e.toString());
        if (!Objects.equals(at(r, "UPDATED_AT"), expected))
            throw new BusinessException(ErrorCode.MASTER_CHANGED, "다른 관리자가 먼저 바꿨습니다. 다시 불러오세요.");
    }

    /** 지금 값과 같은 칸은 뺀다 */
    private static LinkedHashMap<String, Object> changed(Map<String, Object> r, LinkedHashMap<String, Object> sets) {
        LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        sets.forEach((k, v) -> { if (!same(r.get(k), v)) out.put(k, v); });
        return out;
    }

    private long insert(String table, LinkedHashMap<String, Object> values) {
        MasterInsertRow row = new MasterInsertRow();
        row.table = table;
        row.values = values;
        mapper.insertRow(row);
        return row.id;
    }

    /** UPDATE 한 문장 + 데이터 변경 로그 (SY-69 A) */
    private void apply(String table, String idCol, long id, Map<String, Object> before, LinkedHashMap<String, Object> sets, String reasonDesc,
                       LocalDateTime now) {
        if (sets.isEmpty()) return;
        mapper.updateRow(table, idCol, id, sets, new Audited() {});
        Map<String, Object[]> diff = new LinkedHashMap<>();
        sets.forEach((k, v) -> {
            if (DataChangeLog.isTarget(table, k) && !same(before.get(k), v)) diff.put(k, new Object[]{MasterRows.norm(before.get(k)), MasterRows.norm(v)});
        });
        if (!diff.isEmpty()) changes.record(table, id, diff, "SCREEN", null, reasonDesc, now);
    }

    private static LinkedHashMap<String, Object> reopen(String reasonCol, String reasonCnCol, String successorCol, LocalDateTime now) {
        LinkedHashMap<String, Object> sets = new LinkedHashMap<>();
        sets.put("USE_YN", "Y");
        sets.put(reasonCol, null);
        sets.put(reasonCnCol, null);
        sets.put(successorCol, null);
        sets.put("USE_STATUS_CHANGED_AT", now);
        return sets;
    }

    private void notReserved(String typeCd, String val) {
        if (val != null && mapper.countReserved(typeCd, val) > 0)
            throw state("재사용 금지 값입니다: " + val + " (선행 4, SY-14 A)");
    }

    private static String reasonText(Map<String, Object> body, String reasonCd) {
        String cn = text(body, "stopReasonCn");
        if ("OTHER".equals(reasonCd) && cn == null) throw invalid("기타 사유는 상세 내용이 필요합니다.");
        return cn;
    }

    private static void required(Map<String, Object> v, String... cols) {
        for (String c : cols) if (v.get(c) == null) throw invalid("필수 칸이 비어 있습니다: " + MasterRows.camel(c));
    }

    private static String text(Map<String, Object> body, String key) {
        Object v = body.get(key);
        return v == null || v.toString().isBlank() ? null : v.toString().strip();
    }

    private static Long longValue(Map<String, Object> body, String key) {
        return (Long) MasterRows.convert(key, body.get(key), Kind.ID);
    }

    private static BusinessException invalid(String msg) {
        return new BusinessException(ErrorCode.INVALID_REQUEST, msg);
    }

    private static BusinessException state(String msg) {
        return new BusinessException(ErrorCode.MASTER_STATE_CONFLICT, msg);
    }

    private static Map<String, Field> merge(Map<String, Field> a, Map<String, Field> b) {
        Map<String, Field> m = new LinkedHashMap<>(a);
        m.putAll(b);
        return m;
    }

    private static Map<String, Field> without(Map<String, Field> a, String key) {
        Map<String, Field> m = new HashMap<>(a);
        m.remove(key);
        return m;
    }
}
