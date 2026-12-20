package com.shop.admin.api;

import com.shop.admin.home.AdminHomeService;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 관리자 홈 (관리자 29, 구현 IM-939 A·IM-940 B·IM-941 A). 숫자·코드만이라 열람 사유·접속 기록 없음.
 * 할 일은 로그인한 관리자 누구나(권한 있는 칸만), 주문 처리 현황은 주문 조회, 발송 실패는 알림 조회 권한.
 */
@RestController
@RequestMapping("/api/admin/home")
public class AdminHomeController {

    private final AdminHomeService home;

    public AdminHomeController(AdminHomeService home) {
        this.home = home;
    }

    @GetMapping("/todo")
    public AdminHomeService.Todo todo(@AuthenticationPrincipal AdminPrincipal p) {
        return home.todo(p.adminUserId());
    }

    @GetMapping("/order-flow")
    @AdminPermission(menu = "ORD_ORDER", action = "READ")
    public List<Map<String, Object>> orderFlow(@RequestParam(defaultValue = "30") int days) {
        return home.orderFlow(days);
    }

    @GetMapping("/failed-sends")
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "READ")
    public AdminHomeService.FailedSends failedSends() {
        return home.failedSends();
    }
}
