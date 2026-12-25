package com.shop.product.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.history.StatusHistRow;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.domain.StyleAdminRows;
import com.shop.product.domain.StyleAdminRows.State;
import com.shop.product.mapper.StyleAdminMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 관리자 스타일 등록·검수 (구현 결정 IM-177 A~IM-188 A, 상품 정책명세 "등록·검수와 상태"·"판매 기간과 공개").
 * <ul>
 *   <li>범위 (IM-177 A): 스타일 생성(품번 발급), 기본 정보·상세 콘텐츠·판매 조건 수정, 단계 전이, 검수 요청·승인·반려, 컬러·SKU 추가·수정,
 *       나중 컬러 승인·반려, 컬러·SKU 노출 전환. 판매 중 수정 검수(PENDING_REVISION_JSON)·미디어·세트 구성·판매 중지·단종·출시 전 취소·삭제는 뒤로.</li>
 *   <li>고칠 수 있는 때: 스타일은 검수 상태가 작성 중·반려일 때만. 승인 뒤 표시 정보 변경은 수정 검수라 지금은 409. 나중에 더한 컬러와 그 SKU는
 *       컬러 승인 전까지 고칠 수 있다. 그 밖에는 노출 여부·정렬 순서(SKU는 비어 있던 바코드 배정도)만 바꿀 수 있다.</li>
 *   <li>상태 전이마다 SYS_STATUS_HIST 1행 (M-5 C, IM-178 A). 데이터 변경 로그는 남은 일 (IM-179 A).</li>
 *   <li>잠금: 컬러·SKU를 다루는 처리는 DisplayPublisher.lock(SKU → 스타일 → 컬러), 스타일만 고치는 처리는 스타일 행만 잠근다.</li>
 * </ul>
 * 권한·브랜드 범위 검사는 컨트롤러가 한다 (IM-180 A).
 */
@Service
public class StyleAdminService {

    static final List<String> STAGES = List.of("PLANNING", "PRODUCTION", "SALES_REGISTRATION");
    static final Set<String> EDITABLE_STATUS = Set.of("DRAFT", "REJECTED");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final StyleAdminMapper mapper;
    private final DisplayPublisher publisher;
    private final ProductDisplayService display;
    private final StatusHistory history;
    private final ProductChangeLog changes;
    private final Clock clock;

    /** 사이즈 값은 사이즈 체계 공통코드 그룹(TOP_SIZE 등)에서 고를 수 있는 값 (상품 결정 3 B, 구현 IM-186 A·IM-566 A) */
    private final com.shop.common.code.CodeCache codes;
    private final com.shop.inventory.service.StockRowService stockRows;

    public StyleAdminService(StyleAdminMapper mapper, DisplayPublisher publisher, ProductDisplayService display, StatusHistory history, Clock clock,
                             ProductChangeLog changes, com.shop.common.code.CodeCache codes,
                             com.shop.inventory.service.StockRowService stockRows) {
        this.stockRows = stockRows;
        this.codes = codes;
        this.changes = changes;
        this.mapper = mapper;
        this.publisher = publisher;
        this.display = display;
        this.history = history;
        this.clock = clock;
    }

    // ================================================================ 입력·결과

    /** 기본 정보 (생성·수정 공용). NULL이면 기본값: 운영 SEASONAL, 구성 SINGLE·1벌, 과세 TAXABLE, 채널 노출 Y */
    public record Basic(String styleNm, Long categoryId, String targetGenderCd, String styleOperationTypeCd, String styleCompositionTypeCd,
                        Integer pieceQty, String taxationTypeCd, Long responsibleMdAdminUserId, LocalDateTime saleStartAt, LocalDateTime saleEndAt,
                        LocalDateTime displayStartAt, String pcExposureYn, String mobileWebExposureYn, String appExposureYn) {}

    public record Created(long styleId, String styleNo, long rowVer) {}

    public record Saved(long id, long rowVer) {}

    /** 상세 콘텐츠. JSON 칸은 JSON 문자열 그대로 (컨트롤러가 만든다) */
    public record ContentInput(long rowVer, String manufacturerNm, String importerNm, String manufacturingCountryJson,
                               String earliestStockManufacturedYm, String itemNoticeJson, String careSymbolJson, String sizeMeasurementJson,
                               String certificationTypeCd, String certificationNo, LocalDate certificationValidToDt, String fitCd, String styleMoodCd,
                               String secondaryStyleMoodCd, String thicknessCd, String stretchCd, String sheernessCd, String liningCd,
                               String springFallWearingYn, String summerWearingYn, String winterWearingYn, String detailAttributeJson,
                               String summaryDesc, String designerNoteCn, String stylingTipCn, String tagJson, String metaTitleNm, String metaDesc) {}

    public record SaleDetailInput(long rowVer, String purchaseTargetCd, String minPurchaseGradeCd, Integer perOrderLimitQty,
                                  Integer dailyLimitQty, Integer perMemberTotalLimitQty, String couponExcludedYn, String pointUseExcludedYn,
                                  String pointEarnExcludedYn, String employeeDiscountExcludedYn, String gradeDiscountExcludedYn,
                                  String consumerWithdrawalRestrictionCd, String consumerWithdrawalRestrictionNoticeCn, String deliveryTypeCd,
                                  String bundleDeliveryYn, String boxSizeCd) {}

    /** 컬러 추가·수정. colorId는 추가 때만, rowVer는 수정 때만 */
    public record ColorInput(Long colorId, Long rowVer, String colorDisplayNm, String displayYn, Integer sortSn, LocalDateTime saleStartAt,
                             LocalDateTime saleEndAt, LocalDateTime displayStartAt, LocalDateTime displayEndAt, String colorSwatchHexVal,
                             String preorderYn, LocalDateTime preorderStartAt, LocalDateTime preorderEndAt, LocalDate shipmentExpectedStartDt,
                             LocalDate shipmentExpectedEndDt, Integer fittingModelHeightCmVal, Integer fittingModelWeightKgVal, String fittingSizeCd) {}

    /** SKU 추가·수정. sizeCd는 추가 때만, rowVer는 수정 때만. SKU 코드는 서버가 만든다 (IM-185 A) */
    public record SkuInput(String sizeCd, Long rowVer, String barcodeNo, String displayYn, Integer sortSn, LocalDateTime saleStartAt,
                           LocalDateTime saleEndAt, LocalDate shipmentExpectedStartDt, LocalDate shipmentExpectedEndDt, Integer perOrderLimitQty,
                           String sizeNoticeCn, String sizeMeasurementOverrideJson, String boxSizeCd, String advertisingFeedItemNo) {}

    private static final int SIZE_NOTICE_MAX = 167;

    public record Decided(long id, String statusCd, boolean published, int displayHistRows) {}

    // ================================================================ 생성 (품번 발급, IM-181 A)

    @Transactional
    public Created create(long adminId, long brandId, long seasonId, Basic in) {
        return create(adminId, brandId, seasonId, in, null);
    }

    /** originalStyleNo: 시즌을 넘겨 다시 내는 상품이면 맨 처음 상품의 품번, 아니면 null (IM-837 A) */
    @Transactional
    public Created create(long adminId, long brandId, long seasonId, Basic in, String originalStyleNo) {
        requireAdmin();
        Long original = originalStyle(null, brandId, originalStyleNo);
        Basic b = withDefaults(in);
        requireBasic(b);
        LocalDateTime now = LocalDateTime.now(clock);
        Map<String, Object> season = mapper.lockSeason(seasonId);
        if (season == null || !"Y".equals(season.get("USE_YN"))) throw invalid("사용 중인 시즌이 아닙니다: " + seasonId);
        LocalDate until = date(season.get("STYLE_NO_ISSUE_UNTIL_DT"));
        if (until != null && now.toLocalDate().isAfter(until))
            throw new BusinessException(ErrorCode.STYLE_NO_ISSUE_CLOSED, "시즌 신규 품번 발급이 " + until + "에 마감되었습니다.");
        Map<String, Object> brand = mapper.shareBrand(brandId);
        if (brand == null || !"Y".equals(brand.get("USE_YN"))) throw invalid("사용 중인 브랜드가 아닙니다: " + brandId);
        Map<String, Object> cat = smallCategory(b.categoryId());
        String itemCd = (String) cat.get("STYLE_NO_ITEM_CD");
        if (itemCd == null) throw invalid("중분류에 품번 약어가 없습니다: " + b.categoryId());
        String prefix = brand.get("BRAND_CD") + "" + season.get("SEASON_CD") + itemCd;
        Integer max = mapper.maxSerial(prefix, prefix.length());
        int serial = (max == null ? 0 : max) + 1;
        if (serial > 999) throw new BusinessException(ErrorCode.STYLE_NO_EXHAUSTED, "품번 일련번호가 999를 넘었습니다: " + prefix);

        StyleAdminRows.Style s = row(b);
        s.styleNo = prefix + String.format("%03d", serial);
        s.brandId = brandId;
        s.seasonId = seasonId;
        s.originalStyleId = original;
        mapper.insertStyle(s);
        StyleAdminRows.Child c = new StyleAdminRows.Child();
        c.styleId = s.styleId;
        mapper.insertContent(c);
        StyleAdminRows.Child d = new StyleAdminRows.Child();
        d.styleId = s.styleId;
        d.boxSizeCd = (String) cat.get("DEFAULT_BOX_SIZE_CD");   // 소분류 기본 박스 규격 복사 (PC-220 A)
        mapper.insertSaleDetail(d);
        return new Created(s.styleId, s.styleNo, 0);
    }

    // ================================================================ 스타일 수정 (작성 중·반려일 때만)

    @Transactional
    public Saved updateBasic(long adminId, long styleId, long rowVer, Basic in) {
        requireAdmin();
        Basic b = withDefaults(in);
        requireBasic(b);
        // 끝에서 현재고의 구성 유형을 맞추며 SKU 행을 읽어 잠그므로 다른 처리처럼 SKU → 스타일 순으로 먼저 잠근다.
        // 스타일만 먼저 잠그면 검수 요청·승인·공개 배치와 교착한다 (StyleAdminTest 동시성 ②에서 찾음)
        lock(styleId);
        State st = mapper.findState(styleId);
        if (approvedEditable(st)) {
            // 승인 뒤: 판매 기간·공개 시작·채널 노출·담당 MD만 바로 고친다. 상품명은 수정 검수, 분류·구성·과세는 고칠 수 없다 (IM-191 A)
            Map<String, Object> cur = mapper.findStyle(styleId);
            List<String> fixed = new ArrayList<>();
            if (!Objects.equals(b.styleNm().trim(), cur.get("STYLE_NM"))) fixed.add("STYLE_NM (수정 검수로)");
            if (!Objects.equals(b.categoryId(), id(cur.get("CATEGORY_ID")))) fixed.add("CATEGORY_ID");
            if (!Objects.equals(b.targetGenderCd(), cur.get("TARGET_GENDER_CD"))) fixed.add("TARGET_GENDER_CD");
            if (!Objects.equals(b.styleOperationTypeCd(), cur.get("STYLE_OPERATION_TYPE_CD"))) fixed.add("STYLE_OPERATION_TYPE_CD");
            if (!Objects.equals(b.styleCompositionTypeCd(), cur.get("STYLE_COMPOSITION_TYPE_CD"))) fixed.add("STYLE_COMPOSITION_TYPE_CD");
            if (!Objects.equals(norm(b.pieceQty()), norm(cur.get("PIECE_QTY")))) fixed.add("PIECE_QTY");
            if (!Objects.equals(b.taxationTypeCd(), cur.get("TAXATION_TYPE_CD"))) fixed.add("TAXATION_TYPE_CD");
            if (!fixed.isEmpty())
                throw new BusinessException(ErrorCode.STYLE_NOT_EDITABLE, "승인된 스타일은 판매 기간·공개·채널 노출·담당 MD만 바로 고칩니다: " + String.join(", ", fixed),
                        Map.of("columns", fixed));
        } else requireEditable(st);
        if (!Objects.equals(b.categoryId(), st.categoryId)) {
            Map<String, Object> cat = smallCategory(b.categoryId());
            if (!Objects.equals(cat.get("PARENT_CATEGORY_PATH_KEY_VAL"), st.parentCategoryPathKeyVal))
                throw invalid("소분류는 같은 중분류 안에서만 옮길 수 있습니다 (PC-22 A).");
        }
        Object beforeName = mapper.findStyle(styleId).get("STYLE_NM");
        StyleAdminRows.Style s = row(b);
        s.styleId = styleId;
        s.rowVer = rowVer;
        RowVersions.requireUpdated(mapper.updateStyleBasic(s), "PRD_STYLE", styleId);
        stockRows.syncComposition(styleId);   // 구성 유형이 바뀌었으면 현재고 값도 (재고 IC-325 A)
        changes.styleName(styleId, beforeName, s.styleNm);   // 데이터 변경 로그 (IM-274 A)
        return new Saved(styleId, rowVer + 1);
    }

    /** 다시 내는 상품을 맨 처음 상품에 잇거나(품번) 끊는다(null). 승인 전에만 바꾼다 (PC-21 B, IM-837 A) */
    @Transactional
    public Saved updateOriginal(long adminId, long styleId, long rowVer, String originalStyleNo) {
        requireAdmin();
        Long brandId = mapper.findBrandOfStyle(styleId);
        if (brandId == null) throw notFound("스타일", styleId);
        Long original = originalStyle(styleId, brandId, originalStyleNo);
        lock(styleId);
        requireEditable(mapper.findState(styleId));
        StyleAdminRows.Style s = new StyleAdminRows.Style();
        s.styleId = styleId;
        s.rowVer = rowVer;
        s.originalStyleId = original;
        RowVersions.requireUpdated(mapper.updateOriginalStyle(s), "PRD_STYLE", styleId);
        return new Saved(styleId, rowVer + 1);
    }

    /**
     * 맨 처음 상품을 찾아 검사한다: 같은 브랜드, 자기 자신 아님, 승인된 적이 있음, 그 상품이 다시 다른 상품을 가리키지 않음.
     * 원래 상품은 승인된 것만, 고치는 쪽은 승인 전인 것만 되므로 두 상품이 서로를 가리키는 경우는 생기지 않고, 승인된 상품은 이 칸을 바꾸거나 지울 수 없어 잠그지 않고 읽는다.
     */
    private Long originalStyle(Long styleId, long brandId, String originalStyleNo) {
        if (originalStyleNo == null || originalStyleNo.isBlank()) return null;
        Map<String, Object> o = mapper.findOriginalCandidate(originalStyleNo.trim());
        if (o == null) throw invalid("원래 상품을 찾을 수 없습니다: " + originalStyleNo);
        Long id = id(o.get("STYLE_ID"));
        if (id.equals(styleId)) throw invalid("자기 자신을 원래 상품으로 고를 수 없습니다.");
        if (id(o.get("BRAND_ID")) != brandId) throw invalid("원래 상품은 같은 브랜드여야 합니다: " + originalStyleNo);
        if (o.get("FIRST_REGISTRATION_APPROVED_AT") == null) throw invalid("아직 승인된 적이 없는 상품은 원래 상품으로 고를 수 없습니다: " + originalStyleNo);
        if (o.get("ORIGINAL_STYLE_NO") != null)
            throw invalid(originalStyleNo + "도 다시 낸 상품입니다. 맨 처음 상품 " + o.get("ORIGINAL_STYLE_NO") + "을(를) 고르세요.");
        return id;
    }

    @Transactional
    public Saved updateContent(long adminId, long styleId, ContentInput in) {
        requireAdmin();
        requireEditable(lockState(styleId));
        Map<String, Object> before = mapper.findContent(styleId);
        StyleAdminRows.Content c = new StyleAdminRows.Content();
        c.styleId = styleId;
        c.rowVer = in.rowVer();
        c.manufacturerNm = in.manufacturerNm();
        c.importerNm = in.importerNm();
        c.manufacturingCountryJson = in.manufacturingCountryJson();
        c.earliestStockManufacturedYm = in.earliestStockManufacturedYm();
        c.itemNoticeJson = in.itemNoticeJson();
        c.careSymbolJson = in.careSymbolJson();
        c.sizeMeasurementJson = in.sizeMeasurementJson();
        c.certificationTypeCd = in.certificationTypeCd();
        c.certificationNo = in.certificationNo();
        c.certificationValidToDt = in.certificationValidToDt();
        c.fitCd = in.fitCd();
        c.styleMoodCd = in.styleMoodCd();
        c.secondaryStyleMoodCd = in.secondaryStyleMoodCd();
        c.thicknessCd = in.thicknessCd();
        c.stretchCd = in.stretchCd();
        c.sheernessCd = in.sheernessCd();
        c.liningCd = in.liningCd();
        c.springFallWearingYn = yn(in.springFallWearingYn(), "N");
        c.summerWearingYn = yn(in.summerWearingYn(), "N");
        c.winterWearingYn = yn(in.winterWearingYn(), "N");
        c.detailAttributeJson = in.detailAttributeJson();
        c.summaryDesc = in.summaryDesc();
        c.designerNoteCn = in.designerNoteCn();
        c.stylingTipCn = in.stylingTipCn();
        c.tagJson = in.tagJson();
        c.metaTitleNm = in.metaTitleNm();
        c.metaDesc = in.metaDesc();
        RowVersions.requireUpdated(mapper.updateContent(c), "PRD_STYLE_CONTENT", styleId);
        changes.content(styleId, before, mapper.findContent(styleId));
        return new Saved(styleId, in.rowVer() + 1);
    }

    @Transactional
    public Saved updateSaleDetail(long adminId, long styleId, SaleDetailInput in) {
        requireAdmin();
        requireEditable(lockState(styleId));
        Map<String, Object> before = mapper.findSaleDetail(styleId);
        StyleAdminRows.SaleDetail d = new StyleAdminRows.SaleDetail();
        d.styleId = styleId;
        d.rowVer = in.rowVer();
        d.purchaseTargetCd = Objects.requireNonNullElse(in.purchaseTargetCd(), "ALL");
        d.minPurchaseGradeCd = in.minPurchaseGradeCd();
        d.perOrderLimitQty = in.perOrderLimitQty();
        d.dailyLimitQty = in.dailyLimitQty();
        d.perMemberTotalLimitQty = in.perMemberTotalLimitQty();
        d.couponExcludedYn = yn(in.couponExcludedYn(), "N");
        d.pointUseExcludedYn = yn(in.pointUseExcludedYn(), "N");
        d.pointEarnExcludedYn = yn(in.pointEarnExcludedYn(), "N");
        d.employeeDiscountExcludedYn = yn(in.employeeDiscountExcludedYn(), "N");
        d.gradeDiscountExcludedYn = yn(in.gradeDiscountExcludedYn(), "N");
        d.consumerWithdrawalRestrictionCd = Objects.requireNonNullElse(in.consumerWithdrawalRestrictionCd(), "NONE");
        d.consumerWithdrawalRestrictionNoticeCn = in.consumerWithdrawalRestrictionNoticeCn();
        d.deliveryTypeCd = Objects.requireNonNullElse(in.deliveryTypeCd(), "NORMAL");
        d.bundleDeliveryYn = yn(in.bundleDeliveryYn(), "Y");
        d.boxSizeCd = in.boxSizeCd();
        RowVersions.requireUpdated(mapper.updateSaleDetail(d), "PRD_STYLE_SALE_DETAIL", styleId);
        changes.saleDetail(styleId, before, mapper.findSaleDetail(styleId));
        return new Saved(styleId, in.rowVer() + 1);
    }

    /** 단계는 앞으로만 (기획 → 생산 → 판매 등록, PC-27 A). 출시 전 취소는 뒤로 (IM-177 A) */
    @Transactional
    public Saved changeStage(long adminId, long styleId, long rowVer, String toStage) {
        requireAdmin();
        State st = lockState(styleId);
        int from = STAGES.indexOf(st.styleStageCd), to = STAGES.indexOf(toStage);
        if (to < 0) throw invalid("단계는 PRODUCTION·SALES_REGISTRATION만 받습니다: " + toStage);
        if (from < 0 || to <= from) throw conflict("단계는 앞으로만 갑니다: " + st.styleStageCd + " → " + toStage);
        StyleAdminRows.Transition t = transition(styleId, st.styleStageCd, toStage, rowVer);
        RowVersions.requireUpdated(mapper.updateStage(t), "PRD_STYLE", styleId);
        history.record("PRD_STYLE", styleId, "STYLE_STAGE_CD", st.styleStageCd, toStage, null, t.at);
        return new Saved(styleId, rowVer + 1);
    }

    // ================================================================ 검수 (IM-182 A, IM-183 A)

    @Transactional
    public Saved requestInspection(long adminId, long styleId, long rowVer) {
        requireAdmin();
        DisplayPublisher.Locked l = lock(styleId);
        State st = mapper.findState(styleId);
        if (!"SALES_REGISTRATION".equals(st.styleStageCd)) throw conflict("판매 등록 단계에서만 검수를 요청할 수 있습니다: " + st.styleStageCd);
        if (!EDITABLE_STATUS.contains(st.registrationStatusCd)) throw conflict("작성 중·반려 상태에서만 검수를 요청할 수 있습니다: " + st.registrationStatusCd);
        List<String> missing = missing(st, null);
        if (!missing.isEmpty())
            throw new BusinessException(ErrorCode.STYLE_INSPECTION_INCOMPLETE, "검수에 필요한 항목이 빠졌습니다: " + String.join(", ", missing),
                    Map.of("missing", missing));
        StyleAdminRows.Transition t = transition(styleId, st.registrationStatusCd, "REVIEW_REQUESTED", rowVer);
        t.at = l.at;
        RowVersions.requireUpdated(mapper.updateRegistration(t), "PRD_STYLE", styleId);
        history.record("PRD_STYLE", styleId, "REGISTRATION_STATUS_CD", st.registrationStatusCd, "REVIEW_REQUESTED", null, l.at);
        return new Saved(styleId, rowVer + 1);
    }

    /**
     * 승인: 스타일 잠금 뒤 검수 요청 상태·필수 조건·최초 가격 반영을 다시 보고, 요청자와 승인자가 같으면 409 (IM-183 A).
     * 최초 승인 일시와 그때 있는 컬러의 최초 승인 일시를 같은 시각으로 쓰고(IM-184 A), 공개 조건이 되면 같은 트랜잭션에서 첫 공개를 쓴다.
     */
    @Transactional
    public Decided approve(long adminId, long styleId, String comment) {
        requireAdmin();
        DisplayPublisher.Locked l = lock(styleId);
        State st = mapper.findState(styleId);
        if (!"REVIEW_REQUESTED".equals(st.registrationStatusCd)) throw conflict("검수 요청 상태가 아닙니다: " + st.registrationStatusCd);
        StatusHistRow req = history.last("PRD_STYLE", styleId, "REGISTRATION_STATUS_CD", "REVIEW_REQUESTED");
        if (req != null && sameAdmin(req.getCreatedByTypeCd(), req.getCreatedBy(), adminId))
            throw new BusinessException(ErrorCode.STYLE_SELF_APPROVAL, "검수를 요청한 관리자는 승인할 수 없습니다.");
        List<String> missing = missing(st, null);
        if (!missing.isEmpty())
            throw new BusinessException(ErrorCode.STYLE_APPROVAL_BLOCKED, "필수 항목이 맞지 않습니다: " + String.join(", ", missing), Map.of("missing", missing));
        if (st.firstRegistrationApprovedAt == null && (st.listPriceAmt == null || st.currentSalePriceAmt == null || st.lowestSalePriceAmt == null))
            throw new BusinessException(ErrorCode.STYLE_PRICE_NOT_READY, "최초 가격이 반영되어 있지 않습니다 (PC-75 A).");
        StyleAdminRows.Transition t = transition(styleId, "REVIEW_REQUESTED", "APPROVED", null);
        t.at = l.at;
        if (mapper.approveStyle(t) != 1) throw conflict("검수 요청 상태가 아닙니다.");
        if (st.firstRegistrationApprovedAt == null) {
            mapper.approveColorsOfStyle(t);
            l.style.firstRegistrationApprovedAt = l.at;
            l.colors.forEach(c -> { if (c.firstApprovedAt == null) c.firstApprovedAt = l.at; });
        }
        history.record("PRD_STYLE", styleId, "REGISTRATION_STATUS_CD", "REVIEW_REQUESTED", "APPROVED", blank(comment), l.at);
        DisplayPublisher.Published p = publisher.publish(l);
        return new Decided(styleId, "APPROVED", p.any(), p.histRows());
    }

    @Transactional
    public Decided reject(long adminId, long styleId, String reason) {
        requireAdmin();
        if (blank(reason) == null) throw invalid("반려 사유는 필수입니다.");
        mapper.lockStyleOnly(styleId);
        StyleAdminRows.Transition t = transition(styleId, "REVIEW_REQUESTED", "REJECTED", null);
        if (mapper.updateRegistration(t) != 1) {
            if (mapper.findBrandOfStyle(styleId) == null) throw notFound("스타일", styleId);
            throw conflict("검수 요청 상태가 아닙니다.");
        }
        history.record("PRD_STYLE", styleId, "REGISTRATION_STATUS_CD", "REVIEW_REQUESTED", "REJECTED", reason.trim(), t.at);
        return new Decided(styleId, "REJECTED", false, 0);
    }

    // ================================================================ 컬러

    @Transactional
    public Saved addColor(long adminId, long styleId, ColorInput in) {
        requireAdmin();
        State st = lockState(styleId);
        if ("PRE_LAUNCH_CANCELED".equals(st.styleStageCd) || "DISCONTINUED".equals(st.saleStatusCd)) throw conflict("출시 전 취소·단종 스타일에는 컬러를 더할 수 없습니다.");
        if (!EDITABLE_STATUS.contains(st.registrationStatusCd) && !"APPROVED".equals(st.registrationStatusCd))
            throw new BusinessException(ErrorCode.STYLE_NOT_EDITABLE, "검수 중에는 컬러를 더할 수 없습니다.");
        if (in.colorId() == null || blank(in.colorDisplayNm()) == null) throw invalid("컬러와 컬러 표시 이름은 필수입니다.");
        Map<String, Object> master = mapper.findColorMaster(in.colorId());
        if (master == null || !"Y".equals(master.get("USE_YN"))) throw invalid("사용 중인 표준 컬러가 아닙니다: " + in.colorId());
        LocalDateTime now = LocalDateTime.now(clock);
        StyleAdminRows.Color c = color(in);
        c.styleId = styleId;
        c.colorId = in.colorId();
        c.saleStatusChangedAt = now;
        requirePeriod(c.saleStartAt, c.saleEndAt, null, st.saleStartAt, st.saleEndAt, "상품");
        mapper.insertColor(c);
        StyleAdminRows.Transition a = new StyleAdminRows.Transition();
        mapper.markColorFirstUsed(in.colorId(), now, a);   // 첫 사용 일시는 한 번만 (PC-263 A)
        return new Saved(c.styleColorId, 0);
    }

    /** 고칠 수 있으면 전체, 아니면 노출 여부·정렬 순서만 (그 밖 칸이 다르면 409). 노출 전환은 공개 코어 (IM-187 A) */
    @Transactional
    public Saved updateColor(long adminId, long styleColorId, ColorInput in) {
        requireAdmin();
        Long styleId = mapper.findStyleOfColor(styleColorId);
        if (styleId == null) throw notFound("컬러", styleColorId);
        if (in.rowVer() == null) throw invalid("행 버전은 필수입니다.");
        lock(styleId);
        State st = mapper.findState(styleId);
        Map<String, Object> cur = mapper.findColorRow(styleColorId);
        long rv = in.rowVer();
        StyleAdminRows.Color c = color(in);
        c.styleColorId = styleColorId;
        c.rowVer = rv;
        if (colorEditable(st, cur)) {
            if (blank(in.colorDisplayNm()) == null) throw invalid("컬러 표시 이름은 필수입니다.");
            requirePeriod(c.saleStartAt, c.saleEndAt, cur, st.saleStartAt, st.saleEndAt, "상품");
            RowVersions.requireUpdated(mapper.updateColor(c), "PRD_STYLE_COLOR", styleColorId);
            rv++;
        } else {
            requireSame(cur, Map.ofEntries(
                    Map.entry("COLOR_DISPLAY_NM", opt(c.colorDisplayNm)), Map.entry("SALE_START_AT", opt(c.saleStartAt)),
                    Map.entry("SALE_END_AT", opt(c.saleEndAt)), Map.entry("DISPLAY_START_AT", opt(c.displayStartAt)),
                    Map.entry("DISPLAY_END_AT", opt(c.displayEndAt)), Map.entry("COLOR_SWATCH_HEX_VAL", opt(c.colorSwatchHexVal)),
                    Map.entry("PREORDER_YN", opt(c.preorderYn)), Map.entry("PREORDER_START_AT", opt(c.preorderStartAt)),
                    Map.entry("PREORDER_END_AT", opt(c.preorderEndAt)), Map.entry("SHIPMENT_EXPECTED_START_DT", opt(c.shipmentExpectedStartDt)),
                    Map.entry("SHIPMENT_EXPECTED_END_DT", opt(c.shipmentExpectedEndDt)),
                    Map.entry("FITTING_MODEL_HEIGHT_CM_VAL", opt(c.fittingModelHeightCmVal)),
                    Map.entry("FITTING_MODEL_WEIGHT_KG_VAL", opt(c.fittingModelWeightKgVal)), Map.entry("FITTING_SIZE_CD", opt(c.fittingSizeCd))));
            if (!Objects.equals(norm(cur.get("SORT_SN")), norm(c.sortSn))) {
                RowVersions.requireUpdated(mapper.updateColorOperational(c), "PRD_STYLE_COLOR", styleColorId);
                rv++;
            }
        }
        if (!c.displayYn.equals(cur.get("DISPLAY_YN"))) {
            display.setColorDisplay(styleColorId, "Y".equals(c.displayYn), rv);
            rv++;
        }
        return new Saved(styleColorId, rv);
    }

    /** 스타일 최초 승인 뒤에 더한 컬러의 승인 (PC-135 A, IM-184 A). 컬러를 더한 관리자는 승인할 수 없다 */
    @Transactional
    public Decided approveColor(long adminId, long styleColorId, String comment) {
        requireAdmin();
        Long styleId = mapper.findStyleOfColor(styleColorId);
        if (styleId == null) throw notFound("컬러", styleColorId);
        DisplayPublisher.Locked l = lock(styleId);
        State st = mapper.findState(styleId);
        Map<String, Object> cur = mapper.findColorRow(styleColorId);
        if (st.firstRegistrationApprovedAt == null) throw conflict("스타일 최초 승인 전 컬러는 스타일 승인 때 함께 승인합니다.");
        if (cur.get("FIRST_APPROVED_AT") != null) throw conflict("이미 승인된 컬러입니다.");
        if (sameAdmin(cur.get("CREATED_BY_TYPE_CD"), cur.get("CREATED_BY"), adminId))
            throw new BusinessException(ErrorCode.STYLE_SELF_APPROVAL, "컬러를 더한 관리자는 승인할 수 없습니다.");
        List<String> missing = missing(st, styleColorId);
        if (!missing.isEmpty())
            throw new BusinessException(ErrorCode.STYLE_APPROVAL_BLOCKED, "필수 항목이 맞지 않습니다: " + String.join(", ", missing), Map.of("missing", missing));
        StyleAdminRows.Transition a = new StyleAdminRows.Transition();
        if (mapper.approveColor(styleColorId, l.at, a) != 1) throw conflict("이미 승인된 컬러입니다.");
        l.color(styleColorId).firstApprovedAt = l.at;
        history.record("PRD_STYLE_COLOR", styleColorId, "FIRST_APPROVED_AT", null, "APPROVED", blank(comment), l.at);
        DisplayPublisher.Published p = l.style.firstDisplayedAt == null ? new DisplayPublisher.Published(false, List.of(), List.of(), 0) : publisher.publish(l);
        return new Decided(styleColorId, "APPROVED", p.any(), p.histRows());
    }

    @Transactional
    public Decided rejectColor(long adminId, long styleColorId, String reason) {
        requireAdmin();
        if (blank(reason) == null) throw invalid("반려 사유는 필수입니다.");
        Long styleId = mapper.findStyleOfColor(styleColorId);
        if (styleId == null) throw notFound("컬러", styleColorId);
        State st = lockState(styleId);
        Map<String, Object> cur = mapper.findColorRow(styleColorId);
        if (st.firstRegistrationApprovedAt == null) throw conflict("스타일 최초 승인 전 컬러는 스타일 검수로 반려합니다.");
        if (cur.get("FIRST_APPROVED_AT") != null) throw conflict("이미 승인된 컬러입니다.");
        history.record("PRD_STYLE_COLOR", styleColorId, "FIRST_APPROVED_AT", null, "REJECTED", reason.trim(), LocalDateTime.now(clock));
        return new Decided(styleColorId, "REJECTED", false, 0);
    }

    // ================================================================ SKU (IM-185 A, IM-186 A)

    @Transactional
    public Saved addSku(long adminId, long styleColorId, SkuInput in) {
        requireAdmin();
        Long styleId = mapper.findStyleOfColor(styleColorId);
        if (styleId == null) throw notFound("컬러", styleColorId);
        lock(styleId);
        State st = mapper.findState(styleId);
        Map<String, Object> color = mapper.findColorRow(styleColorId);
        if (!colorEditable(st, color)) throw new BusinessException(ErrorCode.STYLE_NOT_EDITABLE, "검수 중·승인된 컬러에는 SKU를 더할 수 없습니다.");
        if (in.sizeCd() == null || !codes.selectable(st.sizeSystemCd, in.sizeCd()))
            throw invalid("관리 분류의 사이즈 체계(" + st.sizeSystemCd + ")에 없는 사이즈입니다: " + in.sizeCd());
        LocalDateTime now = LocalDateTime.now(clock);
        StyleAdminRows.Sku k = sku(in);
        k.styleColorId = styleColorId;
        k.sizeCd = in.sizeCd();
        k.skuNo = st.styleNo + "-" + color.get("COLOR_CD") + "-" + in.sizeCd();
        k.saleStatusChangedAt = now;
        if (k.barcodeNo != null) k.barcodeAssignedAt = now;
        requirePeriod(k.saleStartAt, k.saleEndAt, null, periodStart(st, color), periodEnd(st, color), "상품과 컬러");
        mapper.insertSku(k);
        stockRows.createForSku(k.skuId);   // 창고마다 수량 0인 현재고 행 (재고 2-2 A, 구현 IM-620 A)
        return new Saved(k.skuId, 0);
    }

    @Transactional
    public Saved updateSku(long adminId, long skuId, SkuInput in) {
        requireAdmin();
        Long styleId = mapper.findStyleOfSku(skuId);
        if (styleId == null) throw notFound("SKU", skuId);
        if (in.rowVer() == null) throw invalid("행 버전은 필수입니다.");
        lock(styleId);
        State st = mapper.findState(styleId);
        Map<String, Object> cur = mapper.findSkuRow(skuId);
        Map<String, Object> color = mapper.findColorRow(((Number) cur.get("STYLE_COLOR_ID")).longValue());
        LocalDateTime now = LocalDateTime.now(clock);
        long rv = in.rowVer();
        StyleAdminRows.Sku k = sku(in);
        k.skuId = skuId;
        k.rowVer = rv;
        boolean barcodeChanged = !Objects.equals(cur.get("BARCODE_NO"), k.barcodeNo);
        k.barcodeAssignedAt = barcodeChanged ? (k.barcodeNo == null ? null : now) : (LocalDateTime) norm(cur.get("BARCODE_ASSIGNED_AT"));
        if (colorEditable(st, color)) {
            requirePeriod(k.saleStartAt, k.saleEndAt, cur, periodStart(st, color), periodEnd(st, color), "상품과 컬러");
            RowVersions.requireUpdated(mapper.updateSku(k), "PRD_SKU", skuId);
            changes.sku(skuId, cur, k.sizeNoticeCn, k.sizeMeasurementOverrideJson);
            rv++;
        } else {
            if (barcodeChanged && cur.get("BARCODE_NO") != null) throw new BusinessException(ErrorCode.STYLE_NOT_EDITABLE, "배정된 바코드는 바꿀 수 없습니다.");
            requireSame(cur, Map.ofEntries(
                    Map.entry("SALE_START_AT", opt(k.saleStartAt)), Map.entry("SALE_END_AT", opt(k.saleEndAt)),
                    Map.entry("SHIPMENT_EXPECTED_START_DT", opt(k.shipmentExpectedStartDt)), Map.entry("SHIPMENT_EXPECTED_END_DT", opt(k.shipmentExpectedEndDt)),
                    Map.entry("PER_ORDER_LIMIT_QTY", opt(k.perOrderLimitQty)), Map.entry("SIZE_NOTICE_CN", opt(k.sizeNoticeCn)),
                    Map.entry("SIZE_MEASUREMENT_OVERRIDE_JSON", opt(jsonNorm(k.sizeMeasurementOverrideJson))), Map.entry("BOX_SIZE_CD", opt(k.boxSizeCd)),
                    Map.entry("ADVERTISING_FEED_ITEM_NO", opt(k.advertisingFeedItemNo))));
            if (barcodeChanged || !Objects.equals(norm(cur.get("SORT_SN")), norm(k.sortSn))) {
                RowVersions.requireUpdated(mapper.updateSkuOperational(k), "PRD_SKU", skuId);
                rv++;
            }
        }
        if (!k.displayYn.equals(cur.get("DISPLAY_YN"))) {
            display.setSkuDisplay(skuId, "Y".equals(k.displayYn), rv);
            rv++;
        }
        return new Saved(skuId, rv);
    }

    /**
     * 승인된(이미 파는) SKU의 사이즈 안내 문구만 바로 고친다 (사이즈수정 A). 실측, 고시, 소재, 제조국처럼 다른 칸은 이 길로 고칠 수 없다.
     * 바꾸기 전과 뒤의 문구, 고친 관리자, 시각은 데이터 변경 기록에 남는다
     * @param sizeNotice 비우면 문구를 없앤다
     */
    @Transactional
    public Saved updateSizeNotice(long skuId, long seenRowVer, String sizeNotice) {
        requireAdmin();
        Long styleId = mapper.findStyleOfSku(skuId);
        if (styleId == null) throw notFound("SKU", skuId);
        String notice = blank(sizeNotice == null ? null : sizeNotice.strip());
        if (notice != null && notice.length() > SIZE_NOTICE_MAX) throw invalid("사이즈 안내는 " + SIZE_NOTICE_MAX + "자까지입니다.");
        lock(styleId);
        Map<String, Object> cur = mapper.findSkuRow(skuId);
        Map<String, Object> color = mapper.findColorRow(((Number) cur.get("STYLE_COLOR_ID")).longValue());
        if (color.get("FIRST_APPROVED_AT") == null) throw new BusinessException(ErrorCode.STYLE_NOT_EDITABLE, "아직 승인되지 않은 컬러입니다. SKU 편집에서 고치세요.");
        RowVersions.requireUpdated(((Number) cur.get("ROW_VER")).longValue() == seenRowVer ? 1 : 0, "PRD_SKU", skuId);
        if (Objects.equals(cur.get("SIZE_NOTICE_CN"), notice)) return new Saved(skuId, seenRowVer);
        StyleAdminRows.Sku k = new StyleAdminRows.Sku();
        k.skuId = skuId;
        k.rowVer = seenRowVer;
        k.sizeNoticeCn = notice;
        RowVersions.requireUpdated(mapper.updateSkuSizeNotice(k), "PRD_SKU", skuId);
        changes.sku(skuId, cur, notice, cur.get("SIZE_MEASUREMENT_OVERRIDE_JSON"));
        return new Saved(skuId, seenRowVer + 1);
    }

    // ================================================================ 조회

    /** 목록 조건 (관리자 07, IM-595 A) */
    public record Search(Long brandId, Long seasonId, String stage, String status, String saleStatus, Long mdAdminId, String keyword) {}

    public record Page(int page, int size, long totalCnt, List<Map<String, Object>> items) {}

    /** 고를 값 (IM-596 A). codes: 공통코드 그룹 → [코드, 이름, ATTR1] 목록, columns: "테이블.컬럼" → 그룹 */
    public record Options(List<Map<String, Object>> brands, List<Map<String, Object>> seasons, List<Map<String, Object>> categories,
                          List<Map<String, Object>> colors, List<Map<String, Object>> mds, Map<String, String> columns,
                          Map<String, List<List<String>>> codes) {}

    static final int PAGE_SIZE_DEFAULT = 50, PAGE_SIZE_MAX = 200;

    /** 담당 브랜드 범위 안만 (상위 브랜드면 라인 포함, AD-13 A·AD-44 B). 브랜드 조건에 상위 브랜드를 주면 라인도 */
    public Page list(long adminUserId, Search s, Integer page, Integer size) {
        int sz = size == null ? PAGE_SIZE_DEFAULT : Math.max(1, Math.min(size, PAGE_SIZE_MAX));
        int pg = page == null ? 1 : Math.max(1, page);
        StyleAdminRows.ListFilter f = new StyleAdminRows.ListFilter();
        f.adminUserId = adminUserId;
        f.now = LocalDateTime.now(clock);
        f.brandId = s.brandId();
        f.seasonId = s.seasonId();
        f.stage = blank(s.stage());
        f.status = blank(s.status());
        f.saleStatus = blank(s.saleStatus());
        f.mdAdminId = s.mdAdminId();
        f.keyword = blank(s.keyword());
        long total = mapper.countStyles(f);
        List<Map<String, Object>> items = total == 0 ? List.of() : mapper.listStyles(f, (pg - 1) * sz, sz);
        return new Page(pg, sz, total, items);
    }

    /** 화면이 고를 값 (IM-596 A): 사이즈는 관리 분류가 쓰는 사이즈 체계 그룹 모두, 그 밖은 상품 컬럼에 연결된 그룹과 세탁 기호·측정 부위·회원 등급 */
    public Options options(long adminUserId) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Map<String, Object>> categories = mapper.findCategoryOptions();
        Map<String, String> columns = new LinkedHashMap<>();
        for (Map<String, Object> r : mapper.findCodeColumns()) columns.put((String) r.get("COL"), (String) r.get("CODE_GROUP_CD"));
        Set<String> groups = new LinkedHashSet<>(columns.values());
        groups.addAll(List.of("CARE_SYMBOL", "MEASUREMENT_PART", "ITEM_NOTICE_GROUP", "SIZE_SYSTEM", "MEMBER_GRADE", "SALE_SUSPENSION_REASON"));   // 판매 중지 사유는 컬럼이 아닌 상태 이력 사유 (관리자 08)
        for (Map<String, Object> c : categories) if (c.get("SIZE_SYSTEM_CD") != null) groups.add((String) c.get("SIZE_SYSTEM_CD"));
        Map<String, List<List<String>>> out = new LinkedHashMap<>();
        for (String g : groups) {
            List<List<String>> vals = new ArrayList<>();
            for (com.shop.common.code.CodeRows.Value v : codes.values(g).values())
                if ("Y".equals(v.useYn)) vals.add(Arrays.asList(v.codeCd, v.codeNm, v.attr1Val));
            out.put(g, vals);
        }
        return new Options(mapper.findBrandOptions(adminUserId, now), mapper.findSeasonOptions(), categories, mapper.findColorOptions(),
                mapper.findMdOptions(now), columns, out);
    }

    public Map<String, Object> detail(long styleId) {
        Map<String, Object> s = mapper.findStyle(styleId);
        if (s == null) throw notFound("스타일", styleId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("style", s);
        out.put("content", mapper.findContent(styleId));
        out.put("saleDetail", mapper.findSaleDetail(styleId));
        List<Map<String, Object>> skus = mapper.findSkus(styleId);
        List<Map<String, Object>> colors = new ArrayList<>();
        for (Map<String, Object> c : mapper.findColors(styleId)) {
            Map<String, Object> m = new LinkedHashMap<>(c);
            m.put("SKUS", skus.stream().filter(k -> Objects.equals(k.get("STYLE_COLOR_ID"), c.get("STYLE_COLOR_ID"))).toList());
            colors.add(m);
        }
        out.put("colors", colors);
        out.put("media", mapper.findMediaOfStyle(styleId));
        String rev = mapper.findPendingRevision(styleId);
        out.put("pendingRevision", rev == null ? null : tree(rev));   // 진행 중 수정안 (IM-200 A)
        out.put("history", mapper.findHistory(styleId));
        out.put("names", mapper.findStyleNames(styleId));
        out.put("generations", mapper.findGenerations(styleId));   // 맨 처음 상품과 다시 낸 상품들, 이은 것이 없으면 빈 목록 (IM-837 A)
        // 검수 전 빠진 항목 (IM-598 A): 검수 요청과 같은 검사. 최초 가격은 승인 때 따로 본다 (PC-75 A)
        State st = mapper.findState(styleId);
        out.put("missing", missing(st, null));
        out.put("priceReady", st.firstRegistrationApprovedAt != null
                || (st.listPriceAmt != null && st.currentSalePriceAmt != null && st.lowestSalePriceAmt != null));
        // 검수·수정 검수를 요청한 사람 (화면이 자기 승인을 막음, IM-183 A·IM-193 A, 수정 검수는 관리자 08)
        String waiting = st.registrationStatusCd;
        StatusHistRow req = "REVIEW_REQUESTED".equals(waiting) || "MODIFICATION_REQUESTED".equals(waiting)
                ? history.last("PRD_STYLE", styleId, "REGISTRATION_STATUS_CD", waiting) : null;
        Map<String, Object> by = null;
        if (req != null) {
            by = new LinkedHashMap<>();
            by.put("typeCd", req.getCreatedByTypeCd() == null ? null : req.getCreatedByTypeCd().name());
            by.put("id", req.getCreatedBy());
        }
        out.put("inspectionRequestedBy", by);   // 검수를 요청한 사람 (화면이 자기 승인 단추를 끈다, IM-183 A)
        return out;
    }

    public Long brandOfStyle(long styleId) {
        return mapper.findBrandOfStyle(styleId);
    }

    public Long brandOfColor(long styleColorId) {
        Long s = mapper.findStyleOfColor(styleColorId);
        return s == null ? null : mapper.findBrandOfStyle(s);
    }

    public Long brandOfSku(long skuId) {
        Long s = mapper.findStyleOfSku(skuId);
        return s == null ? null : mapper.findBrandOfStyle(s);
    }

    // ================================================================ 검수 필수 조건 (IM-182 A)

    /**
     * 빠진 항목 목록. styleColorId가 있으면 그 컬러만 본다(나중 컬러 승인).
     * 판매 시작 일시, 컬러 1개 이상과 컬러마다 SKU 1개 이상, 제조자·제조국·국외 제조면 수입자·고시 항목(L14 B), 소분류 필수 상세 속성 키(PC-219 A),
     * 단품이면 SKU 사이즈마다 실측(스타일 실측 또는 SKU 실측 예외). 소분류에 측정 부위가 없으면(가방·모자 등) 실측을 요구하지 않는다 (IM-618 A).
     */
    List<String> missing(State st, Long onlyColorId) {
        List<String> out = new ArrayList<>();
        List<Map<String, Object>> colors = mapper.findColorStates(st.styleId);
        List<Map<String, Object>> skus = mapper.findSkuStates(st.styleId);
        if (onlyColorId != null) {
            colors = colors.stream().filter(c -> onlyColorId.equals(id(c.get("STYLE_COLOR_ID")))).toList();
            skus = skus.stream().filter(k -> onlyColorId.equals(id(k.get("STYLE_COLOR_ID")))).toList();
        } else {
            if (st.saleStartAt == null) out.add("판매 시작 일시");
            if (colors.isEmpty()) out.add("컬러 1개 이상");
            if (blank(st.manufacturerNm) == null) out.add("제조자");
            JsonNode countries = tree(st.manufacturingCountryJson);
            if (countries == null || !countries.isArray() || countries.isEmpty()) out.add("제조국");
            else {
                boolean abroad = false;
                for (JsonNode n : countries) abroad |= !"KR".equals(n.asString());
                if (abroad && blank(st.importerNm) == null) out.add("수입자 (국외 제조)");
            }
            JsonNode notice = tree(st.itemNoticeJson);
            if (notice == null || !notice.isObject() || notice.isEmpty()) out.add("고시 항목");
            JsonNode required = tree(st.requiredDetailAttributeJson), attrs = tree(st.detailAttributeJson);
            if (required != null && required.isArray())
                for (JsonNode key : required)
                    if (attrs == null || !attrs.has(key.asString())) out.add("필수 상세 속성 " + key.asString());
        }
        for (Map<String, Object> c : colors)
            if (((Number) c.get("SKU_CNT")).intValue() == 0) out.add("컬러 " + c.get("STYLE_COLOR_ID") + " SKU 1개 이상");
        JsonNode parts = tree(st.sizeMeasurementPartJson);
        boolean measured = parts != null && parts.isArray() && !parts.isEmpty();
        if ("SINGLE".equals(st.styleCompositionTypeCd) && measured) {
            JsonNode measure = tree(st.sizeMeasurementJson);
            for (Map<String, Object> k : skus) {
                String size = (String) k.get("SIZE_CD");
                if ((measure == null || !measure.has(size)) && k.get("SIZE_MEASUREMENT_OVERRIDE_JSON") == null && !out.contains("실측 " + size))
                    out.add("실측 " + size);
            }
        }
        return out;
    }

    // ================================================================ 도우미

    private DisplayPublisher.Locked lock(long styleId) {
        DisplayPublisher.Locked l = publisher.lock(styleId);
        if (l == null) throw notFound("스타일", styleId);
        return l;
    }

    private State lockState(long styleId) {
        if (mapper.lockStyleOnly(styleId) == null) throw notFound("스타일", styleId);
        return mapper.findState(styleId);
    }

    private static void requireEditable(State st) {
        if ("PRE_LAUNCH_CANCELED".equals(st.styleStageCd) || !EDITABLE_STATUS.contains(st.registrationStatusCd))
            throw new BusinessException(ErrorCode.STYLE_NOT_EDITABLE,
                    "작성 중·반려 상태에서만 고칠 수 있습니다 (판매 중 수정 검수는 아직 없음): " + st.registrationStatusCd);
    }

    /** 최초 승인 뒤(승인·수정 검수 중): 기본 정보의 운영 칸만 바로 고친다 (IM-191 A) */
    private static boolean approvedEditable(State st) {
        return !"PRE_LAUNCH_CANCELED".equals(st.styleStageCd) && st.firstRegistrationApprovedAt != null
                && ("APPROVED".equals(st.registrationStatusCd) || "MODIFICATION_REQUESTED".equals(st.registrationStatusCd));
    }

    /** 컬러(와 그 SKU)를 고칠 수 있는가: 스타일을 고칠 수 있거나, 최초 승인 뒤 더한 아직 승인 전 컬러 (PC-135 A) */
    private static boolean colorEditable(State st, Map<String, Object> color) {
        if ("PRE_LAUNCH_CANCELED".equals(st.styleStageCd)) return false;
        if (EDITABLE_STATUS.contains(st.registrationStatusCd)) return true;
        return st.firstRegistrationApprovedAt != null && color.get("FIRST_APPROVED_AT") == null;
    }

    private Map<String, Object> smallCategory(Long categoryId) {
        Map<String, Object> cat = categoryId == null ? null : mapper.findCategory(categoryId);
        if (cat == null || ((Number) cat.get("CATEGORY_LEVEL_VAL")).intValue() != 3 || !"Y".equals(cat.get("USE_YN")))
            throw invalid("사용 중인 소분류가 아닙니다: " + categoryId);
        return cat;
    }

    private static Basic withDefaults(Basic b) {
        String comp = Objects.requireNonNullElse(b.styleCompositionTypeCd(), "SINGLE");
        return new Basic(b.styleNm(), b.categoryId(), b.targetGenderCd(), Objects.requireNonNullElse(b.styleOperationTypeCd(), "SEASONAL"), comp,
                b.pieceQty() != null ? b.pieceQty() : ("SINGLE".equals(comp) ? Integer.valueOf(1) : null),
                Objects.requireNonNullElse(b.taxationTypeCd(), "TAXABLE"), b.responsibleMdAdminUserId(), b.saleStartAt(), b.saleEndAt(), b.displayStartAt(),
                yn(b.pcExposureYn(), "Y"), yn(b.mobileWebExposureYn(), "Y"), yn(b.appExposureYn(), "Y"));
    }

    private static void requireBasic(Basic b) {
        if (blank(b.styleNm()) == null || b.categoryId() == null || b.targetGenderCd() == null || b.pieceQty() == null)
            throw invalid("상품명, 소분류, 성별, 구성 수량은 필수입니다.");
    }

    private static StyleAdminRows.Style row(Basic b) {
        StyleAdminRows.Style s = new StyleAdminRows.Style();
        s.styleNm = b.styleNm().trim();
        s.categoryId = b.categoryId();
        s.targetGenderCd = b.targetGenderCd();
        s.styleOperationTypeCd = b.styleOperationTypeCd();
        s.styleCompositionTypeCd = b.styleCompositionTypeCd();
        s.pieceQty = b.pieceQty();
        s.taxationTypeCd = b.taxationTypeCd();
        s.responsibleMdAdminUserId = b.responsibleMdAdminUserId();
        s.saleStartAt = b.saleStartAt();
        s.saleEndAt = b.saleEndAt();
        s.displayStartAt = b.displayStartAt();
        s.pcExposureYn = b.pcExposureYn();
        s.mobileWebExposureYn = b.mobileWebExposureYn();
        s.appExposureYn = b.appExposureYn();
        return s;
    }

    private static StyleAdminRows.Color color(ColorInput in) {
        StyleAdminRows.Color c = new StyleAdminRows.Color();
        c.colorDisplayNm = in.colorDisplayNm() == null ? null : in.colorDisplayNm().trim();
        c.displayYn = yn(in.displayYn(), "Y");
        c.sortSn = Objects.requireNonNullElse(in.sortSn(), 1);
        c.saleStartAt = in.saleStartAt();
        c.saleEndAt = in.saleEndAt();
        c.displayStartAt = in.displayStartAt();
        c.displayEndAt = in.displayEndAt();
        c.colorSwatchHexVal = in.colorSwatchHexVal();
        c.preorderYn = yn(in.preorderYn(), "N");
        c.preorderStartAt = in.preorderStartAt();
        c.preorderEndAt = in.preorderEndAt();
        c.shipmentExpectedStartDt = in.shipmentExpectedStartDt();
        c.shipmentExpectedEndDt = in.shipmentExpectedEndDt();
        c.fittingModelHeightCmVal = in.fittingModelHeightCmVal();
        c.fittingModelWeightKgVal = in.fittingModelWeightKgVal();
        c.fittingSizeCd = in.fittingSizeCd();
        return c;
    }

    private static StyleAdminRows.Sku sku(SkuInput in) {
        if (in.barcodeNo() != null && !ean13(in.barcodeNo())) throw invalid("EAN-13 바코드가 아닙니다: " + in.barcodeNo());
        StyleAdminRows.Sku k = new StyleAdminRows.Sku();
        k.barcodeNo = in.barcodeNo();
        k.displayYn = yn(in.displayYn(), "Y");
        k.sortSn = Objects.requireNonNullElse(in.sortSn(), 1);
        k.saleStartAt = in.saleStartAt();
        k.saleEndAt = in.saleEndAt();
        k.shipmentExpectedStartDt = in.shipmentExpectedStartDt();
        k.shipmentExpectedEndDt = in.shipmentExpectedEndDt();
        k.perOrderLimitQty = in.perOrderLimitQty();
        k.sizeNoticeCn = in.sizeNoticeCn();
        k.sizeMeasurementOverrideJson = in.sizeMeasurementOverrideJson();
        k.boxSizeCd = in.boxSizeCd();
        k.advertisingFeedItemNo = in.advertisingFeedItemNo();
        return k;
    }

    /** EAN-13: 13자리 숫자 + 체크 숫자 (IM-185 A) */
    static boolean ean13(String v) {
        if (v == null || !v.matches("[0-9]{13}")) return false;
        int sum = 0;
        for (int i = 0; i < 12; i++) sum += (v.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
        return (10 - sum % 10) % 10 == v.charAt(12) - '0';
    }

    private StyleAdminRows.Transition transition(long styleId, String from, String to, Long rowVer) {
        StyleAdminRows.Transition t = new StyleAdminRows.Transition();
        t.styleId = styleId;
        t.fromCd = from;
        t.toCd = to;
        t.rowVer = rowVer;
        t.at = LocalDateTime.now(clock);
        return t;
    }

    /** 승인 뒤 바꿀 수 없는 칸이 지금 값과 같은지 (다르면 409) */
    private static void requireSame(Map<String, Object> cur, Map<String, Optional<Object>> want) {
        List<String> changed = new ArrayList<>();
        want.forEach((col, v) -> {
            Object now = col.endsWith("_JSON") ? jsonNorm((String) cur.get(col)) : cur.get(col);
            if (!Objects.equals(norm(now), norm(v.orElse(null)))) changed.add(col);
        });
        if (!changed.isEmpty())
            throw new BusinessException(ErrorCode.STYLE_NOT_EDITABLE, "승인된 컬러·SKU는 노출 여부·정렬 순서만 바꿀 수 있습니다: " + String.join(", ", new TreeSet<>(changed)),
                    Map.of("columns", new TreeSet<>(changed)));
    }

    private static Optional<Object> opt(Object v) {
        return Optional.ofNullable(v);
    }

    /** 비교용 값: JDBC 날짜·시각·숫자를 같은 모양으로 */
    private static LocalDateTime periodStart(State st, Map<String, Object> color) { return SalePeriod.start(st.saleStartAt, (LocalDateTime) norm(color.get("SALE_START_AT"))); }

    private static LocalDateTime periodEnd(State st, Map<String, Object> color) { return SalePeriod.end(st.saleEndAt, (LocalDateTime) norm(color.get("SALE_END_AT"))); }

    /**
     * 컬러와 SKU의 판매 기간은 상위 기간 안이어야 한다 (PC-126 A, PC-139 A). 기간을 새로 넣거나 바꿀 때만 본다:
     * 상품 기간을 앞당긴 뒤 다른 칸을 고칠 수 있어야 하고, 벗어난 기간은 판매 판정(SalePeriod)이 이미 막는다.
     */
    private static void requirePeriod(LocalDateTime start, LocalDateTime end, Map<String, Object> cur, LocalDateTime outerStart, LocalDateTime outerEnd, String outer) {
        if (cur != null && Objects.equals(start, norm(cur.get("SALE_START_AT"))) && Objects.equals(end, norm(cur.get("SALE_END_AT")))) return;
        if (!SalePeriod.within(start, end, outerStart, outerEnd))
            throw invalid("판매 기간은 " + outer + "의 판매 기간 안이어야 합니다 (" + (outerStart == null ? "시작 없음" : outerStart) + " ~ " + (outerEnd == null ? "종료 없음" : outerEnd) + ").");
    }

    private static Object norm(Object v) {
        if (v instanceof Timestamp t) return t.toLocalDateTime();
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        if (v instanceof BigDecimal b) return b.stripTrailingZeros().toPlainString();
        if (v instanceof Number n) return String.valueOf(n.longValue());
        return v;
    }

    private static String jsonNorm(String json) {
        JsonNode n = tree(json);
        return n == null ? null : n.toString();
    }

    private static JsonNode tree(String json) {
        if (json == null) return null;
        try {
            return JSON.readTree(json);
        } catch (RuntimeException e) {
            throw invalid("JSON 형식이 아닙니다.");
        }
    }

    private static boolean sameAdmin(Object typeCd, Object createdBy, long adminId) {
        return typeCd != null && "ADMIN".equals(typeCd.toString()) && String.valueOf(adminId).equals(String.valueOf(createdBy));
    }

    private static Long id(Object v) {
        return v == null ? null : ((Number) v).longValue();
    }

    private static LocalDate date(Object v) {
        if (v == null) return null;
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        return (LocalDate) v;
    }

    private static String yn(String v, String dflt) {
        if (v == null) return dflt;
        if (!v.equals("Y") && !v.equals("N")) throw invalid("Y 또는 N이어야 합니다: " + v);
        return v;
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static void requireAdmin() {
        if (ActorContext.current().type() != ActorType.ADMIN)
            throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "스타일 관리는 관리자만 할 수 있습니다.");
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.STYLE_INPUT_INVALID, m);
    }

    private static BusinessException conflict(String m) {
        return new BusinessException(ErrorCode.STYLE_STATE_CONFLICT, m);
    }

    private static BusinessException notFound(String what, long id) {
        return new BusinessException(ErrorCode.STYLE_NOT_FOUND, what + "이(가) 없습니다: " + id);
    }
}
