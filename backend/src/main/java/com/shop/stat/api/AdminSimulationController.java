package com.shop.stat.api;

import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.stat.service.SalesSimulation;
import com.shop.stat.service.SalesSimulation.Assumption;
import com.shop.stat.service.SimulationService;
import com.shop.stat.service.SimulationService.View;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 할인 시뮬레이터 API 2개 (AI-206 A). 조회만 한다: 가격과 재고를 바꾸지 않고 기록도 남기지 않는다. AI가 꺼져 있어도 된다.
 * scenarios는 "할인율:주문량 변화"를 쉼표로 이은 1~3개다. 예: 20:30,30:50
 */
@RestController
@RequestMapping("/api/admin/stats")
public class AdminSimulationController {

    private static final Pattern PAIR = Pattern.compile("([0-9]{1,2}):(-?[0-9]{1,3})");

    private final SimulationService simulation;

    public AdminSimulationController(SimulationService simulation) { this.simulation = simulation; }

    /** 전체 매출에 할인율과 주문량 변화를 넣어 계산 */
    @GetMapping("/sales/simulation")
    @AdminPermission(menu = "SYS_STAT_SALES", action = "READ")
    public View sales(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                      @RequestParam String scenarios, @RequestParam(required = false) Integer costRt) {
        return simulation.sales(from, to, read(scenarios), costRt);
    }

    /** 상품 하나에 할인율과 주문량 변화를 넣어 계산. 재고와 소진일, 할인 한도도 봄 */
    @GetMapping("/products/{styleNo}/simulation")
    @AdminPermission(menu = "SYS_STAT_PRODUCT", action = "READ")
    public View product(@AuthenticationPrincipal AdminPrincipal admin, @PathVariable String styleNo,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                        @RequestParam String scenarios, @RequestParam(required = false) Integer costRt) {
        View v = simulation.product(admin.adminUserId(), styleNo, from, to, read(scenarios), costRt);
        if (v == null) throw new BusinessException(ErrorCode.STYLE_NOT_FOUND, "이 품번의 상품이 없습니다.");
        return v;
    }

    static List<Assumption> read(String scenarios) {
        String[] parts = scenarios.split(",", -1);
        if (parts.length > SalesSimulation.SCENARIO_MAX) throw bad();
        return Arrays.stream(parts).map(s -> {
            Matcher m = PAIR.matcher(s);
            if (!m.matches()) throw bad();
            try {
                return new Assumption(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
            } catch (IllegalArgumentException e) {
                throw bad();
            }
        }).toList();
    }

    private static BusinessException bad() {
        return new BusinessException(ErrorCode.INVALID_REQUEST, "할인율은 0~" + SalesSimulation.DISCOUNT_MAX + "%, 주문량 변화는 " + SalesSimulation.CHANGE_MIN + "~" + SalesSimulation.CHANGE_MAX + "%의 정수로 "
                + SalesSimulation.SCENARIO_MAX + "개까지 넣을 수 있습니다.");
    }
}
