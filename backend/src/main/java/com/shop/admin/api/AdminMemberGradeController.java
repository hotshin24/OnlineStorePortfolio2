package com.shop.admin.api;

import org.springframework.transaction.annotation.Transactional;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.member.domain.MemberGradeRows.Grade;
import com.shop.member.service.MemberGradeService;
import com.shop.member.service.MemberGradeService.Result;
import com.shop.member.service.MemberGradeService.Seen;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 회원 수동 등급 관리자 API 3개 (구현 IM-670 A·IM-675 A). 지정·끝내기는 (MBR_MEMBER, WRITE)이고 1차 시드에서 최고 관리자만 가진다 (관리자 AD-40 B).
 * 저장하면 관리자 작업 로그 1행(대상 회원). 응답에 이름·연락처가 없어 접속 기록은 남기지 않는다. 등급 변경 이력은 회원 상세가 준다.
 */
@RestController
@RequestMapping("/api/admin/members")
public class AdminMemberGradeController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** seen: 회원 상세에서 본 GRADE_APPLIED_AT과 MANUAL_GRADE_END_DT */
    public record AssignRequest(String gradeCd, LocalDate endDt, String reason, Seen seen) {}

    public record EndRequest(String reason, Seen seen) {}

    private final MemberGradeService service;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminMemberGradeController(MemberGradeService service, ActionLogWriter actionLog, Clock clock) {
        this.service = service;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping("/grades")
    @AdminPermission(menu = "MBR_MEMBER", action = "READ")
    public List<Grade> grades() {
        return service.grades();
    }

    /** 관리자 12 수동 등급 쪽 (IM-680 C): 수동 등급 회원 목록. 이름·연락처가 없어 접속 기록 없음 */
    @GetMapping("/manual-grades")
    @AdminPermission(menu = "MBR_MEMBER", action = "READ")
    public List<MemberGradeService.State> manualGrades() {
        return service.manualMembers();
    }

    /** 회원번호로 지금 등급 상태 (지정 창이 seen 값을 얻음) */
    @GetMapping("/{memberNo}/grade")
    @AdminPermission(menu = "MBR_MEMBER", action = "READ")
    public MemberGradeService.State gradeState(@PathVariable String memberNo) {
        return service.state(memberNo);
    }

    @Transactional
    @PutMapping("/{memberNo}/manual-grade")
    @AdminPermission(menu = "MBR_MEMBER", action = "WRITE")
    public Result assign(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String memberNo, @RequestBody AssignRequest b) {
        Result r = service.assign(memberNo, b.gradeCd(), b.endDt(), b.reason(), b.seen());
        log(p, req, r, "수동 등급 지정", r.manualGradeReasonCn());
        return r;
    }

    @Transactional
    @PostMapping("/{memberNo}/manual-grade/end")
    @AdminPermission(menu = "MBR_MEMBER", action = "WRITE")
    public Result end(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String memberNo, @RequestBody EndRequest b) {
        Result r = service.end(memberNo, b.reason(), b.seen());
        log(p, req, r, "수동 등급 끝내기", b.reason().strip());
        return r;
    }

    private void log(AdminPrincipal p, HttpServletRequest req, Result r, String work, String reason) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", work);
        ref.put("이전 등급", r.previousGradeCd());
        ref.put("새 등급", r.gradeCd());
        if (r.manualGradeEndDt() != null) ref.put("만료일", r.manualGradeEndDt().toString());
        ref.put("사유", reason);
        actionLog.write(p.adminUserId(), "UPDATE", "MBR_MEMBER", req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock), "MBR_MEMBER", r.memberId());
    }
}
