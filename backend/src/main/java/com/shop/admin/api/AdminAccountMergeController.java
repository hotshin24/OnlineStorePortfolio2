package com.shop.admin.api;

import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.PiiQuery;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.merge.AccountMergeService;
import com.shop.member.merge.EvidenceExtensions;
import com.shop.member.merge.MergeMapper;
import com.shop.member.service.MemberAccountService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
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
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 계정 병합을 신청하고 승인하는 API (관리자 AD-64 A, 회원 C-338 A).
 * 신청은 쓰기, 승인은 승인 권한이고, 자기가 신청한 것은 승인하지 못한다.
 * 서류는 신청 하나씩, 신청한 관리자나 승인 권한자만 연다. 연 기록을 남기지 못하면 내주지 않는다.
 */
@RestController
@RequestMapping("/api/admin/account-merges")
public class AdminAccountMergeController {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String MENU = "MBR_REQUEST";

    /**
     * @param sourceMemberNo     없어지는 계정
     * @param targetMemberNo     남는 계정
     * @param residentNoMasked   주민등록번호 뒷자리가 가려진 것을 확인했다. true가 아니면 받지 않는다
     */
    public record Ask(String sourceMemberNo, String targetMemberNo, String verificationMethodCd, LocalDateTime identityVerifiedAt, LocalDateTime sourceVerifiedAt,
                      String reasonCd, String reason, String evidenceTypeCd, Boolean residentNoMasked) {}

    /** 두 값 모두 이 신청의 미리 보기와 서류에서 받은 것을 그대로 보낸다 */
    public record Approval(String fingerprint, String evidenceHash) {}

    public record Cancel(String reason) {}

    /**
     * @param preview        승인을 기다릴 때만 있다
     * @param canOpenEvidence 지금 이 관리자가 서류를 열 수 있는가
     */
    public record Detail(MergeMapper.HistView merge, AccountMergeService.Preview preview, boolean canOpenEvidence, boolean canApprove) {}

    private final AccountMergeService merges;
    private final MemberAccountService accounts;
    private final EvidenceExtensions extensions;
    private final AdminAuthorization authz;
    private final PiiAccessLogger accessLog;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminAccountMergeController(AccountMergeService merges, MemberAccountService accounts, EvidenceExtensions extensions, AdminAuthorization authz, PiiAccessLogger accessLog, ActionLogWriter actionLog, Clock clock) {
        this.merges = merges;
        this.accounts = accounts;
        this.extensions = extensions;
        this.authz = authz;
        this.accessLog = accessLog;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping
    @AdminPermission(menu = MENU, action = "READ")
    public List<MergeMapper.HistView> list(@RequestParam(required = false) String status, @RequestParam(defaultValue = "1") int page) {
        return merges.list(status, page);
    }

    @GetMapping("/{id}")
    @AdminPermission(menu = MENU, action = "READ")
    public Detail detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        MergeMapper.HistView h = merges.view(id);
        boolean waiting = h.mergeStatusCd.equals("REQUESTED"), mine = h.requestedByAdminUserId == p.adminUserId(), approver = approver(p);
        return new Detail(h, waiting ? merges.preview(id) : null, waiting && (mine || approver), waiting && approver && !mine);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<Map<String, Object>> request(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestHeader("Idempotency-Key") String key,
                                                       @RequestPart("merge") Ask a, @RequestPart("evidence") MultipartFile evidence) throws IOException {
        if (evidence.getSize() > AccountMergeService.MAX_EVIDENCE_BYTES) throw new BusinessException(ErrorCode.MERGE_EVIDENCE_INVALID, "10MB까지의 파일을 올려 주세요.");
        long source = accounts.idOf(a.sourceMemberNo());
        long id = merges.request(new AccountMergeService.Request(source, accounts.idOf(a.targetMemberNo()), key, a.verificationMethodCd(), a.identityVerifiedAt(), a.sourceVerifiedAt(),
                a.reasonCd(), a.reason(), a.evidenceTypeCd(), evidence.getBytes(), Boolean.TRUE.equals(a.residentNoMasked())), p.adminUserId());
        log(p, req, "CREATE", id, Map.of("작업", "계정 병합 신청"));
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("accountMergeHistId", id));
    }

    /** 서류 열기. 머리글 X-Evidence-Hash의 값을 승인할 때 그대로 보낸다 */
    @GetMapping("/{id}/evidence")
    @AdminPermission(menu = MENU, action = "READ")
    @PiiQuery(type = "VIEW")
    public ResponseEntity<byte[]> evidence(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        AccountMergeService.Evidence e;
        try {
            e = merges.openEvidence(id, p.adminUserId(), approver(p),
                    memberId -> accessLog.success(req, p.adminUserId(), p.adminSessionId(), "VIEW", MENU, PiiAccessLogger.Subject.member(memberId), "accountMerge=" + id + ", evidence", null));
        } catch (BusinessException x) {
            if (x.code() == ErrorCode.ADMIN_PERMISSION_DENIED) accessLog.denied(req, p.adminUserId(), p.adminSessionId(), "VIEW", MENU);
            throw x;
        }
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(e.contentType())).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("merge-" + id).build().toString())
                .header("X-Content-Type-Options", "nosniff").header("X-Evidence-Hash", e.hash()).body(e.bytes());
    }

    @PostMapping("/{id}/approve")
    @AdminPermission(menu = MENU, action = "APPROVE")
    public MergeMapper.HistView approve(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Approval b) {
        merges.approve(id, p.adminUserId(), b.fingerprint(), b.evidenceHash());
        log(p, req, "STATUS_CHANGE", id, Map.of("작업", "계정 병합 승인"));
        return merges.view(id);
    }

    /** 신청한 관리자의 취소, 또는 승인 권한자의 거절 */
    @PostMapping("/{id}/cancel")
    @AdminPermission(menu = MENU, action = "WRITE")
    public MergeMapper.HistView cancel(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Cancel b) {
        String why = b.reason() == null ? "" : b.reason().strip();
        if (why.isEmpty() || why.length() > 167) throw new BusinessException(ErrorCode.INVALID_REQUEST, "까닭은 1~167자입니다.");
        if (merges.view(id).requestedByAdminUserId != p.adminUserId() && !approver(p)) throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "신청한 관리자나 승인 권한자만 취소할 수 있습니다.");
        merges.cancel(id, p.adminUserId());
        log(p, req, "STATUS_CHANGE", id, Map.of("작업", "계정 병합 신청 취소", "까닭", why));
        return merges.view(id);
    }

    /** @param purgeDueDt 늦어도 지울 날. 오늘부터 정책값(30일) 안 */
    public record ExtendRequest(String reasonCd, String reason, String endCondition, java.time.LocalDate purgeDueDt, Long responsibleAdminUserId) {}
    public record EndRequest(String reason, Long rowVersion) {}

    /** 서류를 더 두자는 요청과 그 결과 (C-343 A, C-350 A) */
    @GetMapping("/{id}/evidence-extensions")
    @AdminPermission(menu = MENU, action = "READ")
    public List<EvidenceExtensions.Row> extensions(@PathVariable long id) { return extensions.list(id); }

    @PostMapping("/{id}/evidence-extensions")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<Map<String, Object>> extend(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody ExtendRequest b) {
        long x = extensions.request(id, b.reasonCd(), b.reason(), b.endCondition(), b.purgeDueDt(), b.responsibleAdminUserId(), p.adminUserId());
        log(p, req, "CREATE", id, Map.of("작업", "증빙 보관 연장 요청", "연장", x));
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("evidenceRetentionExtensionId", x));
    }

    @PostMapping("/evidence-extensions/{extensionId}/approve")
    @AdminPermission(menu = MENU, action = "APPROVE")
    public EvidenceExtensions.Row approveExtension(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long extensionId, @RequestBody EndRequest b) {
        EvidenceExtensions.Row r = extensions.approve(extensionId, b.rowVersion(), p.adminUserId());
        log(p, req, "STATUS_CHANGE", r.targetRowId, Map.of("작업", "증빙 보관 연장 승인", "연장", extensionId));
        return r;
    }

    /** 승인하지 않거나, 까닭이 풀려 끝낸다. 병합이 끝나 있으면 서류를 바로 지운다 */
    @PostMapping("/evidence-extensions/{extensionId}/end")
    @AdminPermission(menu = MENU, action = "WRITE")
    public EvidenceExtensions.Row endExtension(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long extensionId, @RequestBody EndRequest b) {
        EvidenceExtensions.Row r = extensions.end(extensionId, b.reason(), b.rowVersion(), p.adminUserId());
        merges.purgeEvidence(r.targetRowId);
        log(p, req, "STATUS_CHANGE", r.targetRowId, Map.of("작업", "증빙 보관 연장 종료", "연장", extensionId));
        return extensions.find(extensionId);
    }

    private boolean approver(AdminPrincipal p) { return authz.permissions(p.adminUserId()).contains(MENU + ":APPROVE"); }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, long id, Map<String, Object> ref) {
        actionLog.write(p.adminUserId(), type, MENU, req.getRemoteAddr(), JSON.writeValueAsString(ref), LocalDateTime.now(clock), "MBR_ACCOUNT_MERGE_HIST", id);
    }
}
