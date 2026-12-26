package com.shop.admin.api;

import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.service.AdminAuthorization;
import com.shop.importing.mapper.CargoShipmentMapper;
import com.shop.importing.mapper.CargoShipmentMapper.Filter;
import com.shop.importing.service.CargoQueryService;
import com.shop.importing.service.CargoShipmentService;
import com.shop.importing.service.ExchangeRateService;
import com.shop.importing.service.LandedCostChargeService;
import com.shop.sourcing.service.SourcingQueryService.Page;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 해외 조달 관리자 API (생산·소싱 WC-409 A, WC-413 A, WC-414 A). 메뉴 SCM_IMPORT_COST. 환율은 담당 범위가 없고, 선적과 부대비는 담당 브랜드만 고친다 */
@RestController
@RequestMapping("/api/admin")
public class AdminImportController {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record NewRate(String currencyCd, String exchangeRateTypeCd, LocalDate applyStartDt, LocalDate applyEndDt, LocalDate rateNoticeDt, BigDecimal exchangeRateVal) {}

    public record CorrectRate(BigDecimal exchangeRateVal, LocalDate rateNoticeDt, String reason) {}

    /** updatedAt은 화면에서 본 마지막 수정 일시. 한 번도 고치지 않았으면 null */
    public record ShipmentEdit(LocalDateTime updatedAt, CargoShipmentService.Form shipment) {}

    public record ShipmentCorrection(LocalDateTime updatedAt, LocalDateTime departedAt, List<CargoShipmentService.QtyFix> items, String reason) {}

    public record Arrival(LocalDateTime updatedAt, LocalDateTime arrivedAt) {}

    public record Customs(LocalDateTime updatedAt, CargoShipmentService.CustomsForm customs) {}

    public record Clearance(LocalDateTime updatedAt, LocalDate clearedDt, String importTaxInvoiceNo) {}

    public record Cancel(long rowVer, String reason) {}

    private final ExchangeRateService rates;
    private final CargoShipmentService shipments;
    private final LandedCostChargeService charges;
    private final CargoQueryService queries;
    private final AdminAuthorization authz;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    public AdminImportController(ExchangeRateService rates, CargoShipmentService shipments, LandedCostChargeService charges, CargoQueryService queries, AdminAuthorization authz, ActionLogWriter actionLog, Clock clock) {
        this.rates = rates;
        this.shipments = shipments;
        this.charges = charges;
        this.queries = queries;
        this.authz = authz;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    /** 상태 STATE_CD: UNVERIFIED(확인 전, 쓰지 않음), IN_USE, CORRECTED(정정됨) */
    @GetMapping("/exchange-rates")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public Page rates(@RequestParam(required = false) String currencyCd, @RequestParam(required = false) String typeCd,
                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                      @RequestParam(defaultValue = "false") boolean unverifiedOnly, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return rates.list(currencyCd, typeCd, from, to, unverifiedOnly, page, size);
    }

    @PostMapping("/exchange-rates")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> register(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody NewRate b) {
        long id = rates.register(b.currencyCd(), b.exchangeRateTypeCd(), b.applyStartDt(), b.applyEndDt(), b.rateNoticeDt(), b.exchangeRateVal());
        log(p, req, "CREATE", id, "환율 등록", b.currencyCd() + " " + b.exchangeRateVal());
        return Map.of("exchangeRateId", id);
    }

    /** 정정 행을 새로 만든다. 확인을 마쳐야 앞의 것을 대신한다 */
    @PostMapping("/exchange-rates/{id}/correct")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> correct(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody CorrectRate b) {
        long n = rates.correct(id, b.exchangeRateVal(), b.rateNoticeDt(), b.reason());
        log(p, req, "CREATE", n, "환율 정정", id + " → " + b.exchangeRateVal());
        return Map.of("exchangeRateId", n);
    }

    @PostMapping("/exchange-rates/{id}/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public void verify(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id) {
        rates.verify(p.adminUserId(), id);
        log(p, req, "APPROVE", id, "환율 확인", null);
    }

    // ---------------------------------------------------------------- 선적과 통관

    /** stage: SHIPPED, ARRIVED, DECLARED, CLEARED */
    @GetMapping("/cargo-shipments")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public Page shipments(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String billOfLadingNo, @RequestParam(required = false) String stage,
                          @RequestParam(required = false) String orderNo, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return queries.shipments(new Filter(billOfLadingNo, stage, orderNo, brands(p)), page, size);
    }

    /** 등록 창의 고를 값: 아직 다 싣지 않은 입고 예정과 업체 */
    @GetMapping("/cargo-shipments/options")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public Map<String, Object> options(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String orderNo) {
        return Map.of("plans", queries.shippable(brands(p), orderNo), "vendors", queries.vendors());
    }

    @GetMapping("/cargo-shipments/{id}")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public Map<String, Object> shipment(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id) {
        List<Long> mine = brands(p);
        Map<String, Object> d = queries.shipment(id);
        if (mine != null && queries.brandsOfShipment(id).stream().noneMatch(mine::contains)) authz.requireBrands(p.adminUserId(), queries.brandsOfShipment(id));
        return d;
    }

    @PostMapping("/cargo-shipments")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> ship(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody CargoShipmentService.Form b) {
        if (b.items() != null) authz.requireBrands(p.adminUserId(), queries.brandsOfPlans(b.items().stream().map(CargoShipmentService.Item::inboundPlanId).filter(java.util.Objects::nonNull).toList()));
        long id = shipments.register(b);
        logShipment(p, req, "CREATE", id, "선적 등록", b.billOfLadingNo());
        return queries.shipment(id);
    }

    @PutMapping("/cargo-shipments/{id}")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> edit(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody ShipmentEdit b) {
        require(p, id);
        shipments.edit(id, b.updatedAt(), b.shipment());
        logShipment(p, req, "UPDATE", id, "선적 고침", null);
        return queries.shipment(id);
    }

    @PostMapping("/cargo-shipments/{id}/correct")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> correct(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody ShipmentCorrection b) {
        require(p, id);
        shipments.correct(id, b.updatedAt(), b.departedAt(), b.items(), b.reason());
        logShipment(p, req, "UPDATE", id, "출항 일시·수량 정정", b.reason());
        return queries.shipment(id);
    }

    @PostMapping("/cargo-shipments/{id}/arrive")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> arrive(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Arrival b) {
        require(p, id);
        shipments.arrive(id, b.updatedAt(), b.arrivedAt());
        logShipment(p, req, "STATUS_CHANGE", id, "선적 도착", null);
        return queries.shipment(id);
    }

    @PutMapping("/cargo-shipments/{id}/customs")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> declare(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Customs b) {
        require(p, id);
        shipments.declare(id, b.updatedAt(), b.customs());
        logShipment(p, req, "UPDATE", id, "수입신고 저장", b.customs().importDeclarationNo());
        return queries.shipment(id);
    }

    @PostMapping("/cargo-shipments/{id}/clear")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> clear(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Clearance b) {
        require(p, id);
        shipments.clear(id, b.updatedAt(), b.clearedDt(), b.importTaxInvoiceNo());
        logShipment(p, req, "STATUS_CHANGE", id, "통관 완료", null);
        return queries.shipment(id);
    }

    // ---------------------------------------------------------------- 부대비 청구

    /** 발주에 붙인 부대비. 선적에 붙인 것은 선적 상세에 있다 */
    @GetMapping("/landed-cost-charges")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public List<Map<String, Object>> chargesOfOrder(@AuthenticationPrincipal AdminPrincipal p, @RequestParam String orderNo) {
        requireOrder(p, orderNo);
        return queries.chargesOfOrder(orderNo);
    }

    /** 부대비를 업체, 종류, 상태, 늦은 청구로 모아 본다. 기간은 청구 일자 */
    @GetMapping("/landed-cost-charges/search")
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "READ")
    public Page charges(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) Long vendorId, @RequestParam(required = false) String typeCd, @RequestParam(required = false) String statusCd,
                        @RequestParam(defaultValue = "false") boolean lateOnly, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to, @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        return queries.charges(new CargoShipmentMapper.ChargeFilter(vendorId, typeCd, statusCd, lateOnly, from, to, brands(p)), page, size);
    }

    @PostMapping("/landed-cost-charges")
    @ResponseStatus(HttpStatus.CREATED)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public Map<String, Object> charge(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @RequestBody LandedCostChargeService.Form b) {
        if (b.cargoShipmentId() != null) require(p, b.cargoShipmentId());
        if (b.purchaseOrderNo() != null) requireOrder(p, b.purchaseOrderNo());
        long id = charges.register(b);
        write(p, req, "CREATE", "SCM_LANDED_COST_CHARGE", id, "부대비 청구 등록", b.landedCostTypeCd() + " " + b.evidenceNo());
        return Map.of("landedCostChargeId", id);
    }

    @PostMapping("/landed-cost-charges/{id}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @AdminPermission(menu = "SCM_IMPORT_COST", action = "WRITE")
    public void cancelCharge(@AuthenticationPrincipal AdminPrincipal p, HttpServletRequest req, @PathVariable long id, @RequestBody Cancel b) {
        Map<String, Object> ref = charges.ref(id);
        if (ref.get("CARGO_SHIPMENT_ID") != null) require(p, ((Number) ref.get("CARGO_SHIPMENT_ID")).longValue());
        else authz.requireBrands(p.adminUserId(), queries.brandsOfOrderId(((Number) ref.get("PURCHASE_ORDER_ID")).longValue()));
        charges.cancel(id, b.rowVer(), b.reason());
        write(p, req, "STATUS_CHANGE", "SCM_LANDED_COST_CHARGE", id, "부대비 청구 취소", b.reason());
    }

    // ---------------------------------------------------------------- 도우미

    /** 담당 브랜드. 전체 담당이면 null */
    private List<Long> brands(AdminPrincipal p) {
        List<Long> b = authz.brandScopes(p.adminUserId());
        return b.contains(-1L) ? null : b;
    }

    /** 실린 상품의 브랜드를 모두 맡아야 고친다 */
    private void require(AdminPrincipal p, long shipmentId) {
        authz.requireBrands(p.adminUserId(), queries.brandsOfShipment(shipmentId));
    }

    private void requireOrder(AdminPrincipal p, String orderNo) {
        authz.requireBrands(p.adminUserId(), queries.brandsOfOrder(orderNo));
    }

    private void logShipment(AdminPrincipal p, HttpServletRequest req, String type, long id, String what, String value) {
        write(p, req, type, "SCM_CARGO_SHIPMENT", id, what, value);
    }

    private void log(AdminPrincipal p, HttpServletRequest req, String type, long id, String what, String value) {
        write(p, req, type, "SCM_EXCHANGE_RATE", id, what, value);
    }

    private void write(AdminPrincipal p, HttpServletRequest req, String type, String table, long id, String what, String value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("작업", what);
        if (value != null) m.put("값", value);
        actionLog.write(p.adminUserId(), type, "SCM_IMPORT_COST", req.getRemoteAddr(), JSON.writeValueAsString(m), LocalDateTime.now(clock), table, id);
    }
}
