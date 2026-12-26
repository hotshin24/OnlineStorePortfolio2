package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.ai.run.AiContestService;
import com.shop.ai.run.AiEngine;
import com.shop.ai.run.AiRunService;
import com.shop.ai.run.AiServiceStatus;
import com.shop.ai.run.AiTestRunService;
import com.shop.ai.run.AiUsageService;
import com.shop.ai.run.AiVersionService;
import com.shop.ai.run.AiVirtualCustomers;
import com.shop.ai.tool.AiSubject;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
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
import java.util.UUID;

/**
 * 관리자 AI 도우미 (AI-77 B). 접수하면 202로 바로 돌아오고 화면이 실행 번호로 상태를 묻는다.
 * 메뉴 권한은 도우미마다 다르므로 서비스가 접수·조회 때 확인하고, 도구를 부를 때마다 관문이 다시 확인한다.
 */
@RestController
@RequestMapping("/api/admin/ai")
public class AdminAiController {

    private static final String VIRTUAL = "VIRTUAL_CUSTOMER";

    private final AiRunService runs;
    private final AiVersionService versions;
    private final AiEngine engine;
    private final AiUsageService usage;
    private final AiVirtualCustomers customers;
    private final AiTestRunService tests;
    private final AiContestService contests;
    private final AiServiceStatus status;

    public AdminAiController(AiRunService runs, AiVersionService versions, AiEngine engine, AiUsageService usage, AiVirtualCustomers customers, AiTestRunService tests, AiContestService contests, AiServiceStatus status) {
        this.runs = runs;
        this.versions = versions;
        this.engine = engine;
        this.usage = usage;
        this.customers = customers;
        this.tests = tests;
        this.contests = contests;
        this.status = status;
    }

    /** 내가 쓸 수 있는 도우미 */
    @GetMapping("/agents")
    public List<AiRunService.Agent> agents(@AuthenticationPrincipal AdminPrincipal p) { return runs.agents(subject(p)); }

    /** 질문 접수: 새로 받으면 202, 같은 요청 키면 200 */
    @PostMapping("/runs")
    public ResponseEntity<Map<String, Object>> start(@AuthenticationPrincipal AdminPrincipal p, @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                     @RequestBody AiRunService.Start body) {
        if (testing() && VIRTUAL.equals(body.agentCd()))   // 시험 한 차례를 엶: 질문이 없다
            return respond(runs.accept(subject(p), null, key == null ? UUID.randomUUID().toString() : key, new AiRunService.Start(VIRTUAL, null, "가상 고객 시험", null)));
        return respond(runs.accept(subject(p), null, key, body));
    }

    /** 상태와 답 (본인 것만) */
    @GetMapping("/runs/{runNo}")
    public Map<String, Object> get(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String runNo) {
        Map<String, Object> customer = testing() ? customers.get(subject(p), runNo) : null;
        return customer != null ? customer : runs.get(subject(p), runNo);
    }

    /** 취소 요청: 202, 이미 끝났으면 200 */
    @PostMapping("/runs/{runNo}/cancel")
    public ResponseEntity<Map<String, Object>> cancel(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String runNo) {
        AiVirtualCustomers.Asked customer = testing() ? customers.cancel(subject(p), runNo) : null;
        if (customer != null) return ResponseEntity.status(customer.created() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(customer.run());
        AiRunService.Accepted a = runs.cancel(subject(p), runNo);
        if (testing() && a.created()) customers.cancelAll(subject(p), runNo);
        return respond(a);
    }

    /** 가상 고객 한 명 시작 (시험 환경만). 사람 수나 예산이 모자라면 429이고 행을 만들지 않는다 */
    @PostMapping("/runs/{runNo}/customers")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public ResponseEntity<Map<String, Object>> startCustomer(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String runNo, @RequestBody AiVirtualCustomers.Customer body) {
        requireTesting();
        return ResponseEntity.status(HttpStatus.CREATED).body(customers.start(subject(p), runNo, body));
    }

    /** 가상 고객의 다음 행동 요청 (시험 환경만): 새 단계면 202, 같은 단계를 다시 보내면 200 */
    @PostMapping("/runs/{runNo}/steps")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public ResponseEntity<Map<String, Object>> step(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String runNo, @RequestBody AiVirtualCustomers.Step body) {
        requireTesting();
        AiVirtualCustomers.Asked a = customers.step(subject(p), runNo, body);
        return ResponseEntity.status(a.created() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(a.run());
    }

    private boolean testing() { return engine.definitions().containsKey(VIRTUAL); }

    private void requireTesting() {
        if (!testing()) throw new BusinessException(ErrorCode.AI_NOT_FOUND, "없는 기능입니다.");
    }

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

    /** AI 서비스마다 지금 새 요청을 받는지와 받지 않는 까닭. 읽기만 하고, 검증이 끝났는지는 말하지 않는다 */
    @GetMapping("/services")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public AiServiceStatus.All services() { return status.read(); }

    /** 사용량과 비용. 기본 최근 7일, 최대 92일 */
    @GetMapping("/usage")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> usage(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return usage.usage(from, to); }

    /** 날마다의 실행과 비용. 실제 모델과 테스트 모델을 따로. 기본 최근 7일, 최대 92일 */
    @GetMapping("/usage/daily")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> usageDaily(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) { return usage.daily(from, to); }

    /** 실행 목록 (질문과 이용자는 없음) */
    @GetMapping("/usage/runs")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> usageRuns(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, @RequestParam(required = false) String agentCd,
                                         @RequestParam(required = false) String status, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return usage.runs(from, to, agentCd, status, page, size);
    }

    /** 가상 고객 시험 차례 목록. 읽기만 한다 */
    @GetMapping("/test-runs")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> testRuns(@RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "20") int size) { return tests.list(page, size); }

    /** 시험 한 차례: 고객마다 상태, 판정, 쓴 양 */
    @GetMapping("/test-runs/{runNo}")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> testRun(@PathVariable String runNo) { return tests.get(runNo); }

    /** 고객 한 명의 행동 이력 */
    @GetMapping("/test-runs/{runNo}/customers/{customerNo}/steps")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public List<?> testSteps(@PathVariable String runNo, @PathVariable String customerNo) { return tests.steps(runNo, customerNo); }

    /** AI 쇼핑 대회의 미리 돌린 결과 목록. 파일을 읽기만 한다 */
    @GetMapping("/contests")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> contests() { return contests.list(); }

    /** 대회 한 회: 고객 네 명의 결과와 행동 이력. 순위는 없다 */
    @GetMapping("/contests/{contestId}")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> contest(@PathVariable String contestId) { return contests.get(contestId); }

    private static ResponseEntity<Map<String, Object>> respond(AiRunService.Accepted a) { return ResponseEntity.status(a.created() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(a.run()); }

    private static AiSubject.Admin subject(AdminPrincipal p) { return new AiSubject.Admin(p.adminUserId(), p.adminSessionId()); }
}
