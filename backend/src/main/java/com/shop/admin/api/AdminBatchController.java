package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.batch.admin.BatchAdminService;
import com.shop.batch.admin.BatchViews.Accepted;
import com.shop.batch.admin.BatchViews.JobView;
import com.shop.batch.admin.BatchViews.RunPage;
import com.shop.batch.admin.BatchViews.RunView;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * 배치 운영 API 6개 (배치 BT-57 A, 구현 IM-436 A). 조회는 (SYS_BATCH, READ), 수동 실행·재실행은 (SYS_BATCH, WRITE),
 * 1차 시드에서 둘 다 최고 관리자 역할만 가진다 (관리자 AD-40 B, IM-435 A). 실행 관리자는 실행 행에 남고 작업 로그는 쓰지 않는다 (IM-435 A).
 */
@RestController
@RequestMapping("/api/admin")
public class AdminBatchController {

    public record RunRequest(@DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate baseDt) {}

    private final BatchAdminService service;

    public AdminBatchController(BatchAdminService service) {
        this.service = service;
    }

    @GetMapping("/batch-jobs")
    @AdminPermission(menu = "SYS_BATCH", action = "READ")
    public List<JobView> jobs() {
        return service.jobs();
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
