package com.shop.admin.api;

import java.time.LocalDateTime;
import org.springframework.format.annotation.DateTimeFormat;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.excel.ExcelForm;
import com.shop.system.service.PiiBreachService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * 개인정보 유출 대응 (메뉴 SYS_PII_BREACH, 구현 IM-898 A·IM-899 A, 시스템 SY-44 A, 알림 NT-31 A).
 * 등록·대상 올리기·단계 기록은 WRITE (개인정보 보호 담당), 발송은 APPROVE (최고 관리자, 대상을 올린 사람이 아님).
 * 화면에 회원 개인정보를 보여 주지 않아(회원 ID와 건수만) 접속 기록은 남기지 않는다. 단계마다 작업 로그가 남는다.
 */
@RestController
@RequestMapping("/api/admin/pii-breaches")
public class AdminPiiBreachController {

    private static final String MENU = "SYS_PII_BREACH";   // = PiiBreachService.MENU (API 목록 생성기가 글자 상수만 읽음)

    public record StepBody(String step, String memo) {}

    public record SendBody(long noticeRequestLogId, int targetCnt) {}

    public record StatusBody(String leakStatus, LocalDateTime judgedAt, String memo) {}

    public record ResponsibleBody(long responsibleAdminUserId) {}

    private final PiiBreachService breaches;

    public AdminPiiBreachController(PiiBreachService breaches) {
        this.breaches = breaches;
    }

    @GetMapping
    @AdminPermission(menu = MENU, action = "READ")
    public List<Map<String, Object>> list() {
        return breaches.list();
    }

    @GetMapping("/{incidentNo}")
    @AdminPermission(menu = MENU, action = "READ")
    public PiiBreachService.Detail detail(@PathVariable String incidentNo) {
        return breaches.detail(incidentNo);
    }

    /** 담당자로 고를 수 있는 관리자 */
    @GetMapping("/options")
    @AdminPermission(menu = MENU, action = "READ")
    public Map<String, Object> options() {
        return Map.of("responsibleAdmins", breaches.responsibleOptions());
    }

    @PostMapping
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<PiiBreachService.Registered> register(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req,
                                                                @RequestBody PiiBreachService.Incident body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(breaches.register(p.adminUserId(), body, req.getRemoteAddr()));
    }

    @GetMapping("/target-template")
    @AdminPermission(menu = MENU, action = "READ")
    public ResponseEntity<byte[]> template() {
        return AdminWarehouseSetupController.excel("pii-breach-targets.xlsx", ExcelForm.template("통지 대상", PiiBreachService.EXCEL_HEADERS));
    }

    /** 통지 내용 채우기·고치기 (적은 칸만) */
    @PutMapping("/{incidentNo}/content")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> content(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String incidentNo,
                                       @RequestBody PiiBreachService.Content b) {
        return Map.of("adminActionLogId", breaches.updateContent(p.adminUserId(), incidentNo, b, req.getRemoteAddr()));
    }

    /** 유출 의심 → 유출 확정·유출 아님 */
    @PostMapping("/{incidentNo}/status")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> status(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String incidentNo, @RequestBody StatusBody b) {
        return Map.of("adminActionLogId", breaches.changeStatus(p.adminUserId(), incidentNo, b.leakStatus(), b.judgedAt(), b.memo(), req.getRemoteAddr()));
    }

    /** 담당자 바꾸기 */
    @PutMapping("/{incidentNo}/responsible")
    @AdminPermission(menu = MENU, action = "WRITE")
    public Map<String, Object> responsible(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String incidentNo, @RequestBody ResponsibleBody b) {
        return Map.of("adminActionLogId", breaches.assign(p.adminUserId(), incidentNo, b.responsibleAdminUserId(), req.getRemoteAddr()));
    }

    /**
     * 통지 대상 올리기. kind는 SUSPECTED·CONFIRMED·ADDITIONAL·NOT_LEAKED. 의심·확정은 회원번호 엑셀(file, 없어도 됨)과 다운로드 접속 기록 ID,
     * 확정은 의심 통지를 받은 사람 모두(includeSuspected)도. 추가·유출 아님은 앞서 통지받은 사람으로 서버가 정하고 noticeDesc에 내용을 적는다
     */
    @PostMapping("/{incidentNo}/notice-requests")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<PiiBreachService.Requested> request(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String incidentNo,
                                                              @RequestParam("kind") String kind,
                                                              @RequestParam(value = "includeSuspected", defaultValue = "false") boolean includeSuspected,
                                                              @RequestParam(value = "allConfirmedSent", defaultValue = "false") boolean allConfirmedSent,
                                                              @RequestParam(value = "noticeDesc", required = false) String noticeDesc,
                                                              @RequestParam(value = "foundAt", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime foundAt,
                                                              @RequestPart(value = "file", required = false) MultipartFile file,
                                                              @RequestParam(value = "downloadAccessLogIds", required = false) List<Long> downloadAccessLogIds)
            throws IOException {
        byte[] body = file == null ? null : file.getBytes();
        return ResponseEntity.status(HttpStatus.CREATED).body(breaches.request(p.adminUserId(), incidentNo,
                new PiiBreachService.NoticeRequest(kind, body, downloadAccessLogIds, includeSuspected, noticeDesc, foundAt, allConfirmedSent), req.getRemoteAddr()));
    }

    @PostMapping("/{incidentNo}/send")
    @AdminPermission(menu = MENU, action = "APPROVE")
    public PiiBreachService.Sent send(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String incidentNo, @RequestBody SendBody b) {
        return breaches.send(p.adminUserId(), incidentNo, b.noticeRequestLogId(), b.targetCnt(), req.getRemoteAddr());
    }

    /** 게시 시작·종료, 신고, 종결 기록 */
    @PostMapping("/{incidentNo}/steps")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<Map<String, Object>> step(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String incidentNo,
                                                    @RequestBody StepBody b) {
        long id = breaches.step(p.adminUserId(), incidentNo, b.step(), b.memo(), req.getRemoteAddr());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("adminActionLogId", id));
    }
}
