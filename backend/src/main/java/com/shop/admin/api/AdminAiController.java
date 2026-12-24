package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.ai.run.AiEngine;
import com.shop.ai.run.AiRunService;
import com.shop.ai.run.AiUsageService;
import com.shop.ai.run.AiVersionService;
import com.shop.ai.tool.AiSubject;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 관리자 AI 도우미 (AI-77 B). 접수하면 202로 바로 돌아오고 화면이 실행 번호로 상태를 묻는다.
 * 메뉴 권한은 도우미마다 다르므로 서비스가 접수·조회 때 확인하고, 도구를 부를 때마다 관문이 다시 확인한다.
 */
@RestController
@RequestMapping("/api/admin/ai")
public class AdminAiController {

    private final AiRunService runs;
    private final AiVersionService versions;
    private final AiEngine engine;
    private final AiUsageService usage;

    public AdminAiController(AiRunService runs, AiVersionService versions, AiEngine engine, AiUsageService usage) {
        this.runs = runs;
        this.versions = versions;
        this.engine = engine;
        this.usage = usage;
    }

    /** 내가 쓸 수 있는 도우미 */
    @GetMapping("/agents")
    public List<AiRunService.Agent> agents(@AuthenticationPrincipal AdminPrincipal p) { return runs.agents(subject(p)); }

    /** 질문 접수: 새로 받으면 202, 같은 요청 키면 200 */
    @PostMapping("/runs")
    public ResponseEntity<Map<String, Object>> start(@AuthenticationPrincipal AdminPrincipal p, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                     @RequestBody AiRunService.Start body) {
        return respond(runs.accept(subject(p), null, key, body));
    }

    /** 상태와 답 (본인 것만) */
    @GetMapping("/runs/{runNo}")
    public Map<String, Object> get(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String runNo) { return runs.get(subject(p), runNo); }

    /** 취소 요청: 202, 이미 끝났으면 200 */
    @PostMapping("/runs/{runNo}/cancel")
    public ResponseEntity<Map<String, Object>> cancel(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String runNo) { return respond(runs.cancel(subject(p), runNo)); }

    /** 설정 버전 목록 (최고 관리자) */
    @GetMapping("/agent-versions")
    public List<Map<String, Object>> versions(@AuthenticationPrincipal AdminPrincipal p) {
        return versions.list(p.adminUserId()).stream().map(v -> {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("aiAgentVersionId", v.aiAgentVersionId);
            m.put("agentCd", v.aiAgentCd);
            m.put("agentVer", v.agentVer);
            m.put("status", v.agentVersionStatusCd);
            m.put("modelVendorCd", v.modelVendorCd);
            m.put("modelNm", v.modelNm);
            m.put("runCostLimitAmt", v.runCostLimitAmt);
            m.put("useStartedAt", v.useStartedAt);
            m.put("useEndedAt", v.useEndedAt);
            return m;
        }).toList();
    }

    /** 이 설정 버전을 쓰기 시작 (최고 관리자, 작업 로그) */
    @PostMapping("/agent-versions/{id}/start")
    public ResponseEntity<Void> startVersion(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        versions.start(p.adminUserId(), req.getRemoteAddr(), id, engine.definitions());
        return ResponseEntity.noContent().build();
    }

    /** 사용량과 비용. 기본 최근 7일, 최대 92일 */
    @GetMapping("/usage")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> usage(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return usage.usage(from, to); }

    /** 실행 목록 (질문과 이용자는 없음) */
    @GetMapping("/usage/runs")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> usageRuns(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, @RequestParam(required = false) String agentCd,
                                         @RequestParam(required = false) String status, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return usage.runs(from, to, agentCd, status, page, size);
    }

    private static ResponseEntity<Map<String, Object>> respond(AiRunService.Accepted a) { return ResponseEntity.status(a.created() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(a.run()); }

    private static AiSubject subject(AdminPrincipal p) { return new AiSubject.Admin(p.adminUserId(), p.adminSessionId()); }
}
