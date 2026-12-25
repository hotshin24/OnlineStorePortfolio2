package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.sourcing.service.SourcingFiles;
import com.shop.sourcing.service.SourcingQueryService.Page;
import com.shop.warehouse.service.ReceiptInspectionService;
import com.shop.warehouse.service.ReceiptQueryService;
import com.shop.warehouse.service.ReceiptService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 생산 입고와 검수 관리자 API (4차 핵심, 창고 WC-140 B~WC-157 A, 관리자 AD-35 A). 메뉴 SCM_WAREHOUSE_WORK, 담당 창고만.
 * 처리 대기 물건을 받을지는 생산 담당이 정한다: 발주 등록 권한 SCM_PURCHASE_ORDER WRITE (WC-148 A). 생산 담당은 담당 창고가 없어 창고 범위 대신 그 권한만 본다.
 * 입고 등록과 완료는 따로 부르는 API다. 완료를 두 번 불러도 한 번만 반영되고 두 번째는 applied = false다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminReceiptController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record Register(long warehouseId, List<Long> inboundPlanIds, LocalDate expectedArrivalDt, LocalDateTime targetAt, Long responsibleAdminUserId) {}

    public record Arrive(long rowVer, LocalDateTime arrivedAt, Integer arrivedBoxCnt, String incomingWaybillNo) {}

    public record Count(long rowVer, List<ReceiptService.Counted> lines, List<ReceiptService.Extra> extras) {}

    public record VerReason(long rowVer, String reason) {}

    public record Decide(boolean accept) {}

    public record Correct(String reason, List<ReceiptService.Corrected> lines) {}

    public record InspectionRegister(LocalDateTime targetAt, Long responsibleAdminUserId) {}

    public record InspectionSave(long rowVer, List<ReceiptInspectionService.Checked> lines) {}

    public record Ver(long rowVer) {}

    public record InspectionCorrect(String reason, List<ReceiptInspectionService.Corrected> lines) {}

    private final ReceiptService receipts;
    private final ReceiptInspectionService inspections;
    private final ReceiptQueryService queries;
    private final SourcingFiles files;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminReceiptController(ReceiptService receipts, ReceiptInspectionService inspections, ReceiptQueryService queries, SourcingFiles files, AdminAuthorization authz,
                                  ActionLogWriter actionLog, Clock clock) {
        this.receipts = receipts;
        this.inspections = inspections;
        this.queries = queries;
        this.files = files;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 입고

    /** 도착 예정: 확정한 발주의 아직 다 받지 않은 예정 */
    @GetMapping("/receipts/expected")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "READ")
    public List<Map<String, Object>> expected(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String orderNo) {
        return queries.expected(warehouses(p), orderNo);
    }

    /** stage: OPEN(처음 값) | WAITING | IN_PROGRESS | INSPECTION(검수가 남음) | COMPLETED | CANCELED | ALL */
    @GetMapping("/receipts")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "READ")
    public Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String receiptNo, @RequestParam(required = false) String orderNo,
                     @RequestParam(required = false) Long warehouseId, @RequestParam(defaultValue = "OPEN") String stage, @RequestParam(defaultValue = "false") boolean pendingOnly,
                     @RequestParam(defaultValue = "false") boolean noticeSoon, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return queries.list(receiptNo, orderNo, warehouseId, stage, pendingOnly, noticeSoon, warehouses(p), page, size);
    }

    @GetMapping("/receipts/{receiptNo}")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "READ")
    public Map<String, Object> receipt(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String receiptNo) {
        require(p, receiptNo);
        return view(p, receiptNo);
    }

    @PostMapping("/receipts")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public ResponseEntity<Map<String, Object>> register(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody Register b) {
        authz.requireWarehouses(p.adminUserId(), List.of(b.warehouseId()));
        String no = receipts.register(b.warehouseId(), b.inboundPlanIds(), b.expectedArrivalDt(), b.targetAt(), b.responsibleAdminUserId());
        return ResponseEntity.status(HttpStatus.CREATED).body(done(p, req, "CREATE", no, "입고 등록"));
    }

    @PostMapping("/receipts/{receiptNo}/arrive")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> arrive(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String receiptNo, @RequestBody Arrive b) {
        require(p, receiptNo);
        receipts.arrive(receiptNo, b.rowVer(), b.arrivedAt(), b.arrivedBoxCnt(), b.incomingWaybillNo());
        return done(p, req, "STATUS_CHANGE", receiptNo, "도착");
    }

    @PutMapping("/receipts/{receiptNo}/count")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> count(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String receiptNo, @RequestBody Count b) {
        require(p, receiptNo);
        receipts.count(receiptNo, b.rowVer(), b.lines(), b.extras());
        return done(p, req, "UPDATE", receiptNo, "센 수량 저장");
    }

    @PostMapping("/receipts/{receiptNo}/cancel")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> cancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String receiptNo, @RequestBody VerReason b) {
        require(p, receiptNo);
        receipts.cancel(receiptNo, b.rowVer(), b.reason());
        return done(p, req, "STATUS_CHANGE", receiptNo, "입고 취소");
    }

    /** 입고 완료. 하도급 적용 발주가 있으면 수령증명서 PDF와 발급 일시가 필수. 이미 완료했으면 applied = false */
    @PostMapping("/receipts/{receiptNo}/complete")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> complete(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String receiptNo, @RequestParam long rowVer,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime certificateIssuedAt,
                                        @RequestPart(value = "certificate", required = false) MultipartFile certificate) throws IOException {
        require(p, receiptNo);
        boolean applied = receipts.complete(receiptNo, rowVer, certificateIssuedAt, bytes(certificate));
        Map<String, Object> v = applied ? done(p, req, "STATUS_CHANGE", receiptNo, "입고 완료") : view(p, receiptNo);
        v.put("applied", applied);
        return v;
    }

    /** 처리 대기 줄을 받거나(새 입고가 생김) 돌려보냄 */
    @PostMapping("/receipt-lines/{lineId}/decide")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> decide(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long lineId, @RequestBody Decide b) {
        String no = queries.receiptNoOfLine(lineId);
        Long brand = queries.brandOfLine(lineId);   // 받을지는 발주 쪽이 정한다. 창고가 아니라 담당 브랜드를 본다
        if (brand != null) authz.requireBrands(p.adminUserId(), List.of(brand));
        String created = receipts.decide(p.adminUserId(), lineId, b.accept());
        log(p, req, "STATUS_CHANGE", "SCM_PURCHASE_ORDER", "SCM_RECEIPT_LINE", lineId, "작업", b.accept() ? "처리 대기 물건을 받기로 함" : "처리 대기 물건을 돌려보내기로 함", "입고", no);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("receiptNo", no);
        m.put("createdReceiptNo", created);
        return m;
    }

    @PostMapping("/receipts/{receiptNo}/correct")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> correct(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String receiptNo, @RequestBody Correct b) {
        require(p, receiptNo);
        String no = receipts.correct(receiptNo, b.reason(), b.lines());
        return done(p, req, "UPDATE", receiptNo, "입고 정정 " + no);
    }

    /** 검사 결과 통지 (하도급법 9조 2항) */
    @PostMapping("/receipts/{receiptNo}/inspection-notice")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> notice(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String receiptNo,
                                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime notifiedAt, @RequestPart("file") MultipartFile file) throws IOException {
        require(p, receiptNo);
        inspections.notifyResult(receiptNo, notifiedAt, bytes(file));
        return done(p, req, "UPDATE", receiptNo, "검사 결과 통지 기록");
    }

    @GetMapping("/receipts/{receiptNo}/certificate")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "READ")
    public ResponseEntity<byte[]> certificate(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String receiptNo) {
        require(p, receiptNo);
        return AdminSourcingController.pdf(files.read(queries.certificatePath(receiptNo)), receiptNo + "_certificate");
    }

    @GetMapping("/receipts/{receiptNo}/inspection-notice")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "READ")
    public ResponseEntity<byte[]> noticeFile(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String receiptNo) {
        require(p, receiptNo);
        return AdminSourcingController.pdf(files.read(queries.noticePath(receiptNo)), receiptNo + "_notice");
    }

    // ---------------------------------------------------------------- 검수

    @PostMapping("/receipts/{receiptNo}/inspections")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public ResponseEntity<Map<String, Object>> startInspection(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String receiptNo, @RequestBody InspectionRegister b) {
        require(p, receiptNo);
        String no = inspections.register(receiptNo, b.targetAt(), b.responsibleAdminUserId());
        return ResponseEntity.status(HttpStatus.CREATED).body(inspected(p, req, "CREATE", no, "검수 등록"));
    }

    @GetMapping("/receipt-inspections/{inspectionNo}")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "READ")
    public Map<String, Object> inspection(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String inspectionNo) {
        requireInspection(p, inspectionNo);
        return queries.inspection(inspectionNo, can(p, "SCM_WAREHOUSE_WORK:WRITE"));
    }

    @PutMapping("/receipt-inspections/{inspectionNo}")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> saveInspection(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String inspectionNo, @RequestBody InspectionSave b) {
        requireInspection(p, inspectionNo);
        inspections.save(inspectionNo, b.rowVer(), b.lines());
        return inspected(p, req, "UPDATE", inspectionNo, "검수 결과 저장");
    }

    @PostMapping("/receipt-inspections/{inspectionNo}/lines/{lineId}/photos")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> addPhoto(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String inspectionNo, @PathVariable long lineId,
                                        @RequestParam(required = false) String defectReasonCd, @RequestPart("file") MultipartFile file) throws IOException {
        requireInspection(p, inspectionNo);
        inspections.addPhoto(p.adminUserId(), inspectionNo, lineId, defectReasonCd, bytes(file));
        return inspected(p, req, "UPDATE", inspectionNo, "불량 사진 올림");
    }

    @GetMapping("/receipt-inspections/{inspectionNo}/lines/{lineId}/photos/{n}")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "READ")
    public ResponseEntity<byte[]> photo(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String inspectionNo, @PathVariable long lineId, @PathVariable int n) {
        requireInspection(p, inspectionNo);
        String path = inspections.photoPath(inspectionNo, lineId, n);
        return ResponseEntity.ok().contentType(path.endsWith(".png") ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG).header("X-Content-Type-Options", "nosniff").body(files.read(path));
    }

    @PostMapping("/receipt-inspections/{inspectionNo}/complete")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> completeInspection(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String inspectionNo, @RequestBody Ver b) {
        requireInspection(p, inspectionNo);
        boolean applied = inspections.complete(inspectionNo, b.rowVer());
        Map<String, Object> v = applied ? inspected(p, req, "STATUS_CHANGE", inspectionNo, "검수 완료") : queries.inspection(inspectionNo, true);
        v.put("applied", applied);
        return v;
    }

    @PostMapping("/receipt-inspections/{inspectionNo}/cancel")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> cancelInspection(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String inspectionNo, @RequestBody VerReason b) {
        requireInspection(p, inspectionNo);
        inspections.cancel(inspectionNo, b.rowVer(), b.reason());
        return inspected(p, req, "STATUS_CHANGE", inspectionNo, "검수 취소");
    }

    @PostMapping("/receipt-inspections/{inspectionNo}/correct")
    @AdminPermission(menu = "SCM_WAREHOUSE_WORK", action = "WRITE")
    public Map<String, Object> correctInspection(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String inspectionNo, @RequestBody InspectionCorrect b) {
        requireInspection(p, inspectionNo);
        String no = inspections.correct(inspectionNo, b.reason(), b.lines());
        return inspected(p, req, "UPDATE", no, "검수 정정 (" + inspectionNo + ")");
    }

    // ---------------------------------------------------------------- 도우미

    private Map<String, Object> view(AdminPrincipal p, String receiptNo) {
        return queries.receipt(receiptNo, can(p, "SCM_WAREHOUSE_WORK:WRITE"), can(p, "SCM_PURCHASE_ORDER:WRITE"));
    }

    private boolean can(AdminPrincipal p, String permission) {
        return authz.permissions(p.adminUserId()).contains(permission);
    }

    /** 담당 창고. 전체 담당이면 null */
    private List<Long> warehouses(AdminPrincipal p) {
        List<Long> w = authz.warehouseScopes(p.adminUserId());
        return w.contains(-1L) ? null : w;
    }

    private void require(AdminPrincipal p, String receiptNo) {
        authz.requireWarehouses(p.adminUserId(), List.of(queries.warehouseOfReceipt(receiptNo)));
    }

    private void requireInspection(AdminPrincipal p, String inspectionNo) {
        authz.requireWarehouses(p.adminUserId(), List.of(queries.warehouseOfInspection(inspectionNo)));
    }

    private static byte[] bytes(MultipartFile f) throws IOException {
        return f == null ? null : f.getBytes();
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, String type, String receiptNo, String what) {
        log(p, req, type, "SCM_WAREHOUSE_WORK", "SCM_RECEIPT", queries.receiptId(receiptNo), "작업", what, "입고", receiptNo);
        return view(p, receiptNo);
    }

    private Map<String, Object> inspected(AdminPrincipal p, HttpServletRequest req, String type, String inspectionNo, String what) {
        log(p, req, type, "SCM_WAREHOUSE_WORK", "SCM_RECEIPT_INSPECTION", queries.inspectionId(inspectionNo), "작업", what, "검수", inspectionNo);
        return queries.inspection(inspectionNo, true);
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, String screen, String table, long id, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        actionLog.write(p.adminUserId(), type, screen, req.getRemoteAddr(), JSON.writeValueAsString(m), LocalDateTime.now(clock), table, id);
    }
}
