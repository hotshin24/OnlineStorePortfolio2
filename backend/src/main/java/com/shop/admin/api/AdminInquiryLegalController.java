package com.shop.admin.api;

import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.query.PiiAccessLogger.Subject;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.admin.web.PiiQuery;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inquiry.service.InquiryQueryService;
import com.shop.inquiry.service.LegalRequestService;
import com.shop.inquiry.service.LegalRequestService.ContactView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 관리자: 신청인의 연락처, 대리권 확인, 법정 요구의 결과, 비회원 문의의 잠금 풀기 (고객센터2 확정표 2장).
 * 결과를 정하는 권한(APPROVE)은 상담원에게 없다: 전화만 받고 요구를 들어주는 일이 없게 나눴다 (CL-222 A 조건).
 */
@RestController
@RequestMapping("/api/admin/inquiries/{id}")
public class AdminInquiryLegalController {

    private static final String MENU = AdminInquiryController.MENU, TABLE = AdminInquiryController.TABLE;

    /** 무엇을 보고 확인했는지. 서류의 번호나 주민등록번호는 적지 않는다 */
    public record BasisBody(String basis, Integer rowVersion) {}
    public record DecisionBody(String result, String reason, LocalDate deferredUntil, Integer rowVersion) {}
    /** 상담원이 접수 때 적은 번호로 다시 걸었다는 확인 */
    public record UnlockBody(Boolean calledBack) {}

    private final LegalRequestService requests;
    private final InquiryQueryService queries;
    private final PiiAccessLogger access;
    private final AdminWorkLog workLog;

    public AdminInquiryLegalController(LegalRequestService requests, InquiryQueryService queries, PiiAccessLogger access, AdminWorkLog workLog) {
        this.requests = requests;
        this.queries = queries;
        this.access = access;
        this.workLog = workLog;
    }

    /** 신청인의 이름과 휴대폰 원문 */
    @PostMapping("/applicant/unmask")
    @AdminPermission(menu = "CLM_INQUIRY", action = "PII_UNMASK")
    @PiiQuery(type = "UNMASK")
    public ContactView unmask(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, HttpServletRequest req) {
        ContactView c = requests.contact(id);
        access.success(req, p.adminUserId(), p.adminSessionId(), "UNMASK", MENU, Subject.member(queries.detail(id).memberId()), "inquiry=" + id + ", groups=applicant", null);
        return c;
    }

    @PostMapping("/legal-request/representative-check")
    @AdminPermission(menu = "CLM_INQUIRY", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> representative(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody BasisBody b, HttpServletRequest req) {
        requests.verifyRepresentative(id, version(b.rowVersion()), b.basis(), p.adminUserId());
        return done(p, req, id, "대리권 확인", Map.of());
    }

    @PostMapping("/legal-request/decision")
    @AdminPermission(menu = "CLM_INQUIRY", action = "APPROVE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> decide(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody DecisionBody b, HttpServletRequest req) {
        requests.decide(id, version(b.rowVersion()), b.result(), b.reason(), b.deferredUntil(), p.adminUserId());
        Map<String, Object> more = new LinkedHashMap<>();
        more.put("결과", b.result());
        if (b.deferredUntil() != null) more.put("연기 종료", b.deferredUntil().toString());
        return done(p, req, id, "법정 요구의 결과", more);
    }

    /** 잠금만 푼다. 내용을 읽어 주거나 번호를 바꾸지 않는다 */
    @PostMapping("/lookup-unlock")
    @AdminPermission(menu = "CLM_INQUIRY", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> unlock(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody UnlockBody b, HttpServletRequest req) {
        if (!Boolean.TRUE.equals(b.calledBack())) throw new BusinessException(ErrorCode.INQUIRY_INPUT_INVALID, "접수 때 적은 번호로 다시 걸어 확인한 뒤에 풀어 주세요.");
        requests.unlockLookup(id);
        return done(p, req, id, "비회원 문의 잠금 풀기", Map.of());
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, long id, String work, Map<String, Object> more) {
        workLog.done(p, req, MENU, TABLE, id, work, more);
        InquiryQueryService.Detail d = queries.detail(id);
        access.success(req, p.adminUserId(), p.adminSessionId(), "VIEW", MENU, Subject.member(d.memberId()), "inquiry=" + id, null);
        return d.body();
    }

    private static int version(Integer v) {
        if (v == null) throw new BusinessException(ErrorCode.INQUIRY_INPUT_INVALID, "화면을 다시 불러온 뒤 처리해 주세요.");
        return v;
    }
}
