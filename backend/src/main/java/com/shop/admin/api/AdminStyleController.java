package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.service.StyleAdminService;
import com.shop.product.service.StyleMediaService;
import com.shop.product.service.StyleLifecycleService;
import com.shop.product.service.SetComponentService;
import com.shop.product.service.StyleRevisionService;
import com.shop.product.service.StyleAdminService.Basic;
import com.shop.product.service.StyleAdminService.ColorInput;
import com.shop.product.service.StyleAdminService.ContentInput;
import com.shop.product.service.StyleAdminService.Created;
import com.shop.product.service.StyleAdminService.Decided;
import com.shop.product.service.StyleAdminService.SaleDetailInput;
import com.shop.product.service.StyleAdminService.Saved;
import com.shop.product.service.StyleAdminService.SkuInput;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 관리자 스타일 등록·검수 API (구현 IM-177 A~IM-188 A, 16개) + 수정 검수 4개·미디어 8개 (IM-190 A~IM-200 A). 조회는 (PRD_STYLE, READ), 생성·수정·단계·검수 요청·컬러·SKU·노출 전환은
 * (PRD_STYLE, WRITE), 승인·반려는 (PRD_STYLE, APPROVE) 권한이고(IM-180 A), 대상 스타일 브랜드가 담당 범위 안이어야 한다(가격 API와 같음).
 * 담당 MD는 그 브랜드를 담당하는 관리자만 지정할 수 있다 (상품 결정 41 C). 노출 전환은 컬러·SKU 수정 본문의 displayYn (IM-187 A).
 * 쓰기 작업마다 관리자 작업 로그 1행을 남긴다. 거절된 요청은 남기지 않는다 (SY-7 A, STB-85).
 */
@RestController
@RequestMapping("/api/admin")
public class AdminStyleController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final StyleAdminService styles;
    private final StyleRevisionService revisions;
    private final StyleMediaService media;
    private final AdminAuthorization authz;
    private final StyleLifecycleService lifecycle;
    private final SetComponentService sets;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminStyleController(StyleAdminService styles, StyleRevisionService revisions, StyleMediaService media, AdminAuthorization authz,
                                StyleLifecycleService lifecycle, SetComponentService sets, ActionLogWriter actionLog, Clock clock) {
        this.actionLog = actionLog;
        this.clock = clock;
        this.lifecycle = lifecycle;
        this.sets = sets;
        this.styles = styles;
        this.revisions = revisions;
        this.media = media;
        this.authz = authz;
    }

    /** 수정안: 칸 이름은 물리명, JSON 칸은 JSON 값 (IM-191 A, IM-192 A) */
    public record RevisionRequest(String styleNm, Map<String, Object> content, Map<String, Object> saleDetail,
                                  Long contentRowVersionNo, Long saleDetailRowVersionNo) {}

    public record ReviewRequest(@NotNull List<Long> mediaIds) {}

    public record StopRequest(@NotBlank String usageStopReasonCd) {}

    public record BasicRequest(Long rowVer, @NotBlank String styleNm, @NotNull Long categoryId, @NotBlank String targetGenderCd,
                               String styleOperationTypeCd, String styleCompositionTypeCd, Integer pieceQty, String taxationTypeCd,
                               Long responsibleMdAdminUserId, LocalDateTime saleStartAt, LocalDateTime saleEndAt, LocalDateTime displayStartAt,
                               String pcExposureYn, String mobileWebExposureYn, String appExposureYn) {
        Basic basic() {
            return new Basic(styleNm, categoryId, targetGenderCd, styleOperationTypeCd, styleCompositionTypeCd, pieceQty, taxationTypeCd,
                    responsibleMdAdminUserId, saleStartAt, saleEndAt, displayStartAt, pcExposureYn, mobileWebExposureYn, appExposureYn);
        }
    }

    public record CreateRequest(@NotNull Long brandId, @NotNull Long seasonId, @NotNull @Valid BasicRequest basic, String originalStyleNo) {}

    /** originalStyleNo: 맨 처음 상품의 품번, 비우면 잇지 않음 (IM-837 A) */
    public record OriginalStyleRequest(@NotNull Long rowVer, String originalStyleNo) {}

    public record ContentRequest(@NotNull Long rowVer, String manufacturerNm, String importerNm, JsonNode manufacturingCountry,
                                 String earliestStockManufacturedYm, JsonNode itemNotice, JsonNode careSymbol, JsonNode sizeMeasurement,
                                 String certificationTypeCd, String certificationNo, LocalDate certificationValidToDt, String fitCd, String styleMoodCd,
                                 String secondaryStyleMoodCd, String thicknessCd, String stretchCd, String sheernessCd, String liningCd,
                                 String springFallWearingYn, String summerWearingYn, String winterWearingYn, JsonNode detailAttribute,
                                 String summaryDesc, String designerNoteCn, String stylingTipCn, JsonNode tags, String metaTitleNm, String metaDesc) {}

    public record SaleDetailRequest(@NotNull Long rowVer, String purchaseTargetCd, String minPurchaseGradeCd, Integer perOrderLimitQty,
                                    Integer dailyLimitQty, Integer perMemberTotalLimitQty, String couponExcludedYn, String pointUseExcludedYn,
                                    String pointEarnExcludedYn, String employeeDiscountExcludedYn, String gradeDiscountExcludedYn,
                                    String consumerWithdrawalRestrictionCd, String consumerWithdrawalRestrictionNoticeCn, String deliveryTypeCd,
                                    String bundleDeliveryYn, String boxSizeCd) {}

    public record StageRequest(@NotNull Long rowVer, @NotBlank String styleStageCd) {}

    public record VersionRequest(@NotNull Long rowVer) {}

    public record CommentRequest(String comment) {}

    public record ReasonRequest(@NotBlank String reason) {}

    public record ColorRequest(Long colorId, Long rowVer, String colorDisplayNm, String displayYn, Integer sortSn, LocalDateTime saleStartAt,
                               LocalDateTime saleEndAt, LocalDateTime displayStartAt, LocalDateTime displayEndAt, String colorSwatchHexVal,
                               String preorderYn, LocalDateTime preorderStartAt, LocalDateTime preorderEndAt, LocalDate shipmentExpectedStartDt,
                               LocalDate shipmentExpectedEndDt, Integer fittingModelHeightCmVal, Integer fittingModelWeightKgVal, String fittingSizeCd) {
        ColorInput input() {
            return new ColorInput(colorId, rowVer, colorDisplayNm, displayYn, sortSn, saleStartAt, saleEndAt, displayStartAt, displayEndAt,
                    colorSwatchHexVal, preorderYn, preorderStartAt, preorderEndAt, shipmentExpectedStartDt, shipmentExpectedEndDt,
                    fittingModelHeightCmVal, fittingModelWeightKgVal, fittingSizeCd);
        }
    }

    public record SkuRequest(String sizeCd, Long rowVer, String barcodeNo, String displayYn, Integer sortSn, LocalDateTime saleStartAt,
                             LocalDateTime saleEndAt, LocalDate shipmentExpectedStartDt, LocalDate shipmentExpectedEndDt, Integer perOrderLimitQty,
                             String sizeNoticeCn, JsonNode sizeMeasurementOverride, String boxSizeCd, String advertisingFeedItemNo) {
        SkuInput input() {
            return new SkuInput(sizeCd, rowVer, barcodeNo, displayYn, sortSn, saleStartAt, saleEndAt, shipmentExpectedStartDt, shipmentExpectedEndDt,
                    perOrderLimitQty, sizeNoticeCn, json(sizeMeasurementOverride), boxSizeCd, advertisingFeedItemNo);
        }
    }

    // ---------------------------------------------------------------- 조회

    /** 목록 (관리자 07, IM-595 A): 담당 브랜드 범위 안만, 쪽 번호·총건수, 이름 */
    @GetMapping("/styles")
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public StyleAdminService.Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) Long brandId,
                                       @RequestParam(required = false) Long seasonId, @RequestParam(required = false) String stage,
                                       @RequestParam(required = false) String status, @RequestParam(required = false) String saleStatus,
                                       @RequestParam(required = false) Long mdAdminId, @RequestParam(required = false) String keyword,
                                       @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return styles.list(p.adminUserId(), new StyleAdminService.Search(brandId, seasonId, stage, status, saleStatus, mdAdminId, keyword), page, size);
    }

    /** 화면이 고를 값 (관리자 07, IM-596 A): 마스터 권한 없이 (PRD_STYLE, READ)로. 브랜드는 담당 범위 안만 */
    @GetMapping("/styles/options")
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public StyleAdminService.Options options(@AuthenticationPrincipal AdminPrincipal p) {
        return styles.options(p.adminUserId());
    }

    @GetMapping("/styles/{styleId}")
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId) {
        styleScope(p, styleId);
        return styles.detail(styleId);
    }

    // ---------------------------------------------------------------- 스타일

    @PostMapping("/styles")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public ResponseEntity<Created> create(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @Valid @RequestBody CreateRequest body) {
        authz.requireBrands(p.adminUserId(), List.of(body.brandId()));
        requireMd(body.basic().responsibleMdAdminUserId(), body.brandId());
        Created r = styles.create(p.adminUserId(), body.brandId(), body.seasonId(), body.basic().basic(), body.originalStyleNo());
        log(p, req, "CREATE", "PRD_STYLE", r.styleId(), "스타일 등록", "품번", r.styleNo());
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    @Transactional
    @PutMapping("/styles/{styleId}/basic")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Saved updateBasic(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @Valid @RequestBody BasicRequest body) {
        long brand = styleScope(p, styleId);
        requireMd(body.responsibleMdAdminUserId(), brand);
        if (body.rowVer() == null) throw new BusinessException(ErrorCode.STYLE_INPUT_INVALID, "행 버전은 필수입니다.");
        Saved r = styles.updateBasic(p.adminUserId(), styleId, body.rowVer(), body.basic());
        log(p, req, "UPDATE", "PRD_STYLE", styleId, "기본 정보 수정");
        return r;
    }

    /** 시즌을 넘겨 다시 내는 상품을 맨 처음 상품에 잇거나 끊는다 (승인 전만, IM-837 A) */
    @PutMapping("/styles/{styleId}/original-style")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Saved updateOriginal(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @Valid @RequestBody OriginalStyleRequest body) {
        styleScope(p, styleId);
        Saved r = styles.updateOriginal(p.adminUserId(), styleId, body.rowVer(), body.originalStyleNo());
        log(p, req, "UPDATE", "PRD_STYLE", styleId, "재출시 상품 연결", "원래품번", body.originalStyleNo());
        return r;
    }

    @Transactional
    @PutMapping("/styles/{styleId}/content")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Saved updateContent(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @Valid @RequestBody ContentRequest b) {
        styleScope(p, styleId);
        Saved r = styles.updateContent(p.adminUserId(), styleId, new ContentInput(b.rowVer(), b.manufacturerNm(), b.importerNm(),
                json(b.manufacturingCountry()), b.earliestStockManufacturedYm(), json(b.itemNotice()), json(b.careSymbol()), json(b.sizeMeasurement()),
                b.certificationTypeCd(), b.certificationNo(), b.certificationValidToDt(), b.fitCd(), b.styleMoodCd(), b.secondaryStyleMoodCd(),
                b.thicknessCd(), b.stretchCd(), b.sheernessCd(), b.liningCd(), b.springFallWearingYn(), b.summerWearingYn(), b.winterWearingYn(),
                json(b.detailAttribute()), b.summaryDesc(), b.designerNoteCn(), b.stylingTipCn(), json(b.tags()), b.metaTitleNm(), b.metaDesc()));
        log(p, req, "UPDATE", "PRD_STYLE", styleId, "상세 콘텐츠 수정");
        return r;
    }

    @Transactional
    @PutMapping("/styles/{styleId}/sale-detail")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Saved updateSaleDetail(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @Valid @RequestBody SaleDetailRequest b) {
        styleScope(p, styleId);
        Saved r = styles.updateSaleDetail(p.adminUserId(), styleId, new SaleDetailInput(b.rowVer(), b.purchaseTargetCd(), b.minPurchaseGradeCd(),
                b.perOrderLimitQty(), b.dailyLimitQty(), b.perMemberTotalLimitQty(), b.couponExcludedYn(), b.pointUseExcludedYn(), b.pointEarnExcludedYn(),
                b.employeeDiscountExcludedYn(), b.gradeDiscountExcludedYn(), b.consumerWithdrawalRestrictionCd(), b.consumerWithdrawalRestrictionNoticeCn(),
                b.deliveryTypeCd(), b.bundleDeliveryYn(), b.boxSizeCd()));
        log(p, req, "UPDATE", "PRD_STYLE", styleId, "판매 조건 수정");
        return r;
    }

    @PostMapping("/styles/{styleId}/stage")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Saved stage(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @Valid @RequestBody StageRequest body) {
        styleScope(p, styleId);
        Saved r = styles.changeStage(p.adminUserId(), styleId, body.rowVer(), body.styleStageCd());
        log(p, req, "STATUS_CHANGE", "PRD_STYLE", styleId, "단계 변경", "단계코드", body.styleStageCd());
        return r;
    }

    @PostMapping("/styles/{styleId}/inspection-request")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Saved requestInspection(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @Valid @RequestBody VersionRequest body) {
        styleScope(p, styleId);
        Saved r = styles.requestInspection(p.adminUserId(), styleId, body.rowVer());
        log(p, req, "STATUS_CHANGE", "PRD_STYLE", styleId, "검수 요청");
        return r;
    }

    @PostMapping("/styles/{styleId}/approve")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public Decided approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @RequestBody(required = false) CommentRequest body) {
        styleScope(p, styleId);
        Decided r = styles.approve(p.adminUserId(), styleId, body == null ? null : body.comment());
        log(p, req, "APPROVE", "PRD_STYLE", styleId, "검수 승인");
        return r;
    }

    @PostMapping("/styles/{styleId}/reject")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public Decided reject(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @Valid @RequestBody ReasonRequest body) {
        styleScope(p, styleId);
        Decided r = styles.reject(p.adminUserId(), styleId, body.reason());
        log(p, req, "REJECT", "PRD_STYLE", styleId, "검수 반려");
        return r;
    }

    // ---------------------------------------------------------------- 컬러·SKU

    @PostMapping("/styles/{styleId}/colors")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public ResponseEntity<Saved> addColor(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @RequestBody ColorRequest body) {
        styleScope(p, styleId);
        Saved r = styles.addColor(p.adminUserId(), styleId, body.input());
        log(p, req, "CREATE", "PRD_STYLE_COLOR", r.id(), "컬러 추가", "스타일ID", styleId);
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    @PutMapping("/style-colors/{styleColorId}")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Saved updateColor(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleColorId, @RequestBody ColorRequest body) {
        scope(p, styles.brandOfColor(styleColorId), "컬러", styleColorId);
        Saved r = styles.updateColor(p.adminUserId(), styleColorId, body.input());
        log(p, req, "UPDATE", "PRD_STYLE_COLOR", styleColorId, "컬러 수정");
        return r;
    }

    @PostMapping("/style-colors/{styleColorId}/approve")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public Decided approveColor(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleColorId, @RequestBody(required = false) CommentRequest body) {
        scope(p, styles.brandOfColor(styleColorId), "컬러", styleColorId);
        Decided r = styles.approveColor(p.adminUserId(), styleColorId, body == null ? null : body.comment());
        log(p, req, "APPROVE", "PRD_STYLE_COLOR", styleColorId, "컬러 승인");
        return r;
    }

    @PostMapping("/style-colors/{styleColorId}/reject")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public Decided rejectColor(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleColorId, @Valid @RequestBody ReasonRequest body) {
        scope(p, styles.brandOfColor(styleColorId), "컬러", styleColorId);
        Decided r = styles.rejectColor(p.adminUserId(), styleColorId, body.reason());
        log(p, req, "REJECT", "PRD_STYLE_COLOR", styleColorId, "컬러 반려");
        return r;
    }

    @PostMapping("/style-colors/{styleColorId}/skus")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public ResponseEntity<Saved> addSku(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleColorId, @RequestBody SkuRequest body) {
        scope(p, styles.brandOfColor(styleColorId), "컬러", styleColorId);
        Saved r = styles.addSku(p.adminUserId(), styleColorId, body.input());
        log(p, req, "CREATE", "PRD_SKU", r.id(), "SKU 추가", "스타일컬러ID", styleColorId);
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    @Transactional
    @PutMapping("/skus/{skuId}")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Saved updateSku(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long skuId, @RequestBody SkuRequest body) {
        scope(p, styles.brandOfSku(skuId), "SKU", skuId);
        Saved r = styles.updateSku(p.adminUserId(), skuId, body.input());
        log(p, req, "UPDATE", "PRD_SKU", skuId, "SKU 수정");
        return r;
    }

    /** 이미 파는 SKU의 사이즈 안내 문구 하나만 고친다 (사이즈수정 A). rowVer와 sizeNotice 밖의 칸이 있으면 400 */
    @Transactional
    @PutMapping("/skus/{skuId}/size-notice")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public Saved updateSizeNotice(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long skuId, @RequestBody JsonNode body) {
        scope(p, styles.brandOfSku(skuId), "SKU", skuId);
        JsonNode ver = body.get("rowVer"), notice = body.get("sizeNotice");
        if (body.size() != 2 || ver == null || !ver.isIntegralNumber() || notice == null || !notice.isString() && !notice.isNull())
            throw new BusinessException(ErrorCode.STYLE_INPUT_INVALID, "사이즈 안내 문구(sizeNotice)와 행 버전(rowVer)만 보낼 수 있습니다.");
        Saved r = styles.updateSizeNotice(skuId, ver.longValue(), notice.isNull() ? null : notice.stringValue());
        log(p, req, "UPDATE", "PRD_SKU", skuId, "사이즈 안내 수정");
        return r;
    }

    // ---------------------------------------------------------------- 수정 검수 (IM-190 A~IM-193 A, IM-200 A)

    @PutMapping("/styles/{styleId}/revision")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public StyleRevisionService.Result requestRevision(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @RequestBody RevisionRequest b) {
        styleScope(p, styleId);
        StyleRevisionService.Result r = revisions.request(p.adminUserId(), styleId,
                new StyleRevisionService.RevisionInput(b.styleNm(), b.content(), b.saleDetail(), b.contentRowVersionNo(), b.saleDetailRowVersionNo()));
        log(p, req, "STATUS_CHANGE", "PRD_STYLE", styleId, "수정 검수 요청");
        return r;
    }

    @Transactional
    @PostMapping("/styles/{styleId}/revision/approve")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public StyleRevisionService.Result approveRevision(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId,
                                                       @RequestBody(required = false) CommentRequest body) {
        styleScope(p, styleId);
        StyleRevisionService.Result r = revisions.approve(p.adminUserId(), styleId, body == null ? null : body.comment());
        log(p, req, "APPROVE", "PRD_STYLE", styleId, "수정안 승인");
        return r;
    }

    @PostMapping("/styles/{styleId}/revision/reject")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public StyleRevisionService.Result rejectRevision(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @Valid @RequestBody ReasonRequest body) {
        styleScope(p, styleId);
        StyleRevisionService.Result r = revisions.reject(p.adminUserId(), styleId, body.reason());
        log(p, req, "REJECT", "PRD_STYLE", styleId, "수정안 반려");
        return r;
    }

    @PostMapping("/styles/{styleId}/revision/withdraw")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public StyleRevisionService.Result withdrawRevision(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId,
                                                        @RequestBody(required = false) CommentRequest body) {
        styleScope(p, styleId);
        StyleRevisionService.Result r = revisions.withdraw(p.adminUserId(), styleId, body == null ? null : body.comment());
        log(p, req, "STATUS_CHANGE", "PRD_STYLE", styleId, "수정안 철회");
        return r;
    }

    // ---------------------------------------------------------------- 미디어 (IM-197 A~IM-200 A)

    @PostMapping(value = "/styles/{styleId}/media", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public ResponseEntity<StyleMediaService.Result> upload(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId,
                                                           @RequestPart("file") MultipartFile file, @RequestPart("meta") StyleMediaService.MediaInput meta)
            throws java.io.IOException {
        styleScope(p, styleId);
        StyleMediaService.Result r = media.upload(p.adminUserId(), styleId, meta, file.getOriginalFilename(), file.getContentType(), file.getBytes());
        log(p, req, "CREATE", "PRD_STYLE_MEDIA", r.styleMediaId(), "사진·영상 올리기", "스타일ID", styleId);
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    @PutMapping("/style-media/{mediaId}")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public StyleMediaService.Result updateMedia(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long mediaId, @RequestBody StyleMediaService.InfoInput b) {
        mediaScope(p, mediaId);
        StyleMediaService.Result r = media.updateInfo(p.adminUserId(), mediaId, b);
        log(p, req, "UPDATE", "PRD_STYLE_MEDIA", mediaId, "사진·영상 정보 수정");
        return r;
    }

    @PostMapping("/style-media/{mediaId}/approve")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public StyleMediaService.Result approveMedia(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long mediaId) {
        mediaScope(p, mediaId);
        StyleMediaService.Result r = media.approve(p.adminUserId(), List.of(mediaId)).getFirst();
        log(p, req, "APPROVE", "PRD_STYLE_MEDIA", mediaId, "사진·영상 검수 통과");
        return r;
    }

    @PostMapping("/style-media/review")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public List<StyleMediaService.Result> approveMediaBulk(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @Valid @RequestBody ReviewRequest body) {
        for (long id : body.mediaIds()) mediaScope(p, id);
        List<StyleMediaService.Result> r = media.approve(p.adminUserId(), body.mediaIds());
        for (StyleMediaService.Result x : r) log(p, req, "APPROVE", "PRD_STYLE_MEDIA", x.styleMediaId(), "사진·영상 검수 통과");
        return r;
    }

    @PostMapping("/style-media/{mediaId}/reject")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public StyleMediaService.Result rejectMedia(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long mediaId, @Valid @RequestBody ReasonRequest body) {
        mediaScope(p, mediaId);
        StyleMediaService.Result r = media.reject(p.adminUserId(), mediaId, body.reason());
        log(p, req, "REJECT", "PRD_STYLE_MEDIA", mediaId, "사진·영상 검수 반려");
        return r;
    }

    @Transactional
    @PostMapping("/style-media/{mediaId}/stop")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public StyleMediaService.Result stopMedia(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long mediaId, @Valid @RequestBody StopRequest body) {
        mediaScope(p, mediaId);
        StyleMediaService.Result r = media.stop(p.adminUserId(), mediaId, body.usageStopReasonCd());
        log(p, req, "STATUS_CHANGE", "PRD_STYLE_MEDIA", mediaId, "사진·영상 사용 중지", "사유코드", body.usageStopReasonCd());
        return r;
    }

    @Transactional
    @PostMapping("/style-media/{mediaId}/resume")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public StyleMediaService.Result resumeMedia(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long mediaId) {
        mediaScope(p, mediaId);
        StyleMediaService.Result r = media.resume(p.adminUserId(), mediaId);
        log(p, req, "STATUS_CHANGE", "PRD_STYLE_MEDIA", mediaId, "사진·영상 다시 사용");
        return r;
    }

    @DeleteMapping("/style-media/{mediaId}")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public StyleMediaService.Result deleteMedia(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long mediaId) {
        mediaScope(p, mediaId);
        StyleMediaService.Result r = media.delete(p.adminUserId(), mediaId);
        log(p, req, "DELETE", "PRD_STYLE_MEDIA", mediaId, "사진·영상 삭제");
        return r;
    }

    // ---------------------------------------------------------------- 판매 상태·출시 전 취소·삭제 (IM-265 A~IM-272 A, IM-275 A)

    /** action: SUSPEND·RESUME(WRITE), DISCONTINUE(APPROVE). reasonCd는 판매 중지·단종 사유, reasonDesc는 상세 */
    public record SaleStatusRequest(@NotNull StyleLifecycleService.Action action, String reasonCd, String reasonDesc) {}

    public record DropRequest(@NotBlank String reasonCd, String reasonDesc) {}

    @PostMapping("/styles/{styleId}/sale-status")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public StyleLifecycleService.Result styleSaleStatus(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId,
                                                        @Valid @RequestBody SaleStatusRequest body) {
        styleScope(p, styleId);
        requireActionPermission(p, body.action());
        StyleLifecycleService.Result r = lifecycle.changeStyle(styleId, body.action(), body.reasonCd(), body.reasonDesc());
        log(p, req, "STATUS_CHANGE", "PRD_STYLE", styleId, "판매 상태 변경", "동작", body.action(), "사유코드", body.reasonCd());
        return r;
    }

    @PostMapping("/style-colors/{styleColorId}/sale-status")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public StyleLifecycleService.Result colorSaleStatus(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleColorId,
                                                        @Valid @RequestBody SaleStatusRequest body) {
        scope(p, styles.brandOfColor(styleColorId), "컬러", styleColorId);
        requireActionPermission(p, body.action());
        StyleLifecycleService.Result r = lifecycle.changeColor(styleColorId, body.action(), body.reasonCd(), body.reasonDesc());
        log(p, req, "STATUS_CHANGE", "PRD_STYLE_COLOR", styleColorId, "판매 상태 변경", "동작", body.action(), "사유코드", body.reasonCd());
        return r;
    }

    @PostMapping("/skus/{skuId}/sale-status")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public StyleLifecycleService.Result skuSaleStatus(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long skuId,
                                                      @Valid @RequestBody SaleStatusRequest body) {
        scope(p, styles.brandOfSku(skuId), "SKU", skuId);
        requireActionPermission(p, body.action());
        StyleLifecycleService.Result r = lifecycle.changeSku(skuId, body.action(), body.reasonCd(), body.reasonDesc());
        log(p, req, "STATUS_CHANGE", "PRD_SKU", skuId, "판매 상태 변경", "동작", body.action(), "사유코드", body.reasonCd());
        return r;
    }

    @PostMapping("/styles/{styleId}/drop")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public StyleLifecycleService.Dropped drop(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId, @Valid @RequestBody DropRequest body) {
        styleScope(p, styleId);
        StyleLifecycleService.Dropped r = lifecycle.drop(p.adminUserId(), styleId, body.reasonCd(), body.reasonDesc());
        log(p, req, "STATUS_CHANGE", "PRD_STYLE", styleId, "출시 전 취소", "사유코드", body.reasonCd());
        return r;
    }

    @DeleteMapping("/styles/{styleId}")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public StyleLifecycleService.Deleted deleteStyle(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long styleId) {
        styleScope(p, styleId);
        StyleLifecycleService.Deleted r = lifecycle.delete(styleId);
        log(p, req, "DELETE", "PRD_STYLE", styleId, "승인 전 스타일 삭제", "품번", r.reservedStyleNo());
        return r;
    }

    // ---------------------------------------------------------------- 세트 구성 (IM-273 A, IM-275 A)

    public record SetComponentsRequest(@NotNull List<SetComponentService.Line> components) {}

    @GetMapping("/skus/{skuId}/set-components")
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public List<Map<String, Object>> setComponents(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long skuId) {
        scope(p, styles.brandOfSku(skuId), "SKU", skuId);
        return sets.list(skuId);
    }

    @Transactional
    @PutMapping("/skus/{skuId}/set-components")
    @AdminPermission(menu = "PRD_STYLE", action = "WRITE")
    public SetComponentService.Saved saveSetComponents(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long skuId,
                                                       @Valid @RequestBody SetComponentsRequest body) {
        scope(p, styles.brandOfSku(skuId), "SKU", skuId);
        SetComponentService.Saved r = sets.save(skuId, body.components());
        log(p, req, "UPDATE", "PRD_SKU", skuId, "세트 구성 저장", "구성수", r.lines());
        return r;
    }

    @PostMapping("/skus/{skuId}/set-components/verify")
    @AdminPermission(menu = "PRD_STYLE", action = "APPROVE")
    public SetComponentService.Verified verifySetComponents(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long skuId) {
        scope(p, styles.brandOfSku(skuId), "SKU", skuId);
        SetComponentService.Verified r = sets.verify(p.adminUserId(), skuId);
        log(p, req, "APPROVE", "PRD_SKU", skuId, "세트 구성 확인");
        return r;
    }

    // ---------------------------------------------------------------- 도우미

    /** 단종은 승인 권한 (IM-275 A) */
    private void requireActionPermission(AdminPrincipal p, StyleLifecycleService.Action action) {
        if (action == StyleLifecycleService.Action.DISCONTINUE) authz.requirePermission(p.adminUserId(), "PRD_STYLE", "APPROVE");
    }

    private void mediaScope(AdminPrincipal p, long mediaId) {
        Long brand = media.brandOfMedia(mediaId);
        if (brand == null) throw new BusinessException(ErrorCode.MEDIA_NOT_FOUND, "미디어가 없습니다: " + mediaId);
        authz.requireBrands(p.adminUserId(), List.of(brand));
    }


    private long styleScope(AdminPrincipal p, long styleId) {
        return scope(p, styles.brandOfStyle(styleId), "스타일", styleId);
    }

    private long scope(AdminPrincipal p, Long brandId, String what, long id) {
        if (brandId == null) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, what + "이(가) 없습니다: " + id);
        authz.requireBrands(p.adminUserId(), List.of(brandId));
        return brandId;
    }

    private void requireMd(Long mdAdminId, long brandId) {
        if (mdAdminId != null && !authz.hasBrand(mdAdminId, brandId))
            throw new BusinessException(ErrorCode.STYLE_INPUT_INVALID, "담당 MD는 그 브랜드를 담당하는 관리자여야 합니다: " + mdAdminId);
    }

    private static String json(JsonNode n) {
        return n == null || n.isNull() ? null : n.toString();
    }

    /** 관리자 작업 로그 1행 (SY-7 A, STB-85). more는 이름과 값의 짝, 값이 없으면 뺀다. 직접 적은 글(사유 상세, 의견)은 개인정보가 섞일 수 있어 넣지 않는다 */
    private void log(AdminPrincipal p, HttpServletRequest req, String type, String table, long id, String work, Object... more) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", work);
        for (int i = 0; i < more.length; i += 2) if (more[i + 1] != null) ref.put((String) more[i], more[i + 1]);
        actionLog.write(p.adminUserId(), type, "PRD_STYLE", req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock), table, id);
    }
}
