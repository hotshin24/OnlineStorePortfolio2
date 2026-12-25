package com.shop.order.api;

import com.shop.admin.web.AdminPermission;
import com.shop.order.service.OrderNoticeAdminService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 관리자 주문 알림 API 2개 (구현 IM-234 A): 발송 이력 조회, 계약 서면 다시 보내기 */
@RestController
@RequestMapping("/api/admin/orders/{orderNo}")
public class AdminOrderNoticeController {

    private final OrderNoticeAdminService service;

    public AdminOrderNoticeController(OrderNoticeAdminService service) {
        this.service = service;
    }

    @GetMapping("/notifications")
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "READ")
    public List<Map<String, Object>> list(@PathVariable String orderNo) {
        return service.list(orderNo);
    }

    @PostMapping("/contract-document/resend")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SYS_NOTIFICATION", action = "WRITE")
    public Map<String, Object> resend(@PathVariable String orderNo, @RequestParam int seenCnt) {
        return service.resendContract(orderNo, seenCnt);
    }
}
