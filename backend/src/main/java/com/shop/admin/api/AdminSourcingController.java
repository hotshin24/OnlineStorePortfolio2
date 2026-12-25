package com.shop.admin.api;

import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.PiiQuery;
import com.shop.sourcing.mapper.SourcingMapper.ChangeFilter;
import com.shop.sourcing.mapper.SourcingMapper.OrderFilter;
import com.shop.sourcing.mapper.SourcingMapper.SupplierFilter;
import com.shop.sourcing.service.PurchaseOrderChangeService;
import com.shop.sourcing.service.PurchaseOrderChangeService.ChangeForm;
import com.shop.sourcing.service.PurchaseOrderService;
import com.shop.sourcing.service.PurchaseOrderService.OrderForm;
import com.shop.sourcing.service.PurchaseOrderService.TermsForm;
import com.shop.sourcing.service.SourcingFiles;
import com.shop.sourcing.service.SourcingQueryService;
import com.shop.sourcing.service.SourcingQueryService.Page;
import com.shop.sourcing.service.SupplierService;
import com.shop.sourcing.service.SupplierService.Contact;
import com.shop.sourcing.service.SupplierService.NewVendor;
import com.shop.sourcing.service.SupplierService.Terms;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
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
 * 협력사와 생산 발주 관리자 API (4차 핵심, 생산·소싱 WC-201 A~, 관리자 AD-34 A).
 * 협력사는 메뉴 SCM_SUPPLIER, 발주와 발주 변경은 SCM_PURCHASE_ORDER. 발주는 상품 브랜드가 담당 범위 안이어야 한다(목록은 범위로 거름).
 * 바꾸는 작업마다 작업 로그 1행. 협력사 연락처 원문만 개인정보라 가림 해제가 접속 기록을 남긴다. 상세의 연락처는 가린 값이다.
 */
@RestController
@RequestMapping("/api/admin")
public class AdminSourcingController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record SupplierCreate(Long externalVendorId, NewVendor vendor, Terms terms, List<Contact> contacts) {}

    public record SupplierEdit(long rowVer, Terms terms, String evaluationGradeCd, LocalDate evaluatedDt, List<Contact> contacts) {}

    public record TradeStatus(long rowVer, String tradeStatusCd, String reason, LocalDate tradeEndDt) {}

    public record OrderEdit(long rowVer, OrderForm order) {}

    public record Ver(long rowVer) {}

    public record VerReason(long rowVer, String reason) {}

    public record Reason(String reason) {}

    public record Sign(LocalDateTime companySignedAt, LocalDateTime supplierSignedAt, LocalDateTime supplierReceivedAt, String reason) {}

    /** change와 terms 가운데 바꿀 것만 */
    public record ChangeEdit(ChangeForm change, TermsForm terms) {}

    public record Agree(LocalDateTime agreedAt) {}

    private final SupplierService suppliers;
    private final PurchaseOrderService orders;
    private final PurchaseOrderChangeService changes;
    private final SourcingQueryService queries;
    private final SourcingFiles files;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final PiiAccessLogger accessLog;
    private final Clock clock;

    public AdminSourcingController(SupplierService suppliers, PurchaseOrderService orders, PurchaseOrderChangeService changes, SourcingQueryService queries, SourcingFiles files,
                                   AdminAuthorization authz, ActionLogWriter actionLog, PiiAccessLogger accessLog, Clock clock) {
        this.suppliers = suppliers;
        this.orders = orders;
        this.changes = changes;
        this.queries = queries;
        this.files = files;
        this.authz = authz;
        this.actionLog = actionLog;
        this.accessLog = accessLog;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 협력사

    @GetMapping("/suppliers")
    @AdminPermission(menu = "SCM_SUPPLIER", action = "READ")
    public Page supplierList(SupplierFilter f, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return queries.suppliers(f, page, size);
    }

    /** 아직 협력사로 등록하지 않은 생산 협력사 업체 */
    @GetMapping("/suppliers/vendor-candidates")
    @AdminPermission(menu = "SCM_SUPPLIER", action = "WRITE")
    public List<Map<String, Object>> vendorCandidates() {
        return queries.vendorCandidates();
    }

    @GetMapping("/suppliers/{id}")
    @AdminPermission(menu = "SCM_SUPPLIER", action = "READ")
    public Map<String, Object> supplier(@PathVariable long id) {
        return suppliers.detail(id);
    }

    @PostMapping("/suppliers")
    @AdminPermission(menu = "SCM_SUPPLIER", action = "WRITE")
    public ResponseEntity<Map<String, Object>> createSupplier(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody SupplierCreate b) {
        long id = suppliers.create(p.adminUserId(), b.externalVendorId(), b.vendor(), b.terms(), b.contacts());
        log(p, req, "CREATE", "SCM_SUPPLIER", "SCM_SUPPLIER", id, "작업", "협력사 등록");
        return ResponseEntity.status(HttpStatus.CREATED).body(suppliers.detail(id));
    }

    @PutMapping("/suppliers/{id}")
    @AdminPermission(menu = "SCM_SUPPLIER", action = "WRITE")
    public Map<String, Object> editSupplier(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody SupplierEdit b) {
        suppliers.edit(id, b.rowVer(), b.terms(), b.evaluationGradeCd(), b.evaluatedDt(), b.contacts());
        log(p, req, "UPDATE", "SCM_SUPPLIER", "SCM_SUPPLIER", id, "작업", "협력사 수정", "연락처 수정", b.contacts() != null);
        if (b.contacts() != null) accessLog.success(req, p.adminUserId(), p.adminSessionId(), "UPDATE", "SCM_SUPPLIER", PiiAccessLogger.Subject.supplier(id), null, 1);
        return suppliers.detail(id);
    }

    @PostMapping("/suppliers/{id}/trade-status")
    @AdminPermission(menu = "SCM_SUPPLIER", action = "WRITE")
    public Map<String, Object> tradeStatus(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody TradeStatus b) {
        suppliers.changeTradeStatus(id, b.rowVer(), b.tradeStatusCd(), b.reason(), b.tradeEndDt());
        log(p, req, "STATUS_CHANGE", "SCM_SUPPLIER", "SCM_SUPPLIER", id, "작업", "거래 상태 변경", "상태", b.tradeStatusCd());
        return suppliers.detail(id);
    }

    /** 담당자 연락처 원문 */
    @PostMapping("/suppliers/{id}/contacts/unmask")
    @AdminPermission(menu = "SCM_SUPPLIER", action = "PII_UNMASK")
    @PiiQuery(type = "UNMASK")
    public List<Contact> unmaskContacts(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        suppliers.requireExists(id);
        List<Contact> c = suppliers.contacts(id);
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "UNMASK", "SCM_SUPPLIER", PiiAccessLogger.Subject.supplier(id), null, c.size());
        return c;
    }

    // ---------------------------------------------------------------- 발주

    /** status: OPEN(처음 값, 끝나지 않은 것) | 상태 값 | ALL */
    @GetMapping("/purchase-orders")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "READ")
    public Page orderList(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String orderNo, @RequestParam(required = false) String styleNo,
                          @RequestParam(required = false) Long supplierId, @RequestParam(defaultValue = "OPEN") String status,
                          @RequestParam(required = false) LocalDate dueFrom, @RequestParam(required = false) LocalDate dueTo,
                          @RequestParam(defaultValue = "false") boolean waitingForMe, @RequestParam(defaultValue = "false") boolean mine,
                          @RequestParam(defaultValue = "false") boolean overdue,
                          @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        Long me = waitingForMe || mine ? p.adminUserId() : null;
        return queries.orders(filter(p, orderNo, styleNo, supplierId, status, dueFrom, dueTo, waitingForMe, overdue, me), page, size);
    }

    private OrderFilter filter(AdminPrincipal p, String orderNo, String styleNo, Long supplierId, String status, LocalDate dueFrom, LocalDate dueTo,
                               boolean waiting, boolean overdue, Long me) {
        return new OrderFilter(orderNo, styleNo, supplierId, "ALL".equals(status) ? null : status, dueFrom, dueTo, me, waiting, overdue, brands(p), queries.today());
    }

    /** 발주할 상품과 사이즈, 고시 제조국 */
    @GetMapping("/purchase-orders/styles/{styleNo}")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> orderStyle(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String styleNo) {
        requireStyle(p, styleNo);
        return queries.style(styleNo);
    }

    @GetMapping("/purchase-orders/{orderNo}")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "READ")
    public Map<String, Object> order(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String orderNo) {
        require(p, orderNo);
        return view(p, orderNo);
    }

    @PostMapping("/purchase-orders")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public ResponseEntity<Map<String, Object>> createOrder(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody OrderForm b) {
        requireStyle(p, b.styleNo());
        String no = orders.create(p.adminUserId(), b);
        logOrder(p, req, "CREATE", no, "발주 작성");
        return ResponseEntity.status(HttpStatus.CREATED).body(view(p, no));
    }

    @PutMapping("/purchase-orders/{orderNo}")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> editOrder(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo, @RequestBody OrderEdit b) {
        require(p, orderNo);
        requireStyle(p, b.order().styleNo());
        orders.edit(p.adminUserId(), orderNo, b.rowVer(), b.order());
        return done(p, req, "UPDATE", orderNo, "발주 수정");
    }

    @PostMapping("/purchase-orders/{orderNo}/document")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> uploadDocument(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo, @RequestPart("file") MultipartFile file) throws IOException {
        require(p, orderNo);
        orders.putFile(p.adminUserId(), orderNo, file.getBytes());
        return done(p, req, "UPDATE", orderNo, "발주서 파일 올림");
    }

    @GetMapping("/purchase-orders/{orderNo}/documents/{ver}/file")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "READ")
    public ResponseEntity<byte[]> documentFile(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String orderNo, @PathVariable int ver) {
        require(p, orderNo);
        return pdf(files.read(queries.documentPath(orderNo, ver)), orderNo + "_v" + ver);
    }

    @PostMapping("/purchase-orders/{orderNo}/submit")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> submit(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo, @RequestBody Ver b) {
        require(p, orderNo);
        orders.submit(p.adminUserId(), orderNo, b.rowVer());
        return done(p, req, "STATUS_CHANGE", orderNo, "결재 올림");
    }

    @PostMapping("/purchase-orders/{orderNo}/withdraw")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> withdraw(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo, @RequestBody Ver b) {
        require(p, orderNo);
        orders.withdraw(p.adminUserId(), orderNo, b.rowVer());
        return done(p, req, "STATUS_CHANGE", orderNo, "결재 거둠");
    }

    @PostMapping("/purchase-orders/{orderNo}/send-back")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "APPROVE")
    public Map<String, Object> sendBack(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo, @RequestBody VerReason b) {
        require(p, orderNo);
        orders.sendBack(p.adminUserId(), orderNo, b.rowVer(), b.reason());
        return done(p, req, "REJECT", orderNo, "결재 돌려보냄");
    }

    @PostMapping("/purchase-orders/{orderNo}/confirm")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "APPROVE")
    public Map<String, Object> confirm(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo, @RequestBody Ver b) {
        require(p, orderNo);
        orders.confirm(p.adminUserId(), orderNo, b.rowVer());
        return done(p, req, "APPROVE", orderNo, "발주 확정");
    }

    @PostMapping("/purchase-orders/{orderNo}/cancel")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> cancelOrder(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo, @RequestBody VerReason b) {
        require(p, orderNo);
        orders.cancel(p.adminUserId(), orderNo, b.rowVer(), b.reason());
        return done(p, req, "STATUS_CHANGE", orderNo, "확정 전 발주 취소");
    }

    @PostMapping("/purchase-orders/{orderNo}/documents/{ver}/sign")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> sign(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo, @PathVariable int ver, @RequestBody Sign b) {
        require(p, orderNo);
        orders.sign(orderNo, ver, b.companySignedAt(), b.supplierSignedAt(), b.supplierReceivedAt(), b.reason());
        log(p, req, "UPDATE", "SCM_PURCHASE_ORDER", "SCM_PURCHASE_ORDER", queries.orderId(orderNo), "작업", "발주서 서명·수신 기록", "발주", orderNo, "판", ver, "까닭", b.reason());
        return view(p, orderNo);
    }

    // ---------------------------------------------------------------- 발주 변경

    /** 결재할 변경 (처음 값). mineToApprove=false면 상태 조건으로 */
    @GetMapping("/purchase-order-changes")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "READ")
    public List<Map<String, Object>> changeList(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String status, @RequestParam(defaultValue = "true") boolean waitingForMe) {
        return queries.changes(new ChangeFilter(null, status, waitingForMe ? p.adminUserId() : null, brands(p)));
    }

    @PostMapping("/purchase-orders/{orderNo}/changes")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public ResponseEntity<Map<String, Object>> createChange(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String orderNo, @RequestBody ChangeForm b) {
        require(p, orderNo);
        long id = changes.register(p.adminUserId(), orderNo, b);
        logChange(p, req, "CREATE", id, orderNo, "발주 변경 요청");
        return ResponseEntity.status(HttpStatus.CREATED).body(view(p, orderNo));
    }

    @PutMapping("/purchase-order-changes/{id}")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> editChange(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody ChangeEdit b) {
        String no = requireChange(p, id);
        changes.edit(p.adminUserId(), id, b.change(), b.terms());
        logChange(p, req, "UPDATE", id, no, "발주 변경 수정");
        return view(p, no);
    }

    @PostMapping("/purchase-order-changes/{id}/document")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> uploadChangeDocument(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestPart("file") MultipartFile file) throws IOException {
        String no = requireChange(p, id);
        changes.putFile(p.adminUserId(), id, file.getBytes());
        logChange(p, req, "UPDATE", id, no, "변경 발주서 파일 올림");
        return view(p, no);
    }

    @PostMapping("/purchase-order-changes/{id}/agree")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> agree(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Agree b) {
        String no = requireChange(p, id);
        changes.agree(id, b.agreedAt());
        logChange(p, req, "STATUS_CHANGE", id, no, "협력사 합의 기록");
        return view(p, no);
    }

    /** 결재와 반영을 한 번에 */
    @PostMapping("/purchase-order-changes/{id}/approve")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "APPROVE")
    public Map<String, Object> approveChange(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        String no = requireChange(p, id);
        changes.approve(p.adminUserId(), id);
        logChange(p, req, "APPROVE", id, no, "발주 변경 결재와 반영");
        return view(p, no);
    }

    @PostMapping("/purchase-order-changes/{id}/reject")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "APPROVE")
    public Map<String, Object> rejectChange(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Reason b) {
        String no = requireChange(p, id);
        changes.reject(p.adminUserId(), id, b.reason());
        logChange(p, req, "REJECT", id, no, "발주 변경 반려");
        return view(p, no);
    }

    // ---------------------------------------------------------------- 도우미

    private Map<String, Object> view(AdminPrincipal p, String orderNo) {
        List<String> perms = authz.permissions(p.adminUserId());
        return queries.order(orderNo, p.adminUserId(), perms.contains("SCM_PURCHASE_ORDER:WRITE"), perms.contains("SCM_PURCHASE_ORDER:APPROVE"));
    }

    /** 담당 브랜드. 전체 담당이면 null */
    private List<Long> brands(AdminPrincipal p) {
        List<Long> b = authz.brandScopes(p.adminUserId());
        return b.contains(-1L) ? null : b;
    }

    private void require(AdminPrincipal p, String orderNo) {
        Long b = queries.brandOfOrder(orderNo);
        if (b != null) authz.requireBrands(p.adminUserId(), List.of(b));
    }

    private void requireStyle(AdminPrincipal p, String styleNo) {
        Long b = queries.brandOfStyle(styleNo);
        if (b != null) authz.requireBrands(p.adminUserId(), List.of(b));
    }

    private String requireChange(AdminPrincipal p, long changeId) {
        String no = queries.orderNoOfChange(changeId);
        require(p, no);
        return no;
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, String type, String orderNo, String what) {
        logOrder(p, req, type, orderNo, what);
        return view(p, orderNo);
    }

    private void logOrder(AdminPrincipal p, HttpServletRequest req, String type, String orderNo, String what) {
        log(p, req, type, "SCM_PURCHASE_ORDER", "SCM_PURCHASE_ORDER", queries.orderId(orderNo), "작업", what, "발주", orderNo);
    }

    private void logChange(AdminPrincipal p, HttpServletRequest req, String type, long changeId, String orderNo, String what) {
        log(p, req, type, "SCM_PURCHASE_ORDER", "SCM_PURCHASE_ORDER_CHANGE", changeId, "작업", what, "발주", orderNo);
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, String screen, String table, long id, Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) if (kv[i + 1] != null) m.put((String) kv[i], kv[i + 1]);
        actionLog.write(p.adminUserId(), type, screen, req.getRemoteAddr(), JSON.writeValueAsString(m), LocalDateTime.now(clock), table, id);
    }

    static ResponseEntity<byte[]> pdf(byte[] body, String name) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + ".pdf\"")
                .header("X-Content-Type-Options", "nosniff").body(body);
    }
}
