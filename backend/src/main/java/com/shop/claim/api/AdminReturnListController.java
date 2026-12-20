package com.shop.claim.api;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPrincipal;
import com.shop.claim.service.ReturnListService;
import com.shop.claim.service.ReturnListService.Page;
import com.shop.claim.service.ReturnListService.Search;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 반품 목록 (관리자 35, 구현 IM-958 A). 주문 조회 또는 출고 조회 권한 중 하나면 열린다(메뉴가 둘이라 여기서 확인).
 * 주문 조회 권한이 있으면 전부, 출고 조회 권한만 있으면 담당 창고에서 나간 상품만. 이름·연락처·고객이 쓴 글은 주지 않아 열람 사유가 없다.
 */
@RestController
public class AdminReturnListController {
    private final ReturnListService returns;
    private final AdminAuthorization authz;

    public AdminReturnListController(ReturnListService returns, AdminAuthorization authz) {
        this.returns = returns;
        this.authz = authz;
    }

    @GetMapping("/api/admin/returns")
    public Page list(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String status, @RequestParam(required = false) String reason,
                     @RequestParam(required = false) String fault, @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
                     @RequestParam(required = false) String orderNo, @RequestParam(required = false) String claimNo,
                     @RequestParam(defaultValue = "false") boolean late, @RequestParam(defaultValue = "desc") String sort,
                     @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return returns.list(new Search(blank(status), blank(reason), blank(fault), from, to, blank(orderNo), blank(claimNo), late, "asc".equals(sort),
                scopes(p.adminUserId())), page, size);
    }

    private List<Long> scopes(long adminUserId) {
        if (authz.permissions(adminUserId).contains("ORD_ORDER:READ")) return null;
        authz.requirePermission(adminUserId, "DLV_SHIPMENT", "READ");
        List<Long> ws = authz.warehouseScopes(adminUserId);
        return ws.contains(-1L) ? null : ws;
    }

    private static String blank(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}
