package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.member.eligibility.EmployeeMapper.Termination;
import com.shop.member.eligibility.EmployeeService;
import com.shop.member.eligibility.EmployeeTerminationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 임직원 자격 끝내기 (C-333 A, C-335 조건부 A, C-351 A). 퇴사는 회원 정보를 바꾸는 권한(최고 관리자)이 바로 끝낸다.
 * 거짓 인증과 강제 취소는 회원 제재와 같은 권한으로 올리고, 승인 권한자 가운데 올린 사람이 아닌 관리자가 정한다.
 */
@RestController
public class AdminEmployeeController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record ResignRequest(String reason) {}
    public record ReviewRequest(String reasonCd, String reason, String evidence) {}
    public record DecideRequest(@NotNull Boolean accept, String reason, @NotNull Long rowVersion) {}

    private final EmployeeService employees;
    private final EmployeeTerminationService terminations;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminEmployeeController(EmployeeService employees, EmployeeTerminationService terminations, ActionLogWriter actionLog, Clock clock) {
        this.employees = employees;
        this.terminations = terminations;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping("/api/admin/employee-terminations")
    @AdminPermission(menu = "MBR_SANCTION", action = "READ")
    public EmployeeTerminationService.Page list(@RequestParam(required = false) String status, @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return terminations.list(status, page, size);
    }

    @GetMapping("/api/admin/members/{memberNo}/employee-terminations")
    @AdminPermission(menu = "MBR_SANCTION", action = "READ")
    public List<Termination> ofMember(@PathVariable String memberNo) { return terminations.ofMember(memberNo); }

    @PostMapping("/api/admin/members/{memberNo}/employee/resign")
    @AdminPermission(menu = "MBR_MEMBER", action = "WRITE")
    public ResponseEntity<Map<String, Long>> resign(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String memberNo, @RequestBody ResignRequest b) {
        return created(p, req, employees.resign(memberNo, b.reason(), p.adminUserId()), "임직원 퇴사");
    }

    @PostMapping("/api/admin/members/{memberNo}/employee/review")
    @AdminPermission(menu = "MBR_SANCTION", action = "WRITE")
    public ResponseEntity<Map<String, Long>> review(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String memberNo, @RequestBody ReviewRequest b) {
        return created(p, req, terminations.review(memberNo, b.reasonCd(), b.reason(), b.evidence(), p.adminUserId()), "임직원 자격 확인 시작");
    }

    @PostMapping("/api/admin/employee-terminations/{id}/decision")
    @AdminPermission(menu = "MBR_SANCTION", action = "APPROVE")
    public Termination decide(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @Valid @RequestBody DecideRequest b) {
        Termination t = terminations.decide(id, b.accept(), b.reason(), b.rowVersion(), p.adminUserId());
        log(p, req, id, b.accept() ? "임직원 자격 취소 승인" : "임직원 자격 취소 거절");
        return t;
    }

    private ResponseEntity<Map<String, Long>> created(AdminPrincipal p, HttpServletRequest req, long id, String work) {
        log(p, req, id, work);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("terminationId", id));
    }

    private void log(AdminPrincipal p, HttpServletRequest req, long id, String work) {
        actionLog.write(p.adminUserId(), "STATUS_CHANGE", "MBR_SANCTION", req.getRemoteAddr(), JSON.writeValueAsString(Map.of("작업", work)), LocalDateTime.now(clock), "MBR_EMPLOYEE_ELIGIBILITY_TERMINATION", id);
    }
}
