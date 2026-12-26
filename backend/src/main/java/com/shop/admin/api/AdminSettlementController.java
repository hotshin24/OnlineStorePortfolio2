package com.shop.admin.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.settlement.JournalPolicy;
import com.shop.settlement.SettlementClosingService;
import com.shop.settlement.SettlementQueryService;
import com.shop.settlement.SettlementViews.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;

/** 월 정산 마감과 대사 차이 관리자 API (4차, 관리자 AD-32 A). 담당 범위는 두지 않는다. 회사 전체의 숫자다 */
@RestController
@RequestMapping("/api/admin")
public class AdminSettlementController {

    private final SettlementQueryService service;
    private final SettlementClosingService closing;
    private final AdminAuthorization authz;
    private final AdminWorkLog workLog;

    public AdminSettlementController(SettlementQueryService service, SettlementClosingService closing, AdminAuthorization authz, AdminWorkLog workLog) {
        this.service = service;
        this.closing = closing;
        this.authz = authz;
        this.workLog = workLog;
    }

    public record ClosingRequest(@Size(max = 334) String noteCn, @NotNull Long rowVer) {}

    public record AssignRequest(@NotNull Long rowVer) {}

    public record ReopeningRequest(@NotNull Long rowVer, @NotBlank @Size(max = 334) String reasonCn) {}
    public record ReopeningApproval(@NotNull Long rowVer) {}

    @PostMapping("/settlement-closings/{ym}/reopening/{id}/withdraw")
    @AdminPermission(menu = "SCM_SETTLEMENT_CLOSING", action = "WRITE")
    public Map<String, Object> withdrawReopening(@AuthenticationPrincipal AdminPrincipal p, @PathVariable YearMonth ym,
                                               @PathVariable long id, @Valid @RequestBody ReopeningRequest b) {
        closing.decideReopening(ym, id, p.adminUserId(), b.rowVer(), b.reasonCn(), true);
        return reopening(ym);
    }

    @PostMapping("/settlement-closings/{ym}/reopening/{id}/reject")
    @AdminPermission(menu = "SCM_SETTLEMENT_CLOSING", action = "APPROVE")
    public Map<String, Object> rejectReopening(@AuthenticationPrincipal AdminPrincipal p, @PathVariable YearMonth ym,
                                             @PathVariable long id, @Valid @RequestBody ReopeningRequest b) {
        closing.decideReopening(ym, id, p.adminUserId(), b.rowVer(), b.reasonCn(), false);
        return reopening(ym);
    }

    @GetMapping("/settlement-closings/{ym}/reopening")
    @AdminPermission(menu = "SCM_SETTLEMENT_CLOSING", action = "READ")
    public Map<String, Object> reopening(@PathVariable YearMonth ym) {
        Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("request", closing.reopening(ym));
        return out;
    }

    @PostMapping("/settlement-closings/{ym}/reopening")
    @AdminPermission(menu = "SCM_SETTLEMENT_CLOSING", action = "WRITE")
    public Map<String, Object> requestReopening(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req,
                                              @PathVariable YearMonth ym, @Valid @RequestBody ReopeningRequest b) {
        closing.requestReopening(ym, p.adminUserId(), b.reasonCn(), b.rowVer());
        return reopening(ym);
    }

    @PostMapping("/settlement-closings/{ym}/reopening/{id}/approve")
    @AdminPermission(menu = "SCM_SETTLEMENT_CLOSING", action = "APPROVE")
    public ClosingDetail approveReopening(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req,
                                         @PathVariable YearMonth ym, @PathVariable long id, @Valid @RequestBody ReopeningApproval b) {
        closing.approveReopening(ym, id, p.adminUserId(), b.rowVer());
        return closing(p, ym.toString());
    }

    public record ReraiseRequest(@NotBlank @Size(max = 320) String reasonCn, @NotNull Long rowVer) {}
    public record ResolveRequest(@NotBlank String differenceResolutionCd, @NotBlank @Size(max = 334) String handlingMemoCn, @NotNull Long rowVer) {}

    @GetMapping("/settlement-closings")
    @AdminPermission(menu = "SCM_SETTLEMENT_CLOSING", action = "READ")
    public ClosingList closings(@RequestParam(required = false) String year) { return service.closings(year); }

    @GetMapping("/settlement-closings/{ym}")
    @AdminPermission(menu = "SCM_SETTLEMENT_CLOSING", action = "READ")
    public ClosingDetail closing(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String ym) { return service.closing(ym, authz.permissions(p.adminUserId())); }

    /** 재무 담당. 원가와 월 매출을 다시 만든 뒤 가마감한다 */
    @PostMapping("/settlement-closings/{ym}/pre-close")
    @AdminPermission(menu = "SCM_SETTLEMENT_CLOSING", action = "WRITE")
    public ClosingDetail preClose(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable YearMonth ym, @Valid @RequestBody ClosingRequest b) {
        return closed(p, req, ym, closing.preClose(ym, p.adminUserId(), b.rowVer()), "정산 가마감");
    }

    @PostMapping("/settlement-closings/{ym}/close")
    @AdminPermission(menu = "SCM_SETTLEMENT_CLOSING", action = "APPROVE")
    public ClosingDetail close(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable YearMonth ym, @Valid @RequestBody ClosingRequest b) {
        return closed(p, req, ym, closing.close(ym, p.adminUserId(), b.noteCn(), b.rowVer()), "정산 마감");
    }

    @PostMapping("/settlement-closings/{ym}/cancel-close")
    @AdminPermission(menu = "SCM_SETTLEMENT_CLOSING", action = "APPROVE")
    public ClosingDetail cancelClose(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable YearMonth ym, @Valid @RequestBody ClosingRequest b) {
        return closed(p, req, ym, closing.cancelClose(ym, p.adminUserId(), b.noteCn(), b.rowVer()), "정산 마감 취소");
    }

    @PostMapping("/settlement-closings/{ym}/hand-over")
    @AdminPermission(menu = "SCM_SETTLEMENT_CLOSING", action = "APPROVE")
    public ClosingDetail handOver(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable YearMonth ym, @Valid @RequestBody ClosingRequest b) {
        closing.handOver(ym, p.adminUserId(), b.rowVer(), req.getRemoteAddr());
        return closing(p, ym.toString());
    }

    @PostMapping("/settlement-closings/{ym}/finalize")
    @AdminPermission(menu = "SCM_SETTLEMENT_CLOSING", action = "APPROVE")
    public ClosingDetail finalizeMonth(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable YearMonth ym, @Valid @RequestBody ClosingRequest b) {
        return closed(p, req, ym, closing.finalizeMonth(ym, p.adminUserId(), b.rowVer()), "정산 결산 확정");
    }

    private ClosingDetail closed(AdminPrincipal p, HttpServletRequest req, YearMonth ym, long id, String work) {
        workLog.done(p, req, "SCM_SETTLEMENT_CLOSING", "SCM_SETTLEMENT_MONTHLY_CLOSING", id, work, Map.of("정산 달", ym.toString(), "회계 기준", JournalPolicy.CURRENT, "기준 파일의 지문", JournalPolicy.load(JournalPolicy.CURRENT).fingerprint()));
        return closing(p, ym.toString());
    }

    @GetMapping("/settlement-closings/{ym}/item-costs")
    @AdminPermission(menu = "SCM_SETTLEMENT_CLOSING", action = "READ")
    public ItemCostPage itemCosts(@PathVariable String ym, @RequestParam(required = false) String costBasisStatusCd, @RequestParam(defaultValue = "1") int page,
                                  @RequestParam(defaultValue = "50") int size) {
        return service.itemCosts(ym, costBasisStatusCd, page, size);
    }

    @GetMapping("/settlement-differences")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "READ")
    public DifferencePage differences(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String kind, @RequestParam(required = false) String type,
                                      @RequestParam(defaultValue = "UNSOLVED") String status, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, @RequestParam(defaultValue = "false") boolean mine,
                                      @RequestParam(defaultValue = "false") boolean recurring, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return service.differences(new DifferenceSearch(kind, type, status, from, to, mine ? p.adminUserId() : null, recurring), page, size);
    }

    @GetMapping("/settlement-differences/{id}")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "READ")
    public DifferenceDetail difference(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        return service.difference(id, p.adminUserId(), authz.permissions(p.adminUserId()));
    }

    @PostMapping("/settlement-differences/{id}/assign")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public DifferenceDetail assign(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody AssignRequest b) {
        service.assign(id, p.adminUserId(), b.rowVer());
        return done(p, req, id, "차이 건 맡기", Map.of());
    }

    @PostMapping("/settlement-differences/{id}/resolve")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public DifferenceDetail resolve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ResolveRequest b) {
        service.resolve(id, p.adminUserId(), b.differenceResolutionCd(), b.handlingMemoCn(), b.rowVer());
        return done(p, req, id, "차이 건 해결", Map.of("처리방법", b.differenceResolutionCd()));
    }

    /** 닫은 차이를 새 건으로 다시 올린다. 응답은 새 건이다 */
    @PostMapping("/settlement-differences/{id}/reraise")
    @AdminPermission(menu = "SCM_SETTLEMENT_RECONCILIATION", action = "WRITE")
    public DifferenceDetail reraise(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody ReraiseRequest b) {
        return done(p, req, service.reraise(id, b.reasonCn(), b.rowVer()), "차이 건 다시 올림", Map.of("앞 건", id));
    }

    private DifferenceDetail done(AdminPrincipal p, HttpServletRequest req, long id, String work, Map<String, Object> more) {
        workLog.done(p, req, "SCM_SETTLEMENT_RECONCILIATION", "SCM_SETTLEMENT_RECONCILIATION_DIFFERENCE", id, work, more);
        return difference(p, id);
    }
}
