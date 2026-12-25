package com.shop.importing.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.importing.domain.CargoShipmentRow;
import com.shop.importing.domain.LandedCostChargeRow;
import com.shop.importing.mapper.CargoShipmentMapper;
import com.shop.sourcing.service.PurchaseOrderService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 부대비 청구를 받아 적고 취소한다 (WC-237 A, WC-238 A, WC-414 A). 원가에 나누는 일은 입고 원가 모듈이 한다.
 * <ul>
 *   <li>같은 업체, 같은 비용 종류, 같은 증빙 번호와 줄 번호는 한 번만. 취소한 것은 세지 않는다.</li>
 *   <li>대상의 원가가 이미 확정됐으면 늦은 청구로 표시해 받아 두기만 한다.</li>
 *   <li>나눈 뒤에는 여기서 취소하지 못한다. 잠금은 선적이나 발주 → 청구.</li>
 * </ul>
 */
@Service
public class LandedCostChargeService {

    static final Set<String> TYPES = Set.of("SEA_FREIGHT", "AIR_FREIGHT", "DOMESTIC_FREIGHT", "CUSTOMS_FEE", "CUSTOMS_DUTY", "INSURANCE", "INSPECTION_FEE", "OTHER");
    static final Set<String> VENDORS = Set.of("FORWARDER", "CUSTOMS_BROKER", "INSPECTION_AGENCY", "PRODUCTION_SUPPLIER");

    /** 청구 금액은 부가세를 뺀 값이다. 대상은 선적과 발주 가운데 하나 */
    public record Form(Long billingVendorId, String landedCostTypeCd, Long cargoShipmentId, String purchaseOrderNo, String currencyCd, BigDecimal chargeForeignAmt, BigDecimal vatAmt,
                       String evidenceNo, Integer evidenceLineSn, LocalDate billedDt, LocalDate evidenceIssuedDt) {}

    private final CargoShipmentMapper mapper;
    private final PurchaseOrderService orders;
    private final ExchangeRateService rates;
    private final List<CargoOutcomeHandler> outcomes;
    private final Clock clock;

    public LandedCostChargeService(CargoShipmentMapper mapper, PurchaseOrderService orders, ExchangeRateService rates, List<CargoOutcomeHandler> outcomes, Clock clock) {
        this.mapper = mapper;
        this.orders = orders;
        this.rates = rates;
        this.outcomes = outcomes;
        this.clock = clock;
    }

    @Transactional
    public long register(Form f) {
        LocalDateTime now = now();
        if (f.landedCostTypeCd() == null || !TYPES.contains(f.landedCostTypeCd())) throw invalid("비용 종류를 골라 주세요.");
        String vendor = f.billingVendorId() == null ? null : mapper.findVendorType(f.billingVendorId());
        if (vendor == null || !VENDORS.contains(vendor)) throw invalid("청구한 업체는 포워더, 관세사, 검사 업체, 협력사 가운데 하나입니다.");
        if ((f.cargoShipmentId() == null) == (f.purchaseOrderNo() == null)) throw invalid("선적과 발주 가운데 하나만 골라 주세요.");
        if ("CUSTOMS_DUTY".equals(f.landedCostTypeCd()) && f.cargoShipmentId() == null) throw invalid("관세 청구는 선적에 붙입니다.");
        if (f.billedDt() == null || f.billedDt().isAfter(now.toLocalDate())) throw invalid("청구 일자는 오늘까지여야 합니다.");
        if (f.evidenceIssuedDt() != null && f.evidenceIssuedDt().isAfter(now.toLocalDate())) throw invalid("증빙 작성 일자는 오늘까지여야 합니다.");
        LandedCostChargeRow c = new LandedCostChargeRow();
        c.billingVendorId = f.billingVendorId();
        c.landedCostTypeCd = f.landedCostTypeCd();
        c.currencyCd = f.currencyCd() == null ? "KRW" : f.currencyCd();
        boolean won = "KRW".equals(c.currencyCd);
        if (!won && !ExchangeRateService.CURRENCIES.contains(c.currencyCd)) throw invalid("통화는 KRW, USD, CNY, VND, EUR, JPY입니다.");
        BigDecimal amt = f.chargeForeignAmt();
        if (amt == null || amt.signum() <= 0 || amt.stripTrailingZeros().scale() > ExchangeRateService.digits(c.currencyCd) || amt.compareTo(new BigDecimal("1000000000000")) > 0) throw invalid("청구 금액이 틀렸습니다.");
        c.chargeForeignAmt = amt;
        if (!won) c.exchangeRateVal = rates.base(c.currencyCd, f.billedDt()).perUnit();
        c.chargeKrwAmt = won ? amt : ExchangeRateService.krw(amt, c.exchangeRateVal);
        c.vatAmt = f.vatAmt() == null ? BigDecimal.ZERO : CargoShipmentService.won(f.vatAmt(), "부가세");
        c.evidenceNo = CargoShipmentService.text(f.evidenceNo(), 40, "증빙 번호").toUpperCase();
        c.evidenceLineSn = f.evidenceLineSn() == null ? 1 : f.evidenceLineSn();
        if (c.evidenceLineSn < 1 || c.evidenceLineSn > 999) throw invalid("청구서 줄 번호는 1~999입니다.");
        c.billedDt = f.billedDt();
        c.evidenceIssuedDt = f.evidenceIssuedDt();
        c.chargeStatusCd = "RECEIVED";
        if (f.cargoShipmentId() != null) {
            CargoShipmentRow s = mapper.lockCargoShipment(f.cargoShipmentId());
            if (s == null) throw new BusinessException(ErrorCode.CARGO_SHIPMENT_NOT_FOUND, "선적이 없습니다.");
            c.cargoShipmentId = s.cargoShipmentId;
        } else {
            Map<String, Object> o = mapper.findOrderRef(f.purchaseOrderNo(), null);
            if (o == null) throw invalid("발주가 없습니다: " + f.purchaseOrderNo());
            c.purchaseOrderId = ((Number) o.get("PURCHASE_ORDER_ID")).longValue();
            if (!Set.of("CONFIRMED", "RECEIVED").contains(orders.lockOrders(List.of(c.purchaseOrderId)).getFirst().purchaseOrderStatusCd)) throw conflict("확정한 발주에만 부대비를 붙입니다.");
        }
        Long same = mapper.findDuplicateCharge(c);
        if (same != null) throw new BusinessException(ErrorCode.LANDED_COST_CHARGE_DUPLICATE, "이미 넣은 청구입니다. 청구서 한 장을 둘로 나눠 적는 것이면 줄 번호를 2로 해 주세요.", Map.of("landedCostChargeId", same));
        c.lateChargeYn = mapper.lockReceiptCosts(c.cargoShipmentId, c.purchaseOrderId).contains("Y") ? "Y" : "N";
        mapper.insertLandedCostCharge(c);
        for (CargoOutcomeHandler h : outcomes) h.chargesChanged(c.cargoShipmentId, c.purchaseOrderId, now);
        return c.landedCostChargeId;
    }

    @Transactional
    public void cancel(long id, long rowVer, String reason) {
        String why = CargoShipmentService.text(reason, 167, "취소 사유");
        Map<String, Object> ref = ref(id);
        if (ref.get("CARGO_SHIPMENT_ID") != null) mapper.lockCargoShipment(((Number) ref.get("CARGO_SHIPMENT_ID")).longValue());
        else orders.lockOrders(List.of(((Number) ref.get("PURCHASE_ORDER_ID")).longValue()));
        // 원가 → 청구 순서. 검수가 원가를 쥐고 청구를 기다리는 것과 엇갈리지 않게 (28번)
        mapper.lockReceiptCosts(ref.get("CARGO_SHIPMENT_ID") == null ? null : ((Number) ref.get("CARGO_SHIPMENT_ID")).longValue(), ref.get("PURCHASE_ORDER_ID") == null ? null : ((Number) ref.get("PURCHASE_ORDER_ID")).longValue());
        LandedCostChargeRow c = mapper.lockLandedCostCharge(id);
        if (c.rowVer != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다. 다시 열어 주세요.");
        if ("ALLOCATED".equals(c.chargeStatusCd)) throw conflict("이미 원가에 나눈 청구입니다. 정산의 손실·조정으로 바로잡아 주세요.");
        if (!"RECEIVED".equals(c.chargeStatusCd)) throw conflict("이미 취소한 청구입니다.");
        c.chargeStatusCd = "CANCELED";
        c.cancelReasonCn = why;
        mapper.updateLandedCostCharge(c);
        for (CargoOutcomeHandler h : outcomes) h.chargesChanged(c.cargoShipmentId, c.purchaseOrderId, now());
    }

    /** 이 청구가 붙은 선적이나 발주 번호 (담당 브랜드 확인용) */
    public Map<String, Object> ref(long id) {
        Map<String, Object> r = mapper.findChargeRef(id);
        if (r == null) throw new BusinessException(ErrorCode.LANDED_COST_CHARGE_NOT_FOUND, "부대비 청구가 없습니다.");
        return r;
    }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.LANDED_COST_CHARGE_INPUT_INVALID, m); }

    private static BusinessException conflict(String m) { return new BusinessException(ErrorCode.LANDED_COST_CHARGE_STATE_CONFLICT, m); }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
