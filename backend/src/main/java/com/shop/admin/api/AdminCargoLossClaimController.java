package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.cargoloss.CargoLossClaimService;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.importing.service.CargoQueryService;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 해외 운송 손실 청구 (WC-453 A). 쓰기는 SCM_IMPORT_COST WRITE와 그 선적의 담당 브랜드, 승인과 돌려보내기는 APPROVE(재무 승인자, 최고 관리자. WC-456 A).
 * <p>입금과 덜 받고 종결의 API는 정산 서버 뒤에 생긴다.
 */
@RestController
@RequestMapping("/api/admin/cargo-loss-claims")
public class AdminCargoLossClaimController {

    private static final String MENU = "SCM_IMPORT_COST";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** rowVer: 화면에서 본 행 버전 */
    public record Change(Long rowVer, CargoLossClaimService.Form form) {}

    public record Seen(Long rowVer, String reason) {}

    public record Submission(Long rowVer, LocalDate submittedDt, String counterpartyClaimNo) {}

    public record Answer(Long rowVer, BigDecimal acceptedForeignAmt, LocalDate decidedDt, String reason, String counterpartyClaimNo) {}

    private final CargoLossClaimService claims;
    private final CargoQueryService shipments;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminCargoLossClaimController(CargoLossClaimService claims, CargoQueryService shipments, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.claims = claims;
        this.shipments = shipments;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public Map<String, Object> list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String status, @RequestParam(required = false) String type, @RequestParam(required = false) Long cargoShipmentId,
                                    @RequestParam(required = false) Integer dueWithinDays, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return claims.list(status, type, cargoShipmentId, dueWithinDays, mine(p), page, size);
    }

    @GetMapping("/options")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public Map<String, Object> options() { return claims.options(); }

    @GetMapping("/{no}")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String no) {
        seen(p, no);
        return claims.detail(no, p.adminUserId(), can(p, "WRITE"), can(p, "APPROVE"));
    }

    @GetMapping("/{no}/evidences/{sn}")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public ResponseEntity<byte[]> evidence(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @PathVariable int sn) {
        seen(p, no);
        byte[] body = claims.evidenceFile(no, sn);
        log(p, req, "DATA_EXPORT", no, "운송 손실 청구 증빙 열람 " + sn, null);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).header("Content-Disposition", "attachment; filename=\"" + no + "_" + sn + ".pdf\"")
                .header("X-Content-Type-Options", "nosniff").header("Cache-Control", "no-store").body(body);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> create(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody CargoLossClaimService.Form b) {
        if (b.cargoShipmentId() == null) throw new BusinessException(ErrorCode.CARGO_LOSS_CLAIM_INPUT_INVALID, "물건을 잃은 선적을 고르세요.");
        authz.requireBrands(p.adminUserId(), shipments.brandsOfShipment(b.cargoShipmentId()));
        String no = claims.create(b);
        return after(p, req, "CREATE", no, "운송 손실 청구 작성", null);
    }

    @PutMapping("/{no}")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> change(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @RequestBody Change b) {
        brands(p, no);
        if (b.form() == null) throw new BusinessException(ErrorCode.CARGO_LOSS_CLAIM_INPUT_INVALID, "고칠 내용이 없습니다.");
        claims.change(no, ver(b.rowVer()), b.form());
        return after(p, req, "UPDATE", no, "운송 손실 청구 고침", null);
    }

    @PostMapping("/{no}/evidences")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> addEvidence(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @RequestParam Long rowVer, @RequestParam String kind,
                                           @RequestPart("file") MultipartFile file) throws IOException {
        brands(p, no);
        claims.addEvidence(p.adminUserId(), no, rowVer, kind, file.getBytes());
        return after(p, req, "UPDATE", no, "운송 손실 청구 증빙 추가", null);
    }

    @PostMapping("/{no}/request")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> request(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @RequestBody Seen b) {
        brands(p, no);
        claims.request(p.adminUserId(), no, ver(b.rowVer()));
        return after(p, req, "STATUS_CHANGE", no, "운송 손실 청구 승인 요청", null);
    }

    /** 요청한 사람이 거둔다. 남의 요청은 거두지 못한다 */
    @PostMapping("/{no}/withdraw")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> withdraw(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @RequestBody Seen b) {
        brands(p, no);
        claims.sendBack(p.adminUserId(), no, ver(b.rowVer()), b.reason(), true);
        return after(p, req, "STATUS_CHANGE", no, "운송 손실 청구 요청 거둠", b.reason());
    }

    @PostMapping("/{no}/reject")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "APPROVE")
    public Map<String, Object> reject(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @RequestBody Seen b) {
        claims.sendBack(p.adminUserId(), no, ver(b.rowVer()), b.reason(), false);
        return after(p, req, "STATUS_CHANGE", no, "운송 손실 청구 반려", b.reason());
    }

    @PostMapping("/{no}/approve")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "APPROVE")
    public Map<String, Object> approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @RequestBody Seen b) {
        claims.approve(p.adminUserId(), no, ver(b.rowVer()));
        return after(p, req, "STATUS_CHANGE", no, "운송 손실 청구 승인", null);
    }

    @PostMapping("/{no}/submit")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> submit(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @RequestBody Submission b) {
        brands(p, no);
        claims.submit(no, ver(b.rowVer()), b.submittedDt(), b.counterpartyClaimNo());
        return after(p, req, "STATUS_CHANGE", no, "운송 손실 청구함", null);
    }

    @PostMapping("/{no}/decision")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> decide(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @RequestBody Answer b) {
        brands(p, no);
        claims.decide(no, ver(b.rowVer()), b.acceptedForeignAmt(), b.decidedDt(), b.reason(), b.counterpartyClaimNo());
        return after(p, req, "STATUS_CHANGE", no, "운송 손실 청구의 답 받음", b.reason());
    }

    @PostMapping("/{no}/cancel")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> cancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String no, @RequestBody Seen b) {
        brands(p, no);
        claims.cancel(no, ver(b.rowVer()), b.reason());
        return after(p, req, "STATUS_CHANGE", no, "운송 손실 청구 취소", b.reason());
    }

    private void brands(AdminPrincipal p, String no) { authz.requireBrands(p.adminUserId(), shipments.brandsOfShipment(claims.shipmentOf(no))); }

    /** 담당 브랜드. 전체 담당이면 null, 하나도 없으면 아무것도 맞지 않는 값 (AD-44 B) */
    private List<Long> mine(AdminPrincipal p) {
        List<Long> b = authz.brandScopes(p.adminUserId());
        return b.contains(-1L) ? null : b.isEmpty() ? List.of(0L) : b;
    }

    /** 조회는 그 배에 담당 브랜드의 상품이 하나라도 있으면 된다. 선적 조회와 같다 */
    private void seen(AdminPrincipal p, String no) {
        List<Long> mine = mine(p);
        if (mine != null && shipments.brandsOfShipment(claims.shipmentOf(no)).stream().noneMatch(mine::contains)) brands(p, no);
    }

    private boolean can(AdminPrincipal p, String action) { return authz.permissions(p.adminUserId()).contains(MENU + ":" + action); }

    private static long ver(Long rowVer) {
        if (rowVer == null) throw new BusinessException(ErrorCode.CARGO_LOSS_CLAIM_INPUT_INVALID, "화면을 새로 고친 뒤 다시 해 주세요.");
        return rowVer;
    }

    private Map<String, Object> after(AdminPrincipal p, HttpServletRequest req, String type, String no, String what, String reason) {
        Map<String, Object> d = claims.detail(no, p.adminUserId(), can(p, "WRITE"), can(p, "APPROVE"));
        write(p, req, type, no, what, reason, ((Number) d.get("cargoLossClaimId")).longValue());
        return d;
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, String no, String what, String reason) {
        write(p, req, type, no, what, reason, ((Number) claims.detail(no, p.adminUserId(), false, false).get("cargoLossClaimId")).longValue());
    }

    private void write(AdminPrincipal p, HttpServletRequest req, String type, String no, String what, String reason, long id) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("작업", what);
        m.put("청구번호", no);
        if (reason != null) m.put("까닭", reason);
        actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(m), LocalDateTime.now(clock), "SCM_CARGO_LOSS_CLAIM", id);
    }
}
