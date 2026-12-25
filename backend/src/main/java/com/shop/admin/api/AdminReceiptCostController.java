package com.shop.admin.api;

import com.shop.admin.web.AdminPermission;
import com.shop.landedcost.mapper.ReceiptCostMapper.Filter;
import com.shop.landedcost.service.ReceiptCostQueryService;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 입고 원가 관리자 API (4차, WC-407 A). 조회뿐이고, 메뉴 SCM_IMPORT_COST를 재무와 함께 써서 브랜드 범위가 없다 (AD-34 A) */
@RestController
@RequestMapping("/api/admin/receipt-costs")
public class AdminReceiptCostController {

    private final ReceiptCostQueryService costs;

    public AdminReceiptCostController(ReceiptCostQueryService costs) { this.costs = costs; }

    @GetMapping
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public Map<String, Object> list(@RequestParam(required = false) String purchaseOrderNo, @RequestParam(required = false) String styleNo, @RequestParam(required = false) String status,
                                    @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to, @RequestParam(defaultValue = "1") int page,
                                    @RequestParam(defaultValue = "50") int size) {
        return costs.list(new Filter(purchaseOrderNo, styleNo, status, from, to), page, size);
    }

    /** 사이즈·컬러별 평균 원가와 승인한 목표 원가 */
    @GetMapping("/summary")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public List<Map<String, Object>> summary(@RequestParam String purchaseOrderNo) { return costs.summary(purchaseOrderNo); }
}
