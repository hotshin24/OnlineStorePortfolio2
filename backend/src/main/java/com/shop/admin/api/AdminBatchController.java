package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.batch.admin.BatchAdminService;
import com.shop.batch.admin.BatchAdminService.Settings;
import com.shop.batch.admin.BatchViews.Accepted;
import com.shop.batch.admin.BatchViews.JobView;
import com.shop.batch.admin.BatchViews.RunPage;
import com.shop.batch.admin.BatchViews.RunView;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 배치 운영 API 9개 (배치 BT-57 A, 구현 IM-436 A·IM-654 A). 조회는 (SYS_BATCH, READ), 수동 실행·재실행은 (SYS_BATCH, WRITE),
 * 1차 시드에서 둘 다 최고 관리자 역할만 가진다 (관리자 AD-40 B, IM-435 A). 실행 관리자는 실행 행에 남고 작업 로그는 쓰지 않는다 (IM-435 A).
 * 사용 중지·재개와 운영 칸 고치기는 (SYS_BATCH, WRITE)이고 작업 로그를 1행 남긴다(재개하면 작업 행의 중지 사유가 지워지므로 로그에 사유를 남김).
 */
@RestController
@RequestMapping("/api/admin")
public class AdminBatchController {

    public record RunRequest(@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate baseDt) {}

    /** seenUseStatusChangedAt: 화면에서 본 작업의 useStatusChangedAt (한 번도 바뀌지 않았으면 null) */
    public record StopRequest(String reason, LocalDateTime seenUseStatusChangedAt) {}

    public record ResumeRequest(LocalDateTime seenUseStatusChangedAt) {}

    public record SettingsRequest(Settings to, Settings seen) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final BatchAdminService service;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminBatchController(BatchAdminService service, ActionLogWriter actionLog, Clock clock) {
        this.service = service;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    @GetMapping("/batch-jobs")
    @AdminPermission(menu = "SYS_BATCH", action = "READ")
    public List<JobView> jobs() {
        return service.jobs();
    }

    /** 운영 칸 담당 관리자 고를 값 (구현 IM-719 A): 관리자 계정 조회 권한 없이 배치 READ로 */
    public record JobOptions(List<Map<String, Object>> admins) {}

    @GetMapping("/batch-jobs/options")
    @AdminPermission(menu = "SYS_BATCH", action = "READ")
    public JobOptions options() {
        return new JobOptions(service.activeAdmins());
    }

    @GetMapping("/batch-jobs/{jobCd}")
    @AdminPermission(menu = "SYS_BATCH", action = "READ")
    public JobView job(@PathVariable String jobCd) {
        return service.job(jobCd);
    }

    @GetMapping("/batch-runs")
    @AdminPermission(menu = "SYS_BATCH", action = "READ")
    public RunPage runs(@RequestParam(required = false) String jobCd, @RequestParam(required = false) String status,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                        @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return service.runs(jobCd, status, from, to, page, size);
    }

    @GetMapping("/batch-runs/{runId}")
    @AdminPermission(menu = "SYS_BATCH", action = "READ")
    public RunView run(@PathVariable long runId) {
        return service.run(runId);
    }

    @PostMapping("/batch-jobs/{jobCd}/stop")
    @AdminPermission(menu = "SYS_BATCH", action = "WRITE")
    public JobView stop(@AuthenticationPrincipal AdminPrincipal admin, HttpServletRequest req, @PathVariable String jobCd, @RequestBody StopRequest b) {
        JobView j = service.stop(jobCd, b.reason(), b.seenUseStatusChangedAt());
        log(admin, req, "STATUS_CHANGE", j, Map.of("jobCd", jobCd, "useYn", "N", "reason", j.stopReasonCn));
        return j;
    }

    @PostMapping("/batch-jobs/{jobCd}/resume")
    @AdminPermission(menu = "SYS_BATCH", action = "WRITE")
    public JobView resume(@AuthenticationPrincipal AdminPrincipal admin, HttpServletRequest req, @PathVariable String jobCd, @RequestBody ResumeRequest b) {
        JobView j = service.resume(jobCd, b.seenUseStatusChangedAt());
        log(admin, req, "STATUS_CHANGE", j, Map.of("jobCd", jobCd, "useYn", "Y"));
        return j;
    }

    @PutMapping("/batch-jobs/{jobCd}/settings")
    @AdminPermission(menu = "SYS_BATCH", action = "WRITE")
    public JobView settings(@AuthenticationPrincipal AdminPrincipal admin, HttpServletRequest req, @PathVariable String jobCd, @RequestBody SettingsRequest b) {
        JobView j = service.updateSettings(jobCd, b.to(), b.seen());
        log(admin, req, "UPDATE", j, Map.of("jobCd", jobCd, "before", b.seen(), "after", b.to()));
        return j;
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, JobView j, Map<String, Object> ref) {
        actionLog.write(p.adminUserId(), type, "SYS_BATCH", req.getRemoteAddr(), JSON.writeValueAsString(new TreeMap<>(ref)), LocalDateTime.now(clock),
                "SYS_BATCH_JOB", j.batchJobId);
    }

    @PostMapping("/batch-jobs/{jobCd}/runs")
    @AdminPermission(menu = "SYS_BATCH", action = "WRITE")
    public ResponseEntity<Accepted> manualRun(@AuthenticationPrincipal AdminPrincipal admin, @PathVariable String jobCd,
                                              @RequestBody(required = false) RunRequest body) {
        return ResponseEntity.accepted().body(service.manualRun(jobCd, body == null ? null : body.baseDt(), admin.adminUserId()));
    }

    @PostMapping("/batch-runs/{runId}/rerun")
    @AdminPermission(menu = "SYS_BATCH", action = "WRITE")
    public ResponseEntity<Accepted> rerun(@AuthenticationPrincipal AdminPrincipal admin, @PathVariable long runId) {
        return ResponseEntity.accepted().body(service.rerun(runId, admin.adminUserId()));
    }
}
