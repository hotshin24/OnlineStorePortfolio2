package com.shop.importing.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.importing.domain.CargoShipmentItemRow;
import com.shop.importing.domain.CargoShipmentRow;
import com.shop.importing.mapper.CargoShipmentMapper;
import com.shop.inventory.domain.ProductionPlanRow;
import com.shop.inventory.service.ProductionInboundService;
import com.shop.sourcing.service.PurchaseOrderService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * 해외에서 오는 물건의 선적과 통관 (WC-233 A, WC-234 A, WC-240 A, WC-409 A). B/L 1장이 1행이다.
 * <ul>
 *   <li>출항한 뒤에 등록한다. FOB·CIF는 이때 매입이 확정되고(CargoOutcomeHandler), 실은 수량보다 많이 입고할 수 없다.</li>
 *   <li>한 선적의 발주는 통화가 같아야 한다. 과세환율 칸이 하나뿐이다.</li>
 *   <li>상품 줄마다 세번, 세율, 근거, 과세가격 구성, 실제 관세와 부가세를 적는다. 상품 합계가 선적의 합계와 1원이라도 다르면 통관을 끝낼 수 없다.</li>
 *   <li>통관을 끝낸 뒤에는 고치지 못한다. 실은 줄은 지우지 못하고 수량만 고친다(매입 원장이 가리킨다).</li>
 *   <li>잠금: 발주(번호 순) → 선적 → 선적 상품 → 입고 예정. 화면에서 본 마지막 수정 일시가 다르면 409.</li>
 * </ul>
 */
@Service
public class CargoShipmentService {

    public record Item(Long inboundPlanId, Integer shippedQty) {}

    public record Form(String billOfLadingNo, Long forwarderVendorId, String transportModeCd, String loadingPortNm, String dischargePortNm, LocalDateTime departedAt,
                       LocalDateTime expectedArrivalAt, Integer containerCnt, Integer boxCnt, List<Item> items) {}

    public record QtyFix(Long cargoShipmentItemId, Integer shippedQty) {}

    public record CustomsItem(Long cargoShipmentItemId, String hsCodeNo, BigDecimal customsDutyRt, String dutyRateEvidenceCn, BigDecimal goodsCustomsAmt, BigDecimal freightCustomsAmt,
                              BigDecimal insuranceCustomsAmt, BigDecimal providedMaterialCustomsAmt, BigDecimal otherCustomsAmt, BigDecimal customsDutyAmt, BigDecimal importVatAmt) {}

    /** 선적의 세 합계는 신고필증에 적힌 값이다. 서버가 더해서 채우지 않는다: 두 값을 견주는 것이 목적이다 */
    public record CustomsForm(String importDeclarationNo, LocalDate declaredDt, Long customsBrokerVendorId, BigDecimal customsValueKrwAmt, BigDecimal customsDutyAmt, BigDecimal importVatAmt,
                              List<CustomsItem> items) {}

    private final CargoShipmentMapper mapper;
    private final PurchaseOrderService orders;
    private final ProductionInboundService inbound;
    private final ExchangeRateService rates;
    private final List<CargoOutcomeHandler> outcomes;
    private final Clock clock;

    public CargoShipmentService(CargoShipmentMapper mapper, PurchaseOrderService orders, ProductionInboundService inbound, ExchangeRateService rates, List<CargoOutcomeHandler> outcomes, Clock clock) {
        this.mapper = mapper;
        this.orders = orders;
        this.inbound = inbound;
        this.rates = rates;
        this.outcomes = outcomes;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 출항

    @Transactional
    public long register(Form f) {
        if (f.items() == null || f.items().isEmpty() || f.items().size() > 500) throw invalid("실은 상품을 1~500줄 넣어 주세요.");
        TreeMap<Long, Integer> want = new TreeMap<>();
        for (Item i : f.items()) {
            if (i.inboundPlanId() == null || i.shippedQty() == null || i.shippedQty() < 1) throw invalid("입고 예정과 1 이상의 수량이 필요합니다.");
            if (want.put(i.inboundPlanId(), i.shippedQty()) != null) throw invalid("같은 입고 예정이 두 줄에 있습니다: " + i.inboundPlanId());
        }
        LocalDateTime now = now();
        String bl = f.billOfLadingNo() == null ? "" : f.billOfLadingNo().replaceAll("\\s", "").toUpperCase();
        if (!bl.matches("[A-Z0-9-]{4,30}")) throw invalid("B/L 번호는 영문, 숫자, 하이픈 4~30자입니다.");
        if (f.departedAt() == null || f.departedAt().isAfter(now)) throw invalid("출항한 뒤에 등록합니다. 출항 일시는 지금까지여야 합니다.");
        Map<Long, Map<String, Object>> plans = lockOrdersOf(want.keySet());
        if (plans.size() != want.size()) throw invalid("해외에서 받는 발주의 입고 예정만 실을 수 있습니다.");
        if (mapper.findShipmentIdByBl(bl) != null) throw conflict("이미 등록한 B/L입니다: " + bl);
        CargoShipmentRow s = new CargoShipmentRow();
        s.billOfLadingNo = bl;
        header(s, f);
        s.departedAt = f.departedAt();
        if (s.expectedArrivalAt != null && s.expectedArrivalAt.isBefore(s.departedAt)) throw invalid("도착 예정은 출항 뒤여야 합니다.");
        Set<Object> currencies = new HashSet<>();
        for (Map<String, Object> p : plans.values()) {
            requireShippable(p);
            currencies.add(p.get("CURRENCY_CD"));
            requireAfterOrder(s, p);
        }
        if (currencies.size() > 1) throw invalid("통화가 다른 발주는 선적을 나눠 등록해 주세요.");
        mapper.insertCargoShipment(s);
        List<ProductionPlanRow> locked = inbound.lockPlans(want.keySet());
        List<CargoOutcomeHandler.Line> lines = new ArrayList<>();
        for (ProductionPlanRow p : locked) {
            Map<String, Object> ref = plans.get(p.inboundPlanId);
            int q = want.get(p.inboundPlanId), before = ((Number) ref.get("SHIPPED_QTY")).intValue();
            if (!p.open()) throw conflict("입고 예정이 이미 닫혔습니다: " + ref.get("SKU_NO"));
            if (before + q > p.plannedQty) throw new BusinessException(ErrorCode.CARGO_SHIPMENT_QTY_EXCEEDED, ref.get("SKU_NO") + "은 예정 " + p.plannedQty + "개 가운데 " + before + "개를 이미 실어 " + q + "개를 더 실을 수 없습니다.");
            CargoShipmentItemRow i = new CargoShipmentItemRow();
            i.cargoShipmentId = s.cargoShipmentId;
            i.inboundPlanId = p.inboundPlanId;
            i.purchaseOrderLineId = p.purchaseOrderLineId;
            i.shippedQty = q;
            mapper.insertCargoShipmentItem(i);
            lines.add(line(i, ref));
        }
        postpone(s, locked, now);
        for (CargoOutcomeHandler h : outcomes) h.departed(lines, s.departedAt, now);
        return s.cargoShipmentId;
    }

    /** 운송 수단, 항구, 상자 수처럼 돈과 상관없는 칸 */
    @Transactional
    public void edit(long id, LocalDateTime seen, Form f) {
        CargoShipmentRow s = lock(id, seen);
        requireNotCleared(s);
        header(s, f);
        if (s.expectedArrivalAt != null && s.expectedArrivalAt.isBefore(s.departedAt)) throw invalid("도착 예정은 출항 뒤여야 합니다.");
        mapper.updateCargoShipment(s);
        postpone(s, inbound.lockPlans(mapper.findPlanIds(id)), now());
    }

    /** 출항 일시나 실은 수량을 잘못 적었을 때. 매입 확정을 고치는 일이라 까닭이 있어야 한다 */
    @Transactional
    public void correct(long id, LocalDateTime seen, LocalDateTime departedAt, List<QtyFix> fixes, String reason) {
        String why = text(reason, 167, "고치는 까닭");
        CargoShipmentRow s = lock(id, seen);
        requireNotCleared(s);
        LocalDateTime now = now();
        List<CargoShipmentItemRow> items = mapper.lockItems(id);
        Map<Long, Map<String, Object>> plans = plans(items.stream().map(i -> i.inboundPlanId).toList());
        boolean moved = departedAt != null && !departedAt.equals(s.departedAt);
        if (moved) {
            if (departedAt.isAfter(now) || s.arrivedAt != null && departedAt.isAfter(s.arrivedAt) || s.expectedArrivalAt != null && departedAt.isAfter(s.expectedArrivalAt)) throw invalid("출항 일시는 도착 전이고 지금까지여야 합니다.");
            s.departedAt = departedAt;
            for (Map<String, Object> p : plans.values()) requireAfterOrder(s, p);
        }
        Map<Long, Integer> want = new TreeMap<>();
        if (fixes != null) for (QtyFix x : fixes) if (x.cargoShipmentItemId() == null || x.shippedQty() == null || x.shippedQty() < 1 || want.put(x.cargoShipmentItemId(), x.shippedQty()) != null) throw invalid("선적 상품마다 1 이상의 수량을 한 번씩 넣어 주세요.");
        List<CargoOutcomeHandler.Line> lines = new ArrayList<>();
        inbound.lockPlans(plans.keySet());
        for (CargoShipmentItemRow i : items) {
            Integer q = want.remove(i.cargoShipmentItemId);
            Map<String, Object> p = plans.get(i.inboundPlanId);
            boolean changed = q != null && !q.equals(i.shippedQty);
            if (changed) {
                int total = ((Number) p.get("SHIPPED_QTY")).intValue() - i.shippedQty + q;
                if (total > ((Number) p.get("PLANNED_QTY")).intValue()) throw new BusinessException(ErrorCode.CARGO_SHIPMENT_QTY_EXCEEDED, p.get("SKU_NO") + "은 예정보다 많이 실을 수 없습니다.");
                if (total < ((Number) p.get("RECEIVED_QTY")).intValue()) throw conflict(p.get("SKU_NO") + "은 이미 받은 수량보다 적게 고칠 수 없습니다. 입고를 먼저 정정해 주세요.");
                i.shippedQty = q;
                mapper.updateCargoShipmentItem(i);
            }
            if (changed || moved) lines.add(line(i, p));
        }
        if (!want.isEmpty()) throw invalid("이 선적의 상품이 아닙니다: " + want.keySet());
        if (lines.isEmpty()) throw invalid("바꾼 값이 없습니다.");
        mapper.updateCargoShipment(s);
        for (CargoOutcomeHandler h : outcomes) h.corrected(lines, s.departedAt, why, now);
    }

    @Transactional
    public void arrive(long id, LocalDateTime seen, LocalDateTime arrivedAt) {
        CargoShipmentRow s = lock(id, seen);
        requireNotCleared(s);
        if (arrivedAt == null || arrivedAt.isBefore(s.departedAt) || arrivedAt.isAfter(now())) throw invalid("도착 일시는 출항부터 지금까지여야 합니다.");
        s.arrivedAt = arrivedAt;
        mapper.updateCargoShipment(s);
    }

    // ---------------------------------------------------------------- 통관

    /** 수입신고 내용. 통관을 끝내기 전까지 여러 번 고칠 수 있다. 보낸 상품 줄은 열 칸이 모두 있어야 하고, 보내지 않은 줄은 그대로 둔다 */
    @Transactional
    public void declare(long id, LocalDateTime seen, CustomsForm f) {
        CargoShipmentRow s = lock(id, seen);
        requireNotCleared(s);
        String no = f.importDeclarationNo() == null ? "" : f.importDeclarationNo().replaceAll("\\s", "").toUpperCase();
        if (!no.matches("[A-Z0-9-]{4,20}")) throw invalid("수입신고번호는 영문, 숫자, 하이픈 4~20자입니다.");
        if (f.declaredDt() == null || f.declaredDt().isAfter(now().toLocalDate()) || f.declaredDt().isBefore(s.departedAt.toLocalDate())) throw invalid("수입신고 일자는 출항부터 오늘까지여야 합니다.");
        if (f.customsBrokerVendorId() == null || !"CUSTOMS_BROKER".equals(mapper.findVendorType(f.customsBrokerVendorId()))) throw invalid("관세사를 골라 주세요.");
        Long same = mapper.findShipmentIdByDeclaration(no);
        if (same != null && same != id) throw conflict("다른 선적에 이미 적힌 수입신고번호입니다: " + no);
        List<CargoShipmentItemRow> items = mapper.lockItems(id);
        String currency = (String) plans(List.of(items.getFirst().inboundPlanId)).values().iterator().next().get("CURRENCY_CD");
        ExchangeRateService.Applied r = rates.require(currency, "CUSTOMS_RATE", f.declaredDt());
        s.importDeclarationNo = no;
        s.declaredDt = f.declaredDt();
        s.customsBrokerVendorId = f.customsBrokerVendorId();
        s.customsExchangeRateId = r.exchangeRateId();
        s.customsExchangeRateVal = r.perUnit();
        s.customsValueKrwAmt = won(f.customsValueKrwAmt(), "과세가격");
        s.customsDutyAmt = won(f.customsDutyAmt(), "관세");
        s.importVatAmt = won(f.importVatAmt(), "수입 부가세");
        mapper.updateCargoShipment(s);
        Map<Long, CargoShipmentItemRow> byId = new TreeMap<>();
        for (CargoShipmentItemRow i : items) byId.put(i.cargoShipmentItemId, i);
        if (f.items() != null) for (CustomsItem c : f.items()) {
            CargoShipmentItemRow i = c.cargoShipmentItemId() == null ? null : byId.remove(c.cargoShipmentItemId());
            if (i == null) throw invalid("이 선적의 상품이 아니거나 두 번 적혔습니다: " + c.cargoShipmentItemId());
            String hs = c.hsCodeNo() == null ? "" : c.hsCodeNo().replaceAll("[.\\s-]", "");
            if (!hs.matches("[0-9]{6,10}")) throw invalid("세번은 숫자 6~10자리입니다.");
            if (c.customsDutyRt() == null || c.customsDutyRt().signum() < 0 || c.customsDutyRt().compareTo(new BigDecimal(100)) > 0 || c.customsDutyRt().stripTrailingZeros().scale() > 2) throw invalid("관세율은 0~100이고 소수 2자리까지입니다.");
            i.hsCodeNo = hs;
            i.customsDutyRt = c.customsDutyRt();
            i.dutyRateEvidenceCn = text(c.dutyRateEvidenceCn(), 167, "관세율 확인 근거");
            i.goodsCustomsAmt = won(c.goodsCustomsAmt(), "상품 대가");
            i.freightCustomsAmt = won(c.freightCustomsAmt(), "운임");
            i.insuranceCustomsAmt = won(c.insuranceCustomsAmt(), "보험료");
            i.providedMaterialCustomsAmt = won(c.providedMaterialCustomsAmt(), "사급 자재 가산액");
            i.otherCustomsAmt = won(c.otherCustomsAmt(), "기타 가산액");
            i.customsValueKrwAmt = i.goodsCustomsAmt.add(i.freightCustomsAmt).add(i.insuranceCustomsAmt).add(i.providedMaterialCustomsAmt).add(i.otherCustomsAmt);
            i.customsDutyAmt = won(c.customsDutyAmt(), "상품별 관세");
            i.importVatAmt = won(c.importVatAmt(), "상품별 부가세");
            mapper.updateCargoShipmentItem(i);
        }
    }

    /** 통관 완료. 모든 상품 줄이 채워지고 세 합계가 신고필증과 같아야 한다 */
    @Transactional
    public void clear(long id, LocalDateTime seen, LocalDate clearedDt, String importTaxInvoiceNo) {
        CargoShipmentRow s = lock(id, seen);
        requireNotCleared(s);
        if (s.importDeclarationNo == null) throw conflict("수입신고 내용을 먼저 적어 주세요.");
        if (clearedDt == null || clearedDt.isBefore(s.declaredDt) || clearedDt.isAfter(now().toLocalDate())) throw invalid("수리 일자는 신고 일자부터 오늘까지여야 합니다.");
        List<CargoShipmentItemRow> items = mapper.lockItems(id);
        long empty = items.stream().filter(i -> i.customsValueKrwAmt == null).count();
        if (empty > 0) throw conflict("관세를 적지 않은 상품이 " + empty + "줄 있습니다.");
        Map<String, Object> diff = new TreeMap<>();
        compare(diff, "customsValueKrwAmt", s.customsValueKrwAmt, items, i -> i.customsValueKrwAmt);
        compare(diff, "customsDutyAmt", s.customsDutyAmt, items, i -> i.customsDutyAmt);
        compare(diff, "importVatAmt", s.importVatAmt, items, i -> i.importVatAmt);
        if (!diff.isEmpty()) throw new BusinessException(ErrorCode.CARGO_CUSTOMS_MISMATCH, "상품별 합계가 신고필증의 합계와 다릅니다.", Map.of("differences", diff));
        s.clearedDt = clearedDt;
        s.importTaxInvoiceNo = importTaxInvoiceNo == null || importTaxInvoiceNo.isBlank() ? null : text(importTaxInvoiceNo, 40, "수입세금계산서 번호");
        mapper.updateCargoShipment(s);
        for (CargoOutcomeHandler h : outcomes) h.cleared(id, now());
    }

    private static void compare(Map<String, Object> diff, String name, BigDecimal header, List<CargoShipmentItemRow> items, Function<CargoShipmentItemRow, BigDecimal> f) {
        BigDecimal sum = items.stream().map(f).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sum.compareTo(header) != 0) diff.put(name, sum.subtract(header));
    }

    // ---------------------------------------------------------------- 도우미

    /** 발주를 먼저, 그다음 선적 */
    CargoShipmentRow lock(long id, LocalDateTime seen) {
        lockOrdersOf(mapper.findPlanIds(id));
        CargoShipmentRow s = mapper.lockCargoShipment(id);
        if (s == null) throw new BusinessException(ErrorCode.CARGO_SHIPMENT_NOT_FOUND, "선적이 없습니다.");
        if (!Objects.equals(s.getUpdatedAt(), seen)) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다. 다시 열어 주세요.");
        return s;
    }

    /** 발주를 잠근 뒤 다시 읽은 예정. 실은 수량도 잠근 뒤의 값이다 */
    private Map<Long, Map<String, Object>> lockOrdersOf(java.util.Collection<Long> planIds) {
        Set<Long> ids = new TreeSet<>();
        for (Map<String, Object> p : plans(planIds).values()) ids.add(num(p, "PURCHASE_ORDER_ID"));
        orders.lockOrders(ids);
        return plans(planIds);
    }

    private Map<Long, Map<String, Object>> plans(java.util.Collection<Long> ids) {
        Map<Long, Map<String, Object>> out = new TreeMap<>();
        if (!ids.isEmpty()) for (Map<String, Object> p : mapper.findPlans(ids)) out.put(num(p, "INBOUND_PLAN_ID"), p);
        return out;
    }

    private void header(CargoShipmentRow s, Form f) {
        if (f.forwarderVendorId() == null || !"FORWARDER".equals(mapper.findVendorType(f.forwarderVendorId()))) throw invalid("포워더를 골라 주세요.");
        if (f.transportModeCd() == null || !Set.of("SEA", "AIR", "EXPRESS").contains(f.transportModeCd())) throw invalid("운송 수단은 해상, 항공, 특송입니다.");
        s.forwarderVendorId = f.forwarderVendorId();
        s.transportModeCd = f.transportModeCd();
        s.loadingPortNm = f.loadingPortNm() == null || f.loadingPortNm().isBlank() ? null : text(f.loadingPortNm(), 34, "선적항");
        s.dischargePortNm = f.dischargePortNm() == null || f.dischargePortNm().isBlank() ? null : text(f.dischargePortNm(), 34, "도착항");
        s.expectedArrivalAt = f.expectedArrivalAt();
        s.containerCnt = count(f.containerCnt(), "컨테이너 수");
        s.boxCnt = count(f.boxCnt(), "박스 수");
    }

    /** 배가 입고 예정일보다 늦게 닿으면 예정일도 그날로 미룬다. 당기지는 않는다: 통관과 국내 운송에 며칠이 걸릴지는 사람이 정한다 (WC-233 A) */
    private void postpone(CargoShipmentRow s, List<ProductionPlanRow> plans, LocalDateTime now) {
        if (s.expectedArrivalAt == null) return;
        LocalDate dt = s.expectedArrivalAt.toLocalDate();
        for (ProductionPlanRow p : plans) if (p.open() && dt.isAfter(p.plannedDt)) inbound.changeDate(p, dt, "CARGO_SHIPMENT_DELAY", now);
    }

    private static void requireShippable(Map<String, Object> p) {
        String vr = (String) p.get("VENDOR_RETURN_STATUS_CD"), status = (String) p.get("PURCHASE_ORDER_STATUS_CD");
        if (vr == null ? !"CONFIRMED".equals(status) : !Set.of("CONFIRMED", "RECEIVED").contains(status) || !Set.of("APPROVED", "CARRIED_OUT", "COMPLETED").contains(vr))
            throw conflict("확정한 발주의 물건만 실을 수 있습니다: " + p.get("PURCHASE_ORDER_NO"));
    }

    private static void requireAfterOrder(CargoShipmentRow s, Map<String, Object> p) {
        Object c = p.get("CONFIRMED_AT");
        LocalDate confirmed = c instanceof java.sql.Timestamp t ? t.toLocalDateTime().toLocalDate() : ((LocalDateTime) c).toLocalDate();
        if (s.departedAt.toLocalDate().isBefore(confirmed)) throw invalid("출항 일시가 발주 확정보다 앞섭니다: " + p.get("PURCHASE_ORDER_NO"));
    }

    private static void requireNotCleared(CargoShipmentRow s) {
        if (s.clearedDt != null) throw conflict("통관을 끝낸 선적은 고칠 수 없습니다.");
    }

    private static CargoOutcomeHandler.Line line(CargoShipmentItemRow i, Map<String, Object> p) {
        return new CargoOutcomeHandler.Line(i.cargoShipmentId, i.cargoShipmentItemId, i.inboundPlanId, i.purchaseOrderLineId, num(p, "SUPPLIER_VENDOR_ID"), (BigDecimal) p.get("UNIT_PRICE_AMT"), i.shippedQty,
                (String) p.get("CURRENCY_CD"), (String) p.get("INCOTERMS_CD"), p.get("VENDOR_RETURN_STATUS_CD") != null);
    }

    static BigDecimal won(BigDecimal v, String what) {
        if (v == null || v.signum() < 0 || v.stripTrailingZeros().scale() > 0 || v.precision() - v.scale() > 15) throw invalid(what + "은(는) 0 이상의 원 단위 금액입니다.");
        return v.setScale(0, RoundingMode.UNNECESSARY);
    }

    private static Integer count(Integer v, String what) {
        if (v != null && (v < 0 || v > 100_000)) throw invalid(what + "이(가) 틀렸습니다.");
        return v;
    }

    static String text(String v, int max, String what) {
        String s = v == null ? "" : v.strip();
        if (s.isEmpty() || s.length() > max) throw invalid(what + "은(는) 1~" + max + "자입니다.");
        return s;
    }

    private static long num(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }

    static BusinessException invalid(String m) { return new BusinessException(ErrorCode.CARGO_SHIPMENT_INPUT_INVALID, m); }

    static BusinessException conflict(String m) { return new BusinessException(ErrorCode.CARGO_SHIPMENT_STATE_CONFLICT, m); }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
