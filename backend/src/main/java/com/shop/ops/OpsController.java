package com.shop.ops;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 운영 관제센터 (구현 IM-1052~IM-1055). 읽기만 하고 고치는 주소는 없다. 새 메뉴를 만들지 않고 있는 권한을 쓴다: 메뉴 권한(AI는 SYS_AI, 나머지는 SYS_BATCH 조회)에 더해 최고 관리자만.
 * 숫자와 코드만 나가고 개인정보가 없어 열람 사유와 접속 기록이 없다.
 */
@RestController
@RequestMapping("/api/admin/ops")
public class OpsController {

    private final SystemMonitor system;
    private final AiOpsService ai;
    private final IntegrityService integrity;
    private final TestResultService tests;
    private final StorageService storage;
    private final AdminAuthorization authz;

    public OpsController(SystemMonitor system, AiOpsService ai, IntegrityService integrity, TestResultService tests, StorageService storage, AdminAuthorization authz) {
        this.system = system;
        this.ai = ai;
        this.integrity = integrity;
        this.tests = tests;
        this.storage = storage;
        this.authz = authz;
    }

    /** 이 서버의 지금 값과 최근 흐름. points는 5초 간격의 칸 수 (기본 15분 전부) */
    @GetMapping("/system")
    @AdminPermission(menu = "SYS_BATCH", action = "READ")
    public Map<String, Object> system(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(defaultValue = "" + SystemMonitor.KEEP) int points) {
        requireSuper(p);
        return system.view(Math.clamp(points, 0, SystemMonitor.KEEP));
    }

    /** 도는 실행, 방금 끝난 실행, 오늘 합계 */
    @GetMapping("/ai")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> ai(@AuthenticationPrincipal AdminPrincipal p) {
        requireSuper(p);
        return ai.now();
    }

    /** 실행 한 건의 호출 순서와 자식 */
    @GetMapping("/ai/runs/{runNo}")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public OpsReader.Reading<Map<String, Object>> aiRun(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String runNo) {
        requireSuper(p);
        return ai.run(runNo);
    }

    /** 도메인별 검증 상태 */
    @GetMapping("/integrity")
    @AdminPermission(menu = "SYS_BATCH", action = "READ")
    public OpsReader.Reading<Map<String, Object>> integrity(@AuthenticationPrincipal AdminPrincipal p) {
        requireSuper(p);
        return integrity.view();
    }

    /** 미리 잰 부하·장애 시험 결과. 지금 값이 아니다 */
    @GetMapping("/test-results")
    @AdminPermission(menu = "SYS_BATCH", action = "READ")
    public TestResultService.Results testResults(@AuthenticationPrincipal AdminPrincipal p) {
        requireSuper(p);
        return tests.read();
    }

    /** 표와 도메인의 크기, 바깥에서 잰 디스크와 백업, 보관과 파기. 1시간마다 읽어 둔 값이고 이 주소는 DB를 읽지 않는다 */
    @GetMapping("/storage")
    @AdminPermission(menu = "SYS_BATCH", action = "READ")
    public Map<String, Object> storage(@AuthenticationPrincipal AdminPrincipal p) {
        requireSuper(p);
        return storage.view();
    }

    /**
     * 여섯 API 모두 최고 관리자만 (사용자 조건 4, 총괄 결정). SYS_BATCH 조회는 개인정보 보호 담당도 파기 작업 확인용으로 갖고,
     * SYS_AI 조회는 지금은 최고 관리자뿐이지만 역할 화면에서 다른 역할에 줄 수 있다. 도는 실행과 서버 내부 값이 함께 열리지 않게 역할까지 본다.
     */
    private void requireSuper(AdminPrincipal p) {
        if (!authz.isSuperAdmin(p.adminUserId())) throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "최고 관리자만 볼 수 있습니다.");
    }
}
