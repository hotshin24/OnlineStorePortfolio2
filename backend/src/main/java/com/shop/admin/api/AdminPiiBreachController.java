package com.shop.admin.api;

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

    public record SendBody(int targetCnt) {}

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

    /** 통지 대상 올리기: 회원번호 엑셀(file, 없어도 됨)과 다운로드 접속 기록 ID(downloadAccessLogIds) */
    @PostMapping("/{incidentNo}/notice-requests")
    @AdminPermission(menu = MENU, action = "WRITE")
    public ResponseEntity<PiiBreachService.Requested> request(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String incidentNo,
                                                              @RequestPart(value = "file", required = false) MultipartFile file,
                                                              @RequestParam(value = "downloadAccessLogIds", required = false) List<Long> downloadAccessLogIds)
            throws IOException {
        byte[] body = file == null ? null : file.getBytes();
        return ResponseEntity.status(HttpStatus.CREATED).body(breaches.request(p.adminUserId(), incidentNo, body, downloadAccessLogIds, req.getRemoteAddr()));
    }

    @PostMapping("/{incidentNo}/send")
    @AdminPermission(menu = MENU, action = "APPROVE")
    public PiiBreachService.Sent send(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable String incidentNo, @RequestBody SendBody b) {
        return breaches.send(p.adminUserId(), incidentNo, b.targetCnt(), req.getRemoteAddr());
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
