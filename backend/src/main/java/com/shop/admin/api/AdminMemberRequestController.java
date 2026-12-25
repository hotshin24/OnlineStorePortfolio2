package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.domain.ConsentItems;
import com.shop.member.service.ConsentService;
import com.shop.member.service.MemberAccountService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 고객 요청을 관리자가 대신 처리하는 API (구현 IM-882 A~IM-885 B).
 * <ul>
 *   <li>모든 기기 로그아웃·탈퇴 접수·광고 수신 거부: 메뉴 "고객 요청 처리"(MBR_REQUEST), 고객 응대와 최고 관리자. 본인 확인 방법과 메모가 필수다.</li>
 *   <li>테스트 계정 지정: (MBR_MEMBER, WRITE), 최고 관리자만. 고객 요청이 아니라 본인 확인은 받지 않고 사유만 받는다.</li>
 *   <li>처리마다 관리자 작업 로그 1행(대상 회원, 확인 방법·메모). 응답에 이름·연락처가 없어 개인정보 접속 기록은 남기지 않는다.</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/admin/members")
public class AdminMemberRequestController {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MENU = "MBR_REQUEST";
    private static final int NOTE_MAX = 200;

    /** 본인 확인 방법 (IM-884 A). DB 컬럼이 없어 작업 로그 참고 JSON에만 남는 상수 */
    static final Map<String, String> VERIFY = new LinkedHashMap<>();
    static {
        VERIFY.put("SIGNUP_INFO", "가입 정보 대조");
        VERIFY.put("CALLBACK", "등록된 번호로 다시 전화");
        VERIFY.put("AGENT_DOCUMENT", "대리인 서류 확인");
    }

    /** 본인 확인: 방법과 메모(1~200자, 개인정보는 적지 않는다) */
    public record Verification(String method, String note) {}

    public record LogoutRequest(Verification verification) {}

    public record WithdrawalRequest(Verification verification, String reasonCd, String reasonDesc) {}

    public record AdRefusalRequest(Verification verification, List<String> items) {}

    public record GuardianRevocationRequest(Verification verification) {}

    public record TestAccountRequest(Boolean testAccount, String reason) {}

    private final MemberAccountService accounts;
    private final ConsentService consents;
    private final ActionLogWriter actionLog;
    private final com.shop.member.service.GuardianConsentService guardians;
    private final Clock clock;

    public AdminMemberRequestController(MemberAccountService accounts, ConsentService consents, ActionLogWriter actionLog, Clock clock,
                                        com.shop.member.service.GuardianConsentService guardians) {
        this.guardians = guardians;
        this.accounts = accounts;
        this.consents = consents;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    /** 처리 창의 고를 값: 본인 확인 방법, 대신 거부할 수 있는 광고 항목 */
    @GetMapping("/request-options")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> options() {
        return Map.of("verificationMethods", VERIFY, "adItems", ConsentItems.ADS);
    }

    /** 모든 기기에서 로그아웃. 열려 있던 화면도 바로 끊긴다 */
    @PostMapping("/{memberNo}/logout-all")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> logoutAll(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String memberNo, @RequestBody LogoutRequest b) {
        Map<String, Object> ref = ref("모든 기기 로그아웃", b.verification());
        long id = accounts.idOf(memberNo);
        boolean any = accounts.logoutAllByAdmin(p.adminUserId(), id);
        ref.put("로그인된 기기 있었음", any);
        log(p, req, "PROXY_REQUEST", MENU, ref, id);
        return Map.of("loggedOut", any);
    }

    /** 탈퇴 대신 접수: 7일 유예, 철회는 회원이 직접 */
    @PostMapping("/{memberNo}/withdrawal-requests")
    @AdminPermission(menu = MENU, action = "WRITE")
    public MemberAccountService.WithdrawalView withdrawal(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String memberNo,
                                                          @RequestBody WithdrawalRequest b) {
        Map<String, Object> ref = ref("탈퇴 대리 접수", b.verification());
        long id = accounts.idOf(memberNo);
        MemberAccountService.WithdrawalView v = accounts.requestWithdrawalByAdmin(p.adminUserId(), id, b.reasonCd(), b.reasonDesc());
        ref.put("확정 예정", v.scheduledAt().toString());
        log(p, req, "PROXY_REQUEST", MENU, ref, id);
        return v;
    }

    /** 광고 수신 대신 거부 (동의는 회원이 직접). 처리 결과 통지는 회원이 직접 바꿀 때와 같이 나간다 */
    @PostMapping("/{memberNo}/ad-refusals")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> refuseAds(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String memberNo, @RequestBody AdRefusalRequest b) {
        Map<String, Object> ref = ref("광고 수신 대리 거부", b.verification());
        long id = accounts.idOf(memberNo);
        List<String> changed = ActorContext.callAs(Actor.admin(p.adminUserId()), () -> consents.refuseAds(id, b.items()));
        if (!changed.isEmpty()) {
            ref.put("거부한 항목", changed);
            log(p, req, "PROXY_REQUEST", MENU, ref, id);
        }
        return Map.of("changedItems", changed);
    }

    /** 법정대리인이 전화로 구매 동의를 거둠: 처리한 관리자를 동의 행에 남긴다. 결제하지 않은 주문은 만료된다 (C-321 A) */
    @PostMapping("/{memberNo}/guardian-consent/revoke")
    @AdminPermission(menu = MENU, action = "WRITE")
    public com.shop.member.service.GuardianConsentService.Revoked revokeGuardianConsent(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req,
                                                                                       @PathVariable String memberNo, @RequestBody GuardianRevocationRequest b) {
        Map<String, Object> ref = ref("법정대리인 동의 대신 거두기", b.verification());
        long id = accounts.idOf(memberNo);
        var r = ActorContext.callAs(Actor.admin(p.adminUserId()), () -> guardians.revokeByAdmin(p.adminUserId(), id));
        ref.put("만료된 주문", r.expiredOrderCnt());
        ref.put("결제 결과를 기다리는 주문", r.waitingResultOrderCnt());
        log(p, req, "PROXY_REQUEST", MENU, ref, id);
        return r;
    }

    /** 테스트 계정 지정·해제 (C-23): 가입·매출 통계에서 빠진다. 지난 주문은 주문할 때 값 그대로 */
    @PutMapping("/{memberNo}/test-account")
    @AdminPermission(menu = "MBR_MEMBER", action = "WRITE")
    public Map<String, Object> testAccount(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String memberNo, @RequestBody TestAccountRequest b) {
        if (b.testAccount() == null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "테스트 계정 여부가 필요합니다.");
        String reason = text(b.reason(), "사유");
        long id = accounts.idOf(memberNo);
        boolean changed = accounts.markTestAccount(p.adminUserId(), id, b.testAccount());
        if (changed) {
            Map<String, Object> ref = new LinkedHashMap<>();
            ref.put("작업", b.testAccount() ? "테스트 계정 지정" : "테스트 계정 해제");
            ref.put("사유", reason);
            log(p, req, "UPDATE", "MBR_MEMBER", ref, id);
        }
        return Map.of("testAccount", b.testAccount(), "changed", changed);
    }

    private static Map<String, Object> ref(String work, Verification v) {
        if (v == null || !VERIFY.containsKey(v.method() == null ? "" : v.method()))
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "본인 확인 방법을 고르세요.");
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("작업", work);
        ref.put("본인 확인", VERIFY.get(v.method()));
        ref.put("확인 메모", text(v.note(), "확인 메모"));
        return ref;
    }

    private static String text(String s, String label) {
        String t = s == null ? "" : s.strip();
        if (t.isEmpty() || t.length() > NOTE_MAX) throw new BusinessException(ErrorCode.INVALID_REQUEST, label + "는 1~" + NOTE_MAX + "자입니다.");
        return t;
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, String menu, Map<String, Object> ref, long memberId) {
        actionLog.write(p.adminUserId(), type, menu, req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock), "MBR_MEMBER", memberId);
    }
}
