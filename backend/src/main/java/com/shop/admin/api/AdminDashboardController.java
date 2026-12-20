package com.shop.admin.api;

import com.shop.admin.dashboard.AdminDashboardService;
import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.PiiQuery;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 관리자 33 대시보드 (구현 IM-951~IM-953). 대시보드는 그 대시보드가 쓰는 메뉴 READ 중 하나라도 있으면 열고(서비스가 확인),
 * 권한 없는 구역은 응답에 넣지 않는다. 숫자·코드·상품명만이라 열람 사유·접속 기록이 없고,
 * 회원 이름(가림)이 나오는 최근 가입 회원만 회원 목록과 같은 열람 사유·접속 기록(BULK_VIEW)을 쓴다.
 */
@RestController
@RequestMapping("/api/admin/dashboards")
public class AdminDashboardController {

    private final AdminDashboardService dashboards;
    private final PiiAccessLogger accessLog;

    public AdminDashboardController(AdminDashboardService dashboards, PiiAccessLogger accessLog) {
        this.dashboards = dashboards;
        this.accessLog = accessLog;
    }

    @GetMapping("/{name}")
    public AdminDashboardService.Dashboard dashboard(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String name,
                                                     @RequestParam(required = false) Integer days) {
        return dashboards.dashboard(p.adminUserId(), name, days);
    }

    @GetMapping("/members/recent")
    @AdminPermission(menu = "MBR_MEMBER", action = "READ")
    @PiiQuery(type = "BULK_VIEW")
    public List<Map<String, Object>> recentMembers(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req) {
        List<Map<String, Object>> rows = dashboards.recentMembers();
        accessLog.success(req, p.adminUserId(), p.adminSessionId(), "BULK_VIEW", "MBR_MEMBER", PiiAccessLogger.Subject.NONE,
                "회원 대시보드 최근 가입 회원 10명", rows.size());
        return rows;
    }
}
