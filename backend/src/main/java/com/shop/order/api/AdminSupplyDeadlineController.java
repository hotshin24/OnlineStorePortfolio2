package com.shop.order.api;

import com.shop.admin.web.AdminPermission;
import com.shop.order.service.SupplyDeadlineService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 공급 기한 목록 (구현 IM-606 A): 매일 감시와 같은 대상에 남은 수량과 차단 사유. 개인정보가 없어 조회 사유·접속 기록은 없다 */
@RestController
@RequestMapping("/api/admin/orders/supply-deadlines")
public class AdminSupplyDeadlineController {

    private final SupplyDeadlineService service;

    public AdminSupplyDeadlineController(SupplyDeadlineService service) {
        this.service = service;
    }

    @GetMapping
    @AdminPermission(menu = "ORD_ORDER", action = "READ")
    public SupplyDeadlineService.Result list(@RequestParam(required = false) String reason, @RequestParam(defaultValue = "1") int page,
                                             @RequestParam(defaultValue = "50") int size) {
        return service.list(reason, page, size);
    }
}
