package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.product.service.PriceChangeService;
import com.shop.product.service.PriceChangeService.CreateInput;
import com.shop.product.service.PriceChangeService.Created;
import com.shop.product.service.PriceChangeService.Decided;
import com.shop.product.service.PriceChangeService.EndChange;
import com.shop.product.service.PriceChangeService.EndChangeWithdrawn;
import com.shop.product.service.PriceChangeService.Line;
import com.shop.product.service.PriceChangeService.Withdrawn;
import com.shop.product.service.PriceUploadService;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 관리자 가격 변경 요청·결재 API (IM-156 A). 경로의 요청 번호는 PCR-yyyyMMdd-NNN (IM-151 A).
 * 요청·철회는 (PRD_PRICE_CHANGE, WRITE), 결재는 (PRD_PRICE_CHANGE, APPROVE) 권한이 필요하고(IM-149 재확인 A),
 * 종료 변경(IM-158 A~IM-165 A)도 같은 권한이고, 대상 가격 행 스타일의 브랜드로 범위를 본다.
 * 대상 스타일의 브랜드가 담당 범위 안이어야 한다(상위 브랜드 담당이면 그 라인 포함, 전체 담당은 통과, IM-149 A). 목록은 권한만 본다.
 * 목록·상세 조회는 (PRD_PRICE_CHANGE, READ)이라 가격 결재 역할도 볼 수 있다 (AD-39 A, 구현 IM-313 A).
 * 쓰기 작업마다 관리자 작업 로그 1행을 남긴다. 거절된 요청과 엑셀 검사는 남기지 않는다 (SY-7 A, STB-85).
 */
@RestController
@RequestMapping("/api/admin")
public class AdminPriceController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final PriceChangeService prices;
    private final PriceUploadService uploads;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminPriceController(PriceChangeService prices, PriceUploadService uploads, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.actionLog = actionLog;
        this.clock = clock;
        this.prices = prices;
        this.uploads = uploads;
        this.authz = authz;
    }

    public record LineRequest(@NotBlank String priceRowTypeCd, @NotNull Long styleId, Long styleColorId, Long skuId, @NotNull BigDecimal amount,
                              @NotNull LocalDateTime applyStartAt, LocalDateTime applyEndAt, @NotBlank String priceChangeReasonCd) {}

    /** 종료 변경 한 줄: 대상 가격 이력 ID, 새 종료 일시, 사유, 상세, 재요청 원래 종료 변경 행 (IM-159 A, IM-162 A) */
    public record EndChangeRequest(@NotNull Long priceHistId, @NotNull LocalDateTime newApplyEndAt, @NotBlank String reasonCd, String reasonCn,
                                   Long retryOfEndChangeId) {}

    /** lines와 endChanges 중 하나 이상 (IM-159 A) */
    public record CreateRequest(@NotBlank String title, String desc, List<@Valid LineRequest> lines, Map<Long, String> overlapChoices,
                                List<@Valid EndChangeRequest> endChanges) {}

    public record CommentRequest(String comment) {}

    public record WithdrawRequest(@NotBlank String reasonCd, String reasonCn) {}

    @Transactional
    @PostMapping("/price-change-requests")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "WRITE")
    public ResponseEntity<Created> create(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @Valid @RequestBody CreateRequest body) {
        List<LineRequest> ls = body.lines() == null ? List.of() : body.lines();
        List<EndChangeRequest> es = body.endChanges() == null ? List.of() : body.endChanges();
        authz.requireBrands(p.adminUserId(), prices.brandsOfCreate(ls.stream().map(LineRequest::styleId).toList(),
                es.stream().map(EndChangeRequest::priceHistId).toList()));
        List<Line> lines = ls.stream().map(l -> new Line(l.priceRowTypeCd(), l.styleId(), l.styleColorId(), l.skuId(), l.amount(),
                l.applyStartAt(), l.applyEndAt(), l.priceChangeReasonCd())).toList();
        List<EndChange> ends = es.stream().map(e -> new EndChange(e.priceHistId(), e.newApplyEndAt(), e.reasonCd(), e.reasonCn(), e.retryOfEndChangeId())).toList();
        Created r = prices.create(p.adminUserId(), new CreateInput(body.title(), body.desc(), lines, body.overlapChoices(), ends));
        log(p, req, "CREATE", "PRD_PRICE_CHANGE_REQUEST", prices.requestId(r.requestNo()), "가격 변경 요청", "요청번호", r.requestNo());
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    // ---- 엑셀 일괄 업로드 (구현 IM-773 A~IM-781 A): 양식 → 검사 → 저장, 파일 하나 = 요청 하나

    @GetMapping("/price-change-requests/excel-template")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "WRITE")
    public ResponseEntity<byte[]> excelTemplate() {
        return AdminWarehouseSetupController.excel("price-change-template.xlsx", uploads.template());
    }

    /** 검사 (IM-777 A): 줄 오류와 저장하면 생길 판정 미리 보기. 저장하지 않는다. overlapChoices는 JSON 글자 {"품번":"EXCLUDE"} */
    @PostMapping("/price-change-requests/excel/check")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "WRITE")
    public PriceUploadService.Check excelCheck(@AuthenticationPrincipal AdminPrincipal p, @RequestPart("file") MultipartFile file,
                                               @RequestParam(required = false) String title,
                                               @RequestParam(required = false) String overlapChoices) throws IOException {
        PriceUploadService.Parsed parsed = uploads.parse(file.getBytes());
        authz.requireBrands(p.adminUserId(), prices.brandsOfStyles(parsed.styleIdList()));
        return uploads.check(p.adminUserId(), parsed, title, choices(overlapChoices));
    }

    /** 저장 (IM-778 A, IM-779 A): 겹치면 409 + overlaps(품번), 다시 보낼 때 overlapChoices */
    @Transactional
    @PostMapping("/price-change-requests/excel")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "WRITE")
    public ResponseEntity<PriceUploadService.Saved> excelSave(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestPart("file") MultipartFile file,
                                                              @RequestParam String title, @RequestParam(required = false) String desc,
                                                              @RequestParam(required = false) String overlapChoices) throws IOException {
        byte[] bytes = file.getBytes();
        PriceUploadService.Parsed parsed = uploads.parse(bytes);
        authz.requireBrands(p.adminUserId(), prices.brandsOfStyles(parsed.styleIdList()));
        PriceUploadService.Saved r = uploads.save(p.adminUserId(), bytes, parsed, title, desc, choices(overlapChoices));
        log(p, req, "BULK_UPLOAD", "PRD_PRICE_CHANGE_REQUEST", prices.requestId(r.created().requestNo()), "가격 변경 엑셀 요청", "요청번호", r.created().requestNo(), "줄수", r.lineCnt());
        return ResponseEntity.status(HttpStatus.CREATED).body(r);
    }

    /** 원본 파일 내려받기 (조회 권한 + 담당 브랜드). 화면 입력 요청이면 404 */
    @GetMapping("/price-change-requests/{requestNo}/upload-file")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "READ")
    public ResponseEntity<byte[]> uploadFile(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String requestNo) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfRequest(requestNo));
        Map<String, Object> f = uploads.uploadFile(requestNo);
        if (f == null) return ResponseEntity.notFound().build();
        return AdminWarehouseSetupController.excel((String) f.get("name"), (byte[]) f.get("bytes"));
    }

    private static Map<String, String> choices(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return JSON.readValue(json, new TypeReference<Map<String, String>>() {});
        } catch (RuntimeException e) {
            throw new com.shop.common.web.BusinessException(com.shop.common.web.ErrorCode.PRICE_REQUEST_INVALID, "겹침 처리 선택은 {\"품번\":\"EXCLUDE\"} 모양의 JSON입니다.");
        }
    }

    /** 목록 (IM-627 A): 담당 브랜드 범위로 거름, status = ACTIVE(기본)·WITHDRAWN·ALL, waitingForMe = 내가 결재할 것 */
    @GetMapping("/price-change-requests")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "READ")
    public PriceChangeService.Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(defaultValue = "ACTIVE") String status,
                                        @RequestParam(required = false) String approvalStatusCd,
                                        @RequestParam(defaultValue = "false") boolean waitingForMe,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
                                        @RequestParam(required = false) String styleNo,
                                        @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return prices.list(p.adminUserId(), status, approvalStatusCd, waitingForMe, from, to, styleNo, page, size);
    }

    /** 스타일 가격 행 (IM-628 A): 상품 상세 가격 구역과 요청 만들기가 같이 씀. 상품 조회 권한 + 담당 브랜드 */
    @GetMapping("/styles/{styleId}/prices")
    @AdminPermission(menu = "PRD_STYLE", action = "READ")
    public List<Map<String, Object>> stylePrices(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long styleId) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfStyles(List.of(styleId)));
        return prices.stylePrices(styleId);
    }

    @GetMapping("/price-change-requests/{requestNo}")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String requestNo) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfRequest(requestNo));
        return prices.detail(requestNo);
    }

    @Transactional
    @PostMapping("/price-change-requests/{requestNo}/approve")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "APPROVE")
    public Decided approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String requestNo, @RequestBody(required = false) CommentRequest body) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfRequest(requestNo));
        Decided r = prices.approve(p.adminUserId(), requestNo, body == null ? null : body.comment());
        log(p, req, "APPROVE", "PRD_PRICE_CHANGE_REQUEST", prices.requestId(requestNo), "가격 변경 승인", "요청번호", requestNo);
        return r;
    }

    @PostMapping("/price-change-requests/{requestNo}/reject")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "APPROVE")
    public Decided reject(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String requestNo, @RequestBody CommentRequest body) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfRequest(requestNo));
        Decided r = prices.reject(p.adminUserId(), requestNo, body.comment());
        log(p, req, "REJECT", "PRD_PRICE_CHANGE_REQUEST", prices.requestId(requestNo), "가격 변경 반려", "요청번호", requestNo);
        return r;
    }

    @PostMapping("/price-change-requests/{requestNo}/withdraw")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "WRITE")
    public Withdrawn withdrawRequest(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String requestNo, @Valid @RequestBody WithdrawRequest body) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfRequest(requestNo));
        Withdrawn r = prices.withdrawRequest(p.adminUserId(), requestNo, body.reasonCd(), body.reasonCn());
        log(p, req, "STATUS_CHANGE", "PRD_PRICE_CHANGE_REQUEST", prices.requestId(requestNo), "가격 변경 요청 철회", "요청번호", requestNo, "사유코드", body.reasonCd());
        return r;
    }

    @PostMapping("/price-hists/{priceHistId}/withdraw")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "WRITE")
    public Withdrawn withdrawRow(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long priceHistId, @Valid @RequestBody WithdrawRequest body) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfHist(priceHistId));
        Withdrawn r = prices.withdrawRow(p.adminUserId(), priceHistId, body.reasonCd(), body.reasonCn());
        log(p, req, "STATUS_CHANGE", "PRD_PRICE_HIST", priceHistId, "예약 가격 철회", "요청번호", r.requestNo(), "사유코드", body.reasonCd());
        return r;
    }

    /** 종료 변경 행 단위 철회 (IM-163 A) */
    @PostMapping("/price-end-changes/{priceApplyEndChangeId}/withdraw")
    @AdminPermission(menu = "PRD_PRICE_CHANGE", action = "WRITE")
    public EndChangeWithdrawn withdrawEndChange(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long priceApplyEndChangeId,
                                                @Valid @RequestBody WithdrawRequest body) {
        authz.requireBrands(p.adminUserId(), prices.brandsOfEndChange(priceApplyEndChangeId));
        EndChangeWithdrawn r = prices.withdrawEndChange(p.adminUserId(), priceApplyEndChangeId, body.reasonCd(), body.reasonCn());
        log(p, req, "STATUS_CHANGE", "PRD_PRICE_APPLY_END_CHANGE", priceApplyEndChangeId, "종료 변경 철회", "요청번호", r.requestNo(), "사유코드", body.reasonCd());
        return r;
    }

    /** 관리자 작업 로그 1행 (SY-7 A, STB-85). more는 이름과 값의 짝, 값이 없으면 뺀다. 직접 적은 글(사유 상세, 의견)은 개인정보가 섞일 수 있어 넣지 않는다 */
    private void log(AdminPrincipal p, HttpServletRequest req, String type, String table, long id, String work, Object... more) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", work);
        for (int i = 0; i < more.length; i += 2) if (more[i + 1] != null) ref.put((String) more[i], more[i + 1]);
        actionLog.write(p.adminUserId(), type, "PRD_PRICE_CHANGE", req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock), table, id);
    }
}
