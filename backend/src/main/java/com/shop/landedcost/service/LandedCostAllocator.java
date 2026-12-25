package com.shop.landedcost.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.importing.domain.LandedCostChargeRow;
import com.shop.importing.mapper.CargoShipmentMapper;
import com.shop.landedcost.domain.ReceiptCostRow;
import com.shop.landedcost.mapper.LandedCostMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 운임, 보험료, 관세를 입고 원가에 나눈다 (WC-434 A, 나눠 도착하는 선적은 10번의 제안과 27번의 동의).
 * <ul>
 *   <li>원가를 확정할 때 그때까지 받은 청구 가운데 도착한 만큼만 넣는다. 몫은 누계로 센다: round(상품의 배분액 x 누적 도착 / 실은 수량) - 앞에 넣은 합. 다 도착하면 합이 청구와 1원까지 같다.</li>
 *   <li>상품에 나누는 비율: 관세는 신고필증의 상품별 관세, 나머지는 상품별 과세가격, 발주에 바로 붙은 비용은 발주 금액. 끝수는 비율이 가장 큰 상품에.</li>
 *   <li>통관을 끝내기 전에는 비율이 없어 선적의 비용을 나누지 않는다. 다 나누지 못한 청구는 "받음"으로 남고 매일 검증이 알린다.</li>
 * </ul>
 * 잠금: 입고 원가 행을 쥔 뒤 청구를 번호 순으로. 청구 등록은 원가 행을 공유 잠금으로 읽어 확정과 겹치지 않아야 한다.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class LandedCostAllocator {

    static final String AMT = "금액", CHARGES = "청구", ESTIMATE = "추정", APPROVED_BY = "승인관리자", PAST = "지난추정";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final LandedCostMapper mapper;
    private final CargoShipmentMapper charges;

    public LandedCostAllocator(LandedCostMapper mapper, CargoShipmentMapper charges) {
        this.mapper = mapper;
        this.charges = charges;
    }

    /** 상품 하나. key는 선적 상품이나 발주 줄, qty는 그 상품의 모든 수량 */
    record Part(long key, BigDecimal qty, BigDecimal weight) {}

    /** 확정하려는 원가 행의 부대비 칸을 채운다 (저장은 부른 쪽이). 다시 확정하는 행이면 새로 센다 */
    void fill(ReceiptCostRow c) {
        ObjectNode out = JSON.createObjectNode();
        JsonNode old = c.landedCostJson == null ? null : JSON.readTree(c.landedCostJson);
        BigDecimal sum = BigDecimal.ZERO;
        for (Map.Entry<String, List<LandedCostChargeRow>> g : groups(c).entrySet()) {
            List<LandedCostChargeRow> cs = g.getValue();
            boolean ship = cs.getFirst().cargoShipmentId != null;
            List<Part> parts = parts(cs.getFirst(), g.getKey());
            long mine = ship ? c.cargoShipmentItemId : c.purchaseOrderLineId;
            BigDecimal total = total(cs), part = split(total, parts).get(mine);
            if (part == null) continue;
            Part p = parts.stream().filter(x -> x.key() == mine).findFirst().orElseThrow();
            BigDecimal arrived = c.receiptQty, given = BigDecimal.ZERO, givenAll = BigDecimal.ZERO;
            for (Map<String, Object> o : mapper.findLiveCosts(cs.getFirst().cargoShipmentId, cs.getFirst().purchaseOrderId)) {
                if (((Number) o.get("RECEIPT_COST_ID")).longValue() == c.receiptCostId) continue;
                BigDecimal amt = amountOf(o.get("LANDED_COST_JSON"), g.getKey(), cs);
                if (amt == null) continue;
                givenAll = givenAll.add(amt);
                if (((Number) o.get("PART_ID")).longValue() != mine) continue;
                given = given.add(amt);
                arrived = arrived.add((BigDecimal) o.get("RECEIPT_QTY"));
            }
            BigDecimal share = share(part, p.qty(), arrived, given).min(total.subtract(givenAll)).max(BigDecimal.ZERO);
            ObjectNode n = out.putObject(g.getKey());
            n.put(AMT, share);
            ArrayNode ids = n.putArray(CHARGES);
            cs.forEach(x -> ids.add(x.landedCostChargeId));
            if (old != null && old.get(g.getKey()) != null) keep(old.get(g.getKey()), n);
            sum = sum.add(share);
        }
        // 해상으로 추정했는데 항공 청구가 온 것처럼 유형이 달라져도 추정의 기록은 금액 없이 남긴다
        if (old != null) for (Map.Entry<String, JsonNode> e : old.properties()) if (out.get(e.getKey()) == null) {
            ObjectNode n = JSON.createObjectNode();
            keep(e.getValue(), n);
            if (!n.isEmpty()) out.set(e.getKey(), n);
        }
        c.landedCostJson = out.isEmpty() ? null : JSON.writeValueAsString(out);
        c.landedCostAmt = sum;
    }

    /** 금액은 청구로 바뀌어도 추정과 그 판단의 기록은 옮긴다 (WC-456 A). 승인받지 못한 채 청구가 온 추정도 남는다 */
    private static void keep(JsonNode from, ObjectNode to) {
        if (from.get(ESTIMATE) != null) to.set(ESTIMATE, from.get(ESTIMATE));
        if (from.get(PAST) != null) to.set(PAST, from.get(PAST));
    }

    /** 원가 행을 저장한 뒤: 다 나눈 묶음의 청구는 배분 완료로, 입고 정정으로 다시 모자라진 묶음은 받음으로 */
    void refresh(ReceiptCostRow c, LocalDateTime now) {
        for (Map.Entry<String, List<LandedCostChargeRow>> g : groups(c).entrySet()) {
            List<LandedCostChargeRow> cs = g.getValue();
            BigDecimal given = BigDecimal.ZERO;
            for (Map<String, Object> o : mapper.findLiveCosts(cs.getFirst().cargoShipmentId, cs.getFirst().purchaseOrderId)) {
                BigDecimal amt = amountOf(o.get("LANDED_COST_JSON"), g.getKey(), cs);
                if (amt != null) given = given.add(amt);
            }
            String next = given.compareTo(total(cs)) == 0 ? "ALLOCATED" : "RECEIVED";
            for (LandedCostChargeRow x : cs) if (!next.equals(x.chargeStatusCd)) {
                x.chargeStatusCd = next;
                x.allocatedAt = "ALLOCATED".equals(next) ? now : null;
                charges.updateLandedCostCharge(x);
            }
        }
    }

    /** 일부라도 원가에 넣은 청구를 취소하면 원가의 근거가 사라진다 */
    void requireUnused(Long shipmentId, Long orderId) {
        if (mapper.existsCanceledInCost(shipmentId, orderId)) throw new BusinessException(ErrorCode.LANDED_COST_CHARGE_STATE_CONFLICT, "이미 원가에 나눈 청구는 취소할 수 없습니다. 정산의 손실·조정으로 바로잡아 주세요.");
    }

    /** 이 원가에 걸린 청구를 비용 종류마다. 늦은 청구와 취소는 빼고, 같은 종류가 선적과 발주에 모두 있으면 선적의 것만 (한 칸에 섞지 않는다) */
    private Map<String, List<LandedCostChargeRow>> groups(ReceiptCostRow c) {
        Map<String, List<LandedCostChargeRow>> out = new TreeMap<>();
        for (long id : mapper.findChargeIds(c.cargoShipmentItemId, c.purchaseOrderLineId)) {
            LandedCostChargeRow x = charges.lockLandedCostCharge(id);
            if (!"CANCELED".equals(x.chargeStatusCd) && "N".equals(x.lateChargeYn)) out.computeIfAbsent(x.landedCostTypeCd, k -> new ArrayList<>()).add(x);
        }
        out.replaceAll((k, v) -> v.stream().anyMatch(x -> x.cargoShipmentId != null) ? v.stream().filter(x -> x.cargoShipmentId != null).toList() : v);
        return out;
    }

    private List<Part> parts(LandedCostChargeRow c, String type) {
        List<Map<String, Object>> rows = c.cargoShipmentId != null ? mapper.findShipmentParts(c.cargoShipmentId, "CUSTOMS_DUTY".equals(type)) : mapper.findOrderParts(c.purchaseOrderId);
        return rows.stream().map(m -> new Part(((Number) m.get("PART_ID")).longValue(), new BigDecimal(m.get("QTY").toString()), new BigDecimal(m.get("WEIGHT").toString()))).toList();
    }

    private static BigDecimal total(List<LandedCostChargeRow> cs) { return cs.stream().map(x -> x.chargeKrwAmt).reduce(BigDecimal.ZERO, BigDecimal::add); }

    /** 이 종류의 칸이 지금 묶음의 청구를 가리키면 그 금액, 아니면 null */
    private static BigDecimal amountOf(Object json, String type, List<LandedCostChargeRow> cs) {
        JsonNode n = json == null ? null : JSON.readTree(json.toString()).get(type);
        if (n == null) return null;
        if (n.get(CHARGES) == null) return null;   // 청구 없이 추정만 있음
        for (JsonNode id : n.get(CHARGES)) if (cs.stream().anyMatch(x -> x.landedCostChargeId == id.asLong())) return new BigDecimal(n.get(AMT).asString());
        return null;
    }

    /** 상품마다 나눈 금액. 끝수는 비율이 가장 큰 상품에 (같으면 앞 번호). 비율이 모두 0이면 비어 있다 */
    static Map<Long, BigDecimal> split(BigDecimal total, List<Part> parts) {
        BigDecimal all = parts.stream().map(Part::weight).reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<Long, BigDecimal> out = new LinkedHashMap<>();
        if (all.signum() == 0) return out;
        BigDecimal left = total;
        Part big = parts.getFirst();
        for (Part p : parts) {
            BigDecimal a = total.multiply(p.weight()).divide(all, 0, RoundingMode.DOWN);
            out.put(p.key(), a);
            left = left.subtract(a);
            if (p.weight().compareTo(big.weight()) > 0) big = p;
        }
        out.merge(big.key(), left, BigDecimal::add);
        return out;
    }

    /** 누계로 센 이번 몫 */
    static BigDecimal share(BigDecimal part, BigDecimal qty, BigDecimal arrived, BigDecimal given) {
        return part.multiply(arrived.min(qty)).divide(qty, 0, RoundingMode.HALF_UP).subtract(given);
    }
}
