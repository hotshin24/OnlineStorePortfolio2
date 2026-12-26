package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.mapper.VendorReturnMapper.Filter;
import com.shop.payable.service.VendorReturnService;
import com.shop.payable.service.VendorReturnService.Notice;
import com.shop.payable.service.VendorReturnService.ReturnForm;
import com.shop.sourcing.service.SourcingQueryService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 업체 반품·차감 관리자 API (4차, WC-411 A). 발주 메뉴 SCM_PURCHASE_ORDER를 함께 쓰고 담당 브랜드만 다룬다.
 * 창고가 내보내는 일은 물류가 한다: AdminVendorReturnCarryOutController.
 */
@RestController
@RequestMapping("/api/admin/vendor-returns")
public class AdminVendorReturnController {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MENU = "SCM_PURCHASE_ORDER", PAYMENT_READ = "SCM_SUPPLIER_PAYMENT:READ";
    private static final Set<String> STATUSES = Set.of("OPEN", "ALL", "DRAFT", "APPROVED", "CARRIED_OUT", "COMPLETED", "CANCELED");

    public record Agree(long rowVer, LocalDateTime agreedAt) {}

    public record VerReason(long rowVer, String reason) {}

    public record Received(long rowVer, Integer receivedQty, LocalDateTime receivedAt, String resolution) {}

    private final VendorReturnService returns;
    private final SourcingQueryService orders;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminVendorReturnController(VendorReturnService returns, SourcingQueryService orders, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.returns = returns;
        this.orders = orders;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    /** status: OPEN(처음 값, 끝나지 않은 것) | ALL | 상태 값 */
    @GetMapping
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "READ")
    public Map<String, Object> list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String no, @RequestParam(required = false) Long supplierId,
                                    @RequestParam(required = false) String purchaseOrderNo, @RequestParam(defaultValue = "OPEN") String status, @RequestParam(defaultValue = "false") boolean waitingForMe,
                                    @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        if (!STATUSES.contains(status) || page < 1 || size < 1 || size > 100) throw new BusinessException(ErrorCode.INVALID_REQUEST, "조회 조건이 틀렸습니다.");
        return returns.list(new Filter(no, supplierId, purchaseOrderNo, status, waitingForMe ? p.adminUserId() : null, brands(p)), page, size);
    }

    /** 이 발주에서 검사에 떨어진 납품마다 돌려보낼 수 있는 수량과 깎을 수 있는 금액 */
    @GetMapping("/returnable")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "READ")
    public List<Map<String, Object>> returnable(@AuthenticationPrincipal AdminPrincipal p, @RequestParam String purchaseOrderNo) {
        brand(p, orders.brandOfOrder(purchaseOrderNo));
        return returns.returnable(purchaseOrderNo);
    }

    @GetMapping("/{returnNo}")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String returnNo) {
        brand(p, returns.brandOfReturn(returnNo));
        return view(p, returnNo);
    }

    @PostMapping
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public ResponseEntity<Map<String, Object>> create(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody ReturnForm b) {
        if (b.deliveryReceiptId() != null) brand(p, returns.brandOfDelivery(b.deliveryReceiptId()));
        return ResponseEntity.status(HttpStatus.CREATED).body(done(p, req, "CREATE", returns.create(p.adminUserId(), b), "업체 반품 작성"));
    }

    @PostMapping("/{returnNo}/agreement")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> agree(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String returnNo, @RequestBody Agree b) {
        brand(p, returns.brandOfReturn(returnNo));
        returns.agree(returnNo, b.rowVer(), b.agreedAt());
        return done(p, req, "UPDATE", returnNo, "협력사 합의");
    }

    /** 하도급 발주면 감액 서면(PDF)과 준 일시, 발주서의 조건 키를 함께 보낸다 */
    @Transactional
    @PostMapping("/{returnNo}/approve")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "APPROVE")
    public Map<String, Object> approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String returnNo, @RequestParam long rowVer,
                                       @RequestParam(required = false) LocalDateTime noticeIssuedAt, @RequestParam(required = false) String conditionKey,
                                       @RequestPart(name = "noticeFile", required = false) MultipartFile noticeFile) throws IOException {
        brand(p, returns.brandOfReturn(returnNo));
        returns.approve(p.adminUserId(), returnNo, rowVer, notice(noticeIssuedAt, conditionKey, noticeFile));
        return done(p, req, "STATUS_CHANGE", returnNo, "업체 반품 승인");
    }

    @PostMapping("/{returnNo}/cancel")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> cancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String returnNo, @RequestBody VerReason b) {
        brand(p, returns.brandOfReturn(returnNo));
        returns.cancel(returnNo, b.rowVer(), b.reason());
        return done(p, req, "STATUS_CHANGE", returnNo, "업체 반품 취소");
    }

    @PostMapping("/{returnNo}/supplier-receipt")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "WRITE")
    public Map<String, Object> received(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String returnNo, @RequestBody Received b) {
        brand(p, returns.brandOfReturn(returnNo));
        returns.received(returnNo, b.rowVer(), b.receivedQty(), b.receivedAt(), b.resolution());
        return done(p, req, "UPDATE", returnNo, "협력사가 받은 수량");
    }

    /** finalDeductionAmt가 없으면 금액은 그대로. 하도급 발주의 금액이 늘면 새 감액 서면도 함께 */
    @Transactional
    @PostMapping("/{returnNo}/settle")
    @AdminPermission(menu = "SCM_PURCHASE_ORDER", action = "APPROVE")
    public Map<String, Object> settle(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String returnNo, @RequestParam long rowVer,
                                      @RequestParam(required = false) BigDecimal finalDeductionAmt, @RequestParam(required = false) LocalDateTime noticeIssuedAt,
                                      @RequestParam(required = false) String conditionKey, @RequestPart(name = "noticeFile", required = false) MultipartFile noticeFile) throws IOException {
        brand(p, returns.brandOfReturn(returnNo));
        returns.settle(p.adminUserId(), returnNo, rowVer, finalDeductionAmt, notice(noticeIssuedAt, conditionKey, noticeFile));
        return done(p, req, "STATUS_CHANGE", returnNo, "수량 차이 승인");
    }

    /**
     * 금액이 든 서면이라 대금 조회 권한이 있거나 업체 반품을 승인하는 사람만 연다. 권한이 둘 중 하나라 주석 대신 여기서 확인한다.
     * 열 때마다 작업 로그가 남는다. 대금을 보는 사람은 브랜드 담당이 아니어도 되고, 승인하는 사람은 담당 브랜드만
     */
    @GetMapping("/{returnNo}/deduction-notice")
    public ResponseEntity<byte[]> noticeFile(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String returnNo) {
        List<String> can = authz.permissions(p.adminUserId());
        if (!seesNotice(can)) throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "감액 서면은 대금 담당과 반품 승인자만 열 수 있습니다.");
        if (!can.contains(PAYMENT_READ)) brand(p, returns.brandOfReturn(returnNo));
        byte[] body = returns.noticeFile(returnNo);
        log(p, req, "DATA_EXPORT", returnNo, "감액 서면 열람");
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).header("Content-Disposition", "attachment; filename=\"" + returnNo + "_notice.pdf\"")
                .header("X-Content-Type-Options", "nosniff").header("Cache-Control", "no-store").body(body);
    }

    private static boolean seesNotice(List<String> can) { return can.contains(PAYMENT_READ) || can.contains(MENU + ":APPROVE"); }

    private static Notice notice(LocalDateTime issuedAt, String conditionKey, MultipartFile file) throws IOException {
        return issuedAt == null && conditionKey == null && file == null ? null : new Notice(issuedAt, conditionKey, file == null ? null : file.getBytes());
    }

    /** 전체 담당이면 null. 담당이 없으면 아무것도 맞지 않는 번호라 목록이 빈다 */
    private List<Long> brands(AdminPrincipal p) {
        List<Long> b = authz.brandScopes(p.adminUserId());
        return b.contains(-1L) ? null : b.isEmpty() ? List.of(0L) : b;
    }

    private void brand(AdminPrincipal p, Long brandId) {
        if (brandId != null) authz.requireBrands(p.adminUserId(), List.of(brandId));
    }

    private Map<String, Object> view(AdminPrincipal p, String no) {
        var mine = authz.permissions(p.adminUserId());
        return returns.detail(no, p.adminUserId(), mine.contains(MENU + ":WRITE"), mine.contains(MENU + ":APPROVE"), seesNotice(mine));
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, String type, String no, String what) {
        log(p, req, type, no, what);
        return view(p, no);
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, String no, String what) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("작업", what);
        m.put("반품", no);
        actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(m), LocalDateTime.now(clock), "SCM_VENDOR_RETURN", returns.returnId(no));
    }
}
