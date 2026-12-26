package com.shop.stat.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.stat.service.SeasonStatService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 시즌마다 목표 금액과 실적 (경영 통계 대시보드). 달성률은 주지 않는다. 목표는 (PRD_MASTER, READ)도 있어야 보인다 */
@RestController
public class AdminSeasonStatController {

    private final SeasonStatService seasons;

    public AdminSeasonStatController(SeasonStatService seasons) { this.seasons = seasons; }

    @GetMapping("/api/admin/stats/seasons")
    @AdminPermission(menu = "SYS_STAT_PRODUCT", action = "READ")
    public Map<String, Object> seasons(@AuthenticationPrincipal AdminPrincipal admin, @RequestParam(defaultValue = "6") int limit) {
        return seasons.seasons(admin.adminUserId(), limit);
    }
}
