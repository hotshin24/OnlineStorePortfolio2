package com.shop.production.service;

import com.shop.common.history.StatusHistory;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.production.domain.ColorSwatchRow;
import com.shop.production.domain.DeliveryConfirmationRow;
import com.shop.production.domain.FactoryInspectionRow;
import com.shop.production.domain.ProductionScheduleRow;
import com.shop.production.mapper.ProductionQualityMapper;
import com.shop.inventory.service.ProductionInboundService;
import com.shop.sourcing.mapper.SourcingRowMapper;
import com.shop.sourcing.service.SourcingFiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 발주한 물건이 만들어지는 동안의 기록: 납기 확인, 공정 일정, 공장 검품, 기준 견본 (4차, WC-415 A). 납기 확인과 검품은 고치지 않고 다음 기록을 더한다 */
@Service
@Transactional
public class ProductionQualityService {

    /** @param confirmedQty 일부만 확답했으면 그 수량. 전부면 null */
    public record ConfirmForm(Long inboundPlanId, LocalDateTime confirmedAt, LocalDate confirmedDueDt, Integer confirmedQty, String delayReasonCd, String delayReasonCn, LocalDate nextCheckDt,
                              String confirmationChannelCd) {}

    /** @param inspectionAgencyVendorId 외부 검사 업체. 비우면 적는 관리자가 검사한 것 */
    public record InspectForm(String kindCd, LocalDateTime inspectedAt, String placeCn, Long inspectionAgencyVendorId, String aqlLevelVal, Integer sampleQty, Integer defectQty, String judgmentCd,
                              Map<String, Integer> defectTypes, String memoCn) {}

    public record StepForm(String productionStepCd, Long stepSupplierVendorId, LocalDate plannedDt, LocalDate actualDt, Integer completedQty, String delayReasonCd, String memoCn) {}

    public record SwatchForm(String swatchNo, Long colorId, LocalDate madeDt, LocalDate lastVerifiedDt, LocalDate nextVerificationDueDt, String storageLocationDesc) {}

    private static final Set<String> STEPS = Set.of("FABRIC_INBOUND", "CUTTING", "SEWING", "FINISHING", "FINAL_INSPECTION", "EX_FACTORY", "SHIPPING"),
            DELAYS = Set.of("FABRIC_DELAY", "PRODUCTION_DELAY", "QUALITY_REWORK", "SHIPPING_DELAY", "CUSTOMS_DELAY", "COMPANY_CAUSE", "OTHER");
    /** 생산의 지연 사유 → 재고 입고 예정의 지연 사유 */
    private static final Map<String, String> PLAN_DELAY = Map.of("FABRIC_DELAY", "PRODUCTION_DELAY", "PRODUCTION_DELAY", "PRODUCTION_DELAY", "QUALITY_REWORK", "QUALITY_ISSUE",
            "SHIPPING_DELAY", "CARGO_SHIPMENT_DELAY", "CUSTOMS_DELAY", "CARGO_SHIPMENT_DELAY", "COMPANY_CAUSE", "OTHER", "OTHER", "OTHER");
    private static final String SWATCH = "SCM_COLOR_SWATCH", SWATCH_STATUS = "SWATCH_STATUS_CD";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ProductionQualityMapper mapper;
    private final SourcingRowMapper orders;
    private final ProductionInboundService inbound;
    private final SourcingFiles files;
    private final StatusHistory statusHistory;
    private final Clock clock;

    public ProductionQualityService(ProductionQualityMapper mapper, SourcingRowMapper orders, ProductionInboundService inbound, SourcingFiles files, StatusHistory statusHistory, Clock clock) {
        this.mapper = mapper;
        this.orders = orders;
        this.inbound = inbound;
        this.files = files;
        this.statusHistory = statusHistory;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 납기 확인

    /**
     * 협력사가 확답한 납기를 적고, 예정 전체에 대한 확답이면 입고 예정일도 같은 트랜잭션에서 고친다.
     * 일부 수량만 확답하면 기록만 남는다: 입고 예정 하나에 날짜가 하나라, 나머지 수량의 날짜까지 바꾸면 틀린 날짜가 된다
     */
    public long confirm(long adminUserId, ConfirmForm f, byte[] evidencePdf) {
        if (f == null || f.inboundPlanId() == null || f.confirmedDueDt() == null) throw invalid("납품할 물건과 확답한 날짜를 적으세요.");
        LocalDateTime now = now();
        if (f.confirmedAt() == null || f.confirmedAt().isAfter(now)) throw invalid("확인한 일시는 지금까지여야 합니다.");
        if (!Set.of("PHONE", "EMAIL", "MESSENGER", "VISIT").contains(Objects.toString(f.confirmationChannelCd(), ""))) throw invalid("확인한 방법을 고르세요.");
        if (f.nextCheckDt() != null && !f.nextCheckDt().isAfter(f.confirmedAt().toLocalDate())) throw invalid("다음 확인일은 확인한 날보다 뒤여야 합니다.");
        Map<String, Object> o = mapper.findOrderOfPlan(f.inboundPlanId());
        if (o == null) throw notFound("납품 예정");
        openOrder(num(o, "PURCHASE_ORDER_ID"));
        var p = inbound.lockPlans(List.of(f.inboundPlanId())).stream().findFirst().orElseThrow(() -> notFound("납품 예정"));
        if (!p.open()) throw conflict("이미 끝났거나 취소한 납품입니다.");
        int left = p.plannedQty - p.receivedQty;
        if (f.confirmedQty() != null && (f.confirmedQty() < 1 || f.confirmedQty() > left)) throw invalid("확답 수량은 1~" + left + "장입니다.");
        boolean late = f.confirmedDueDt().isAfter(p.initialPlannedDt);
        if (late && !DELAYS.contains(Objects.toString(f.delayReasonCd(), ""))) throw invalid("처음 납기보다 늦으면 까닭을 고르세요.");
        if (!late && f.delayReasonCd() != null) throw invalid("늦지 않았으면 지연 까닭을 비워 두세요.");
        boolean all = f.confirmedQty() == null || f.confirmedQty() == left;
        DeliveryConfirmationRow r = new DeliveryConfirmationRow();
        r.inboundPlanId = p.inboundPlanId;
        r.confirmationSn = mapper.nextConfirmationSn(p.inboundPlanId);
        r.confirmedAt = f.confirmedAt();
        r.confirmedDueDt = f.confirmedDueDt();
        r.previousDueDt = p.plannedDt;
        r.confirmedQty = all ? null : f.confirmedQty();
        r.delayReasonCd = f.delayReasonCd();
        r.delayReasonCn = optional(f.delayReasonCn(), "지연 상세 사유", 334);
        r.nextCheckDt = f.nextCheckDt();
        r.confirmedByAdminUserId = adminUserId;
        r.confirmationChannelCd = f.confirmationChannelCd();
        r.evidenceFileUrl = evidencePdf == null ? null : files.putPdf("delivery-confirmations", evidencePdf).path();
        if (all && !p.plannedDt.equals(f.confirmedDueDt())) {
            inbound.changeDate(p, f.confirmedDueDt(), late ? PLAN_DELAY.get(f.delayReasonCd()) : null, now);
            r.planAppliedAt = now;
        }
        mapper.insertDeliveryConfirmation(r);
        return r.deliveryConfirmationId;
    }

    // ---------------------------------------------------------------- 공정 일정

    /**
     * 단계 전체를 화면의 순서대로 저장한다. 처음 넣은 예정일은 예정을 고쳐도 남는다. 실적이 있는 단계는 뺄 수 없다.
     * @param seenVer 화면에서 본 scheduleVer. 그 뒤에 다른 사람이 저장했으면 409. 처음이면 null
     */
    public void saveSchedule(long adminUserId, String orderNo, Long seenVer, List<StepForm> steps) {
        Map<String, Object> o = order(orderNo);
        long orderId = num(o, "PURCHASE_ORDER_ID");
        openOrder(orderId);
        LocalDateTime now = now();
        Map<String, ProductionScheduleRow> old = new LinkedHashMap<>();
        Long ver = null;   // 저장할 때마다 모든 단계가 1씩 오르고, 새 단계도 그 값에서 시작한다
        for (ProductionScheduleRow r : mapper.lockSchedule(orderId)) {
            old.put(r.productionStepCd, r);
            if (ver == null || r.rowVer > ver) ver = r.rowVer;
        }
        if (!Objects.equals(ver, seenVer)) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 저장했습니다. 다시 열어 주세요.");
        if (steps == null || steps.isEmpty()) throw invalid("공정 단계를 하나 이상 적으세요.");
        Set<String> seen = new HashSet<>();
        int sn = 0;
        for (StepForm f : steps) {
            if (f == null || !STEPS.contains(Objects.toString(f.productionStepCd(), "")) || !seen.add(f.productionStepCd())) throw invalid("공정 단계가 틀렸거나 두 번 들어 있습니다.");
            if (f.plannedDt() == null) throw invalid("단계마다 예정일을 적으세요.");
            if (f.actualDt() != null && f.actualDt().isAfter(now.toLocalDate())) throw invalid("실적일은 오늘까지여야 합니다.");
            if (f.completedQty() != null && f.completedQty() < 0) throw invalid("완료 수량은 0 이상입니다.");
            if (f.delayReasonCd() != null && !DELAYS.contains(f.delayReasonCd())) throw invalid("지연 까닭이 틀렸습니다.");
            if (f.stepSupplierVendorId() != null && mapper.countVendor(f.stepSupplierVendorId(), "PRODUCTION_SUPPLIER") == 0) throw invalid("공정을 맡은 협력사를 찾을 수 없습니다.");
            ProductionScheduleRow r = old.remove(f.productionStepCd());
            boolean fresh = r == null;
            if (fresh) {
                r = new ProductionScheduleRow();
                r.purchaseOrderId = orderId;
                r.productionStepCd = f.productionStepCd();
                r.initialPlannedDt = f.plannedDt();
                r.rowVer = ver == null ? 0L : ver + 1;
            }
            r.stepSortSn = ++sn;
            r.stepSupplierVendorId = f.stepSupplierVendorId();
            r.plannedDt = f.plannedDt();
            r.actualDt = f.actualDt();
            r.completedQty = f.completedQty();
            r.delayReasonCd = f.delayReasonCd();
            r.memoCn = optional(f.memoCn(), "메모", 334);
            r.lastCheckedAt = now;
            r.checkedByAdminUserId = adminUserId;
            if (fresh) mapper.insertProductionSchedule(r);
            else mapper.updateProductionSchedule(r);
        }
        if (old.values().stream().anyMatch(r -> r.actualDt != null)) throw conflict("실적이 있는 단계는 뺄 수 없습니다.");
        if (!old.isEmpty()) mapper.deleteSchedule(old.values().stream().map(r -> r.productionScheduleId).toList());
    }

    // ---------------------------------------------------------------- 공장 검품

    public long inspect(long adminUserId, String orderNo, InspectForm f, List<byte[]> photos) {
        if (f == null || !Set.of("INLINE", "FINAL").contains(Objects.toString(f.kindCd(), "")) || !Set.of("PASSED", "FAILED", "CONDITIONAL").contains(Objects.toString(f.judgmentCd(), "")))
            throw invalid("검품 구분과 판정을 고르세요.");
        LocalDateTime now = now();
        if (f.inspectedAt() == null || f.inspectedAt().isAfter(now)) throw invalid("검품한 일시는 지금까지여야 합니다.");
        if (f.sampleQty() == null || f.sampleQty() < 1 || f.defectQty() == null || f.defectQty() < 0 || f.defectQty() > f.sampleQty()) throw invalid("불량 수량은 0부터 검사 수량까지입니다.");
        Map<String, Integer> kinds = f.defectTypes() == null ? Map.of() : f.defectTypes();
        if (kinds.size() > 20 || kinds.entrySet().stream().anyMatch(e -> e.getKey().isBlank() || e.getKey().length() > 30 || e.getValue() == null || e.getValue() < 1)) throw invalid("불량 유형과 수량을 확인해 주세요.");
        if (f.defectQty() == 0 && !kinds.isEmpty()) throw invalid("불량이 없으면 유형을 비워 두세요.");
        if (!"PASSED".equals(f.judgmentCd()) && (f.memoCn() == null || f.memoCn().isBlank())) throw invalid("불합격이나 조건부 합격이면 메모에 까닭을 적으세요.");
        if (f.aqlLevelVal() != null && !f.aqlLevelVal().matches("[0-9]{1,2}(\\.[0-9]{1,3})?")) throw invalid("AQL 기준은 2.5처럼 적으세요.");
        if (f.inspectionAgencyVendorId() != null && mapper.countVendor(f.inspectionAgencyVendorId(), "INSPECTION_AGENCY") == 0) throw invalid("검사 업체를 찾을 수 없습니다.");
        if (photos.size() > 10) throw invalid("사진은 10장까지입니다.");
        long orderId = num(order(orderNo), "PURCHASE_ORDER_ID");
        openOrder(orderId);
        List<Map<String, String>> stored = new ArrayList<>();
        for (byte[] b : photos) {
            SourcingFiles.Stored s = files.putPhoto("factory-inspections", b);
            stored.add(Map.of("path", s.path(), "sha256", HexFormat.of().formatHex(s.sha256())));
        }
        FactoryInspectionRow r = new FactoryInspectionRow();
        r.purchaseOrderId = orderId;
        r.inspectionSn = mapper.nextInspectionSn(orderId);
        r.factoryInspectionKindCd = f.kindCd();
        r.inspectedAt = f.inspectedAt();
        r.inspectionPlaceCn = optional(f.placeCn(), "검품 장소", 67);
        r.inspectorTypeCd = f.inspectionAgencyVendorId() == null ? "ADMIN" : "AGENCY";
        r.inspectorAdminUserId = f.inspectionAgencyVendorId() == null ? adminUserId : null;
        r.inspectionAgencyVendorId = f.inspectionAgencyVendorId();
        r.aqlLevelVal = f.aqlLevelVal();
        r.sampleQty = f.sampleQty();
        r.defectQty = f.defectQty();
        r.factoryInspectionJudgmentCd = f.judgmentCd();
        r.defectTypeJson = kinds.isEmpty() ? null : JSON.writeValueAsString(kinds);
        r.photoJson = stored.isEmpty() ? null : JSON.writeValueAsString(stored);
        r.memoCn = optional(f.memoCn(), "메모", 334);
        mapper.insertFactoryInspection(r);
        return r.factoryInspectionId;
    }

    // ---------------------------------------------------------------- 기준 견본

    public long addSwatch(SwatchForm f) {
        if (f == null || f.swatchNo() == null || !f.swatchNo().matches("[A-Z0-9][A-Z0-9-]{1,19}")) throw invalid("견본 번호는 S-BK-01처럼 영문 대문자, 숫자, 빼기표로 적으세요.");
        Integer ver = f.colorId() == null ? null : mapper.findColorStandardVer(f.colorId());
        if (ver == null) throw invalid("컬러를 고르세요.");
        if (mapper.countSwatchNo(f.swatchNo()) > 0) throw conflict("같은 번호의 견본이 있습니다.");
        dates(f.lastVerifiedDt(), f.nextVerificationDueDt());
        ColorSwatchRow w = new ColorSwatchRow();
        w.swatchNo = f.swatchNo();
        w.colorId = f.colorId();
        w.colorStandardVer = ver;
        w.madeDt = f.madeDt();
        w.lastVerifiedDt = f.lastVerifiedDt();
        w.nextVerificationDueDt = f.nextVerificationDueDt();
        w.swatchStatusCd = "STORED";
        w.storageLocationDesc = text(f.storageLocationDesc(), "보관 위치", 67);
        w.rowVer = 0L;
        mapper.insertColorSwatch(w);
        statusHistory.record(SWATCH, w.colorSwatchId, SWATCH_STATUS, null, "STORED", null, now());
        return w.colorSwatchId;
    }

    public void lend(long id, String from, long vendorId, LocalDate returnDueDt) {
        ColorSwatchRow w = swatch(id, from, "STORED");
        LocalDateTime now = now();
        if (mapper.countVendor(vendorId, "PRODUCTION_SUPPLIER") == 0) throw invalid("빌려줄 협력사를 찾을 수 없습니다.");
        if (returnDueDt == null || returnDueDt.isBefore(now.toLocalDate())) throw invalid("반납 예정일은 오늘이나 그 뒤여야 합니다.");
        w.storageLocationDesc = null;
        w.lentVendorId = vendorId;
        w.lentAt = now;
        w.returnDueDt = returnDueDt;
        swatchTo(w, "LENT", null, now);
    }

    public void takeBack(long id, String from, String storageLocation) {
        ColorSwatchRow w = swatch(id, from, "LENT");
        clearLoan(w);
        w.storageLocationDesc = text(storageLocation, "보관 위치", 67);
        swatchTo(w, "STORED", null, now());
    }

    /** 잃어버린 것도 까닭을 적어 폐기로 둔다 */
    public void dispose(long id, String from, String reason) {
        ColorSwatchRow w = swatch(id, from, "STORED", "LENT");
        LocalDateTime now = now();
        w.disposalReasonCn = text(reason, "폐기 사유", 167);
        clearLoan(w);
        w.storageLocationDesc = null;
        w.disposedAt = now;
        swatchTo(w, "DISPOSED", w.disposalReasonCn, now);
    }

    /** 색을 다시 확인한 날 */
    public void verified(long id, LocalDate on, LocalDate next) {
        ColorSwatchRow w = swatch(id, null, "STORED", "LENT");
        if (on == null || on.isAfter(LocalDate.now(clock))) throw invalid("확인한 날은 오늘까지여야 합니다.");
        dates(on, next);
        w.lastVerifiedDt = on;
        w.nextVerificationDueDt = next;
        mapper.updateColorSwatch(w);
    }

    // ---------------------------------------------------------------- 조회

    @Transactional(readOnly = true)
    public Map<String, Object> ofOrder(String orderNo) {
        Map<String, Object> o = order(orderNo);
        long id = num(o, "PURCHASE_ORDER_ID");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("purchaseOrderNo", orderNo);
        m.put("purchaseOrderStatusCd", o.get("PURCHASE_ORDER_STATUS_CD"));
        m.put("inboundPlans", CamelRows.all(mapper.findPlans(id)));
        m.put("confirmations", CamelRows.all(mapper.findConfirmations(id)));
        List<Map<String, Object>> steps = mapper.findSchedule(id);
        m.put("schedule", CamelRows.all(steps));
        m.put("scheduleVer", steps.stream().map(s -> num(s, "ROW_VER")).max(Long::compare).orElse(null));
        m.put("defaultSteps", defaults(Objects.toString(o.get("PRODUCTION_METHOD_CD"), ""), Objects.toString(o.get("INCOTERMS_CD"), "")));
        m.put("inspections", CamelRows.all(mapper.findInspections(id)));
        return m;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> overdue(List<Long> brands) { return CamelRows.all(mapper.findOverdue(LocalDate.now(clock), brands)); }

    @Transactional(readOnly = true)
    public Long brandOfOrder(String orderNo) {
        Object b = order(orderNo).get("BRAND_ID");
        return b == null ? null : ((Number) b).longValue();
    }

    @Transactional(readOnly = true)
    public String orderNoOfPlan(long planId) {
        Map<String, Object> o = mapper.findOrderOfPlan(planId);
        if (o == null) throw notFound("납품 예정");
        return (String) o.get("PURCHASE_ORDER_NO");
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> swatches(Long colorId, String status, boolean overdue) { return CamelRows.all(mapper.findSwatches(colorId, status, overdue ? LocalDate.now(clock) : null)); }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> swatchHistory(long id) { return CamelRows.all(mapper.findSwatchHist(id)); }

    /** 이 발주의 확인 기록일 때만 */
    @Transactional(readOnly = true)
    public byte[] evidence(String orderNo, long confirmationId) {
        boolean mine = mapper.findConfirmations(num(order(orderNo), "PURCHASE_ORDER_ID")).stream().anyMatch(c -> num(c, "DELIVERY_CONFIRMATION_ID") == confirmationId);
        String path = mine ? mapper.findEvidencePath(confirmationId) : null;
        if (path == null) throw notFound("증빙");
        return files.read(path);
    }

    /** 이 발주의 검품 사진일 때만. sn은 0부터 */
    @Transactional(readOnly = true)
    public byte[] photo(String orderNo, long inspectionId, int sn) {
        boolean mine = mapper.findInspections(num(order(orderNo), "PURCHASE_ORDER_ID")).stream().anyMatch(i -> num(i, "FACTORY_INSPECTION_ID") == inspectionId);
        String json = mine ? mapper.findPhotoJson(inspectionId) : null;
        String path = json == null || sn < 0 ? null : JSON.readTree(json).path(sn).path("path").asString(null);
        if (path == null) throw notFound("사진");
        return files.read(path);
    }

    // ---------------------------------------------------------------- 안에서만

    /** 생산 방식의 기본 단계 (공통코드 PRODUCTION_STEP의 설명). 선적은 해외 인도 조건일 때만 */
    private static List<String> defaults(String method, String incoterms) {
        List<String> s = new ArrayList<>("ODM".equals(method) ? List.of("SEWING", "FINISHING", "FINAL_INSPECTION", "EX_FACTORY") : List.of("FABRIC_INBOUND", "CUTTING", "SEWING", "FINISHING", "FINAL_INSPECTION", "EX_FACTORY"));
        if (Set.of("FOB", "CIF", "DDP").contains(incoterms)) s.add("SHIPPING");
        return s;
    }

    /** 확정했고 끝나지 않은 발주에만 적는다. 발주 행을 잠가 순번이 겹치지 않게 한다 */
    private void openOrder(long orderId) {
        if (!"CONFIRMED".equals(orders.lockPurchaseOrders(List.of(orderId)).getFirst().purchaseOrderStatusCd)) throw conflict("확정했고 아직 끝나지 않은 발주에만 적을 수 있습니다.");
    }

    private Map<String, Object> order(String orderNo) {
        Map<String, Object> o = mapper.findOrder(orderNo);
        if (o == null) throw notFound("발주");
        return o;
    }

    /** from: 화면에서 본 상태. 다르면 409 */
    private ColorSwatchRow swatch(long id, String from, String... allowed) {
        ColorSwatchRow w = mapper.lockColorSwatch(id);
        if (w == null) throw notFound("견본");
        if (!List.of(allowed).contains(w.swatchStatusCd) || from != null && !from.equals(w.swatchStatusCd)) throw conflict("견본의 상태가 바뀌었습니다. 다시 열어 주세요.");
        return w;
    }

    private void swatchTo(ColorSwatchRow w, String next, String reason, LocalDateTime now) {
        String before = w.swatchStatusCd;
        w.swatchStatusCd = next;
        mapper.updateColorSwatch(w);
        statusHistory.record(SWATCH, w.colorSwatchId, SWATCH_STATUS, before, next, reason, now);
    }

    private static void clearLoan(ColorSwatchRow w) {
        w.lentVendorId = null;
        w.lentAt = null;
        w.returnDueDt = null;
    }

    private static void dates(LocalDate last, LocalDate next) {
        if (next != null && last != null && !next.isAfter(last)) throw invalid("다음 확인 기한은 마지막 확인보다 뒤여야 합니다.");
    }

    private static String optional(String v, String what, int max) { return v == null || v.isBlank() ? null : text(v, what, max); }

    private static String text(String v, String what, int max) {
        String s = v == null ? "" : v.strip();
        if (s.isEmpty() || s.length() > max) throw invalid(what + "은(는) 1~" + max + "자입니다.");
        return s;
    }

    private static long num(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }

    private static BusinessException notFound(String what) { return new BusinessException(ErrorCode.PRODUCTION_RECORD_NOT_FOUND, what + "을(를) 찾을 수 없습니다."); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.PRODUCTION_RECORD_INPUT_INVALID, m); }

    private static BusinessException conflict(String m) { return new BusinessException(ErrorCode.PRODUCTION_RECORD_STATE_CONFLICT, m); }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
