package com.shop.landedcost.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.importing.mapper.CargoShipmentMapper;
import com.shop.landedcost.domain.ReceiptCostRow;
import com.shop.landedcost.mapper.LandedCostMapper;
import com.shop.landedcost.mapper.ReceiptCostRowMapper;
import com.shop.landedcost.service.LandedCostAllocator.Part;
import com.shop.payable.service.SupplierRefundService;
import com.shop.sourcing.service.SourcingFiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.shop.landedcost.service.LandedCostAllocator.AMT;
import static com.shop.landedcost.service.LandedCostAllocator.APPROVED_BY;
import static com.shop.landedcost.service.LandedCostAllocator.CHARGES;
import static com.shop.landedcost.service.LandedCostAllocator.ESTIMATE;
import static com.shop.landedcost.service.LandedCostAllocator.PAST;

/**
 * 청구서가 오지 않은 배의 운임을 견적서나 계약의 금액으로 임시 계산한다 (WC-454 조건부 A, 10번 2026-12-25).
 * <ul>
 *   <li>문서와 금액을 넣은 사람이 아닌 관리자가 승인해야 원가에 들어간다. 승인해도 원가는 임시다. 청구서가 오면 확정할 때 청구 금액으로 바뀐다.</li>
 *   <li>금액은 배 한 척의 운임이다. 배에 실은 상품 전체의 산 금액으로 나누고, 그 가운데 도착한 수량만큼만 넣는다. 도착한 것끼리만 나누면 먼저 온 물건이 배의 운임을 다 떠안는다.</li>
 *   <li>한 배의 운임에 살아 있는 추정은 하나다. 나중에 온 물건은 같은 문서, 같은 금액으로 다시 요청한다.</li>
 * </ul>
 * 잠금: 선적 → 입고 원가 (번호 순). 청구 등록과 같은 순서다.
 */
@Service
public class FreightEstimateService {

    private static final String DOC_KIND = "문서종류", DOC_NO = "문서번호", FILE = "파일번호", SHA = "지문", REQUESTED_BY = "요청관리자", APPROVED_AT = "승인일시", PROPOSED = "제안금액", TOTAL = "문서금액", REQUESTED_AT = "요청일시", DECISION = "판단", DECIDED_BY = "판단관리자", DECIDED_AT = "판단일시", REASON = "까닭";
    private static final Set<String> TYPES = Set.of("SEA_FREIGHT", "AIR_FREIGHT"), KINDS = Set.of("QUOTE", "CONTRACT");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final LandedCostMapper mapper;
    private final ReceiptCostRowMapper rows;
    private final CargoShipmentMapper shipments;
    private final SourcingFiles files;
    private final Clock clock;

    public FreightEstimateService(LandedCostMapper mapper, ReceiptCostRowMapper rows, CargoShipmentMapper shipments, SourcingFiles files, Clock clock) {
        this.mapper = mapper;
        this.rows = rows;
        this.shipments = shipments;
        this.files = files;
        this.clock = clock;
    }

    /** freightAmt: 문서에 적힌 배 한 척의 운임 (원화) */
    public record Form(String landedCostTypeCd, String documentKind, String documentNo, BigDecimal freightAmt) {}

    /** 넣은 금액. 승인 전에는 원가에 들어가지 않는다 */
    @Transactional
    public Map<String, Object> request(long me, long shipmentId, Form f, byte[] pdf) {
        if (f.landedCostTypeCd() == null || !TYPES.contains(f.landedCostTypeCd())) throw invalid("해상 운임이나 항공 운임만 추정할 수 있습니다.");
        if (f.documentKind() == null || !KINDS.contains(f.documentKind())) throw invalid("견적서와 계약 가운데 고르세요.");
        String no = f.documentNo() == null ? "" : f.documentNo().strip().toUpperCase();
        if (no.isEmpty() || no.length() > 40) throw invalid("문서 번호는 1~40자입니다.");
        BigDecimal total = f.freightAmt();
        if (total == null || total.signum() <= 0 || total.stripTrailingZeros().scale() > 0 || total.compareTo(new BigDecimal("100000000000")) > 0) throw invalid("운임은 0보다 큰 원화 금액이어야 합니다.");
        if (pdf == null || pdf.length == 0) throw invalid("견적서나 계약의 PDF를 올려 주세요.");
        List<ReceiptCostRow> all = lock(shipmentId);
        List<ReceiptCostRow> targets = new ArrayList<>();
        Map<Long, BigDecimal> given = new LinkedHashMap<>(), arrived = new LinkedHashMap<>();
        for (ReceiptCostRow c : all) {
            Map.Entry<String, JsonNode> e = estimate(c);
            if (e == null) {
                targets.add(c);
                continue;
            }
            JsonNode n = e.getValue();
            if (!e.getKey().equals(f.landedCostTypeCd()) || !no.equals(n.get(DOC_NO).asString()) || total.compareTo(new BigDecimal(n.get(TOTAL).asString())) != 0)
                throw conflict("이 배의 운임에는 다른 추정(" + n.get(DOC_NO).asString() + ")이 있습니다. 바꾸려면 앞의 추정을 거두고 새로 승인받으세요.");
            given.merge(c.cargoShipmentItemId, new BigDecimal(n.get(PROPOSED).asString()), BigDecimal::add);
            arrived.merge(c.cargoShipmentItemId, c.receiptQty, BigDecimal::add);
        }
        if (targets.isEmpty()) throw conflict(all.isEmpty() ? "아직 도착한 물건이 없거나 원가가 모두 확정됐습니다." : "도착한 물건에는 추정을 이미 넣었습니다.");
        if (!mapper.findMissing(targets.getFirst().cargoShipmentItemId).contains("FREIGHT")) throw conflict("운임 청구가 이미 왔거나 운임이 물건값에 들어 있는 거래입니다.");
        List<Part> parts = mapper.findShipmentValueParts(shipmentId).stream().map(m -> new Part(((Number) m.get("PART_ID")).longValue(), new BigDecimal(m.get("QTY").toString()), new BigDecimal(m.get("WEIGHT").toString()))).toList();
        Map<Long, BigDecimal> split = LandedCostAllocator.split(total, parts);
        SourcingFiles.Stored file = files.putPdf("freight-estimates", pdf);
        BigDecimal sum = BigDecimal.ZERO;
        for (ReceiptCostRow c : targets) {
            long k = c.cargoShipmentItemId;
            BigDecimal qty = parts.stream().filter(p -> p.key() == k).findFirst().orElseThrow().qty();
            BigDecimal amt = LandedCostAllocator.share(split.get(k), qty, arrived.merge(k, c.receiptQty, BigDecimal::add), given.getOrDefault(k, BigDecimal.ZERO));
            if (amt.signum() <= 0) throw conflict("도착한 수량이 실은 수량보다 많아 더 나눌 운임이 없습니다.");
            given.merge(k, amt, BigDecimal::add);
            ObjectNode root = json(c), n = JSON.createObjectNode();
            n.put(DOC_KIND, f.documentKind()).put(DOC_NO, no).put(FILE, file.path()).put(SHA, HexFormat.of().formatHex(file.sha256())).put(TOTAL, total).put(REQUESTED_BY, me).put(REQUESTED_AT, LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS).toString()).put(PROPOSED, amt);
            if (root.get(f.landedCostTypeCd()) == null) root.putObject(f.landedCostTypeCd());
            ((ObjectNode) root.get(f.landedCostTypeCd())).set(ESTIMATE, n);
            save(c, root);
            sum = sum.add(amt);
        }
        return Map.of("proposedAmt", sum, "lines", targets.size());
    }

    /** 넣은 사람이 아닌 관리자의 승인. 본 문서 번호와 금액이 지금 것과 같아야 한다. 돌려주는 값은 원가에 넣은 금액 */
    @Transactional
    public BigDecimal approve(long me, long shipmentId, String seenDocumentNo, BigDecimal seenProposedAmt) {
        String at = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS).toString();
        BigDecimal sum = BigDecimal.ZERO;
        List<ReceiptCostRow> waiting = waiting(lock(shipmentId));
        if (waiting.isEmpty()) throw conflict("승인을 기다리는 운임 추정이 없습니다.");
        for (ReceiptCostRow c : waiting) {
            Map.Entry<String, JsonNode> e = estimate(c);
            if (e.getValue().get(REQUESTED_BY).asLong() == me) throw conflict("추정을 넣은 사람은 승인할 수 없습니다.");
            if (!e.getValue().get(DOC_NO).asString().equals(seenDocumentNo)) throw conflict("그사이 문서가 바뀌었습니다. 다시 열어 주세요.");
            ObjectNode root = json(c), type = (ObjectNode) root.get(e.getKey()), n = (ObjectNode) type.get(ESTIMATE);
            BigDecimal amt = new BigDecimal(n.get(PROPOSED).asString());
            n.put(APPROVED_BY, me).put(APPROVED_AT, at);
            type.put(AMT, amt);
            save(c, root);
            sum = sum.add(amt);
        }
        if (seenProposedAmt == null || seenProposedAmt.compareTo(sum) != 0) throw conflict("그사이 금액이 바뀌었습니다. 다시 열어 주세요.");
        return sum;
    }

    /** 추정을 거둔다. 승인한 것도 원가가 확정되기 전이면 거둘 수 있다. pendingOnly면 승인을 기다리는 것만 (승인자의 반려). 누가 왜 거뒀는지는 `지난추정`에 남고 지우지 않는다 (WC-456 A) */
    @Transactional
    public BigDecimal remove(long me, long shipmentId, boolean pendingOnly, String reason) {
        String at = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS).toString();
        List<ReceiptCostRow> found = lock(shipmentId).stream().filter(c -> estimate(c) != null && (!pendingOnly || pending(c))).toList();
        if (found.isEmpty()) throw conflict("거둘 운임 추정이 없습니다.");
        BigDecimal sum = BigDecimal.ZERO;
        for (ReceiptCostRow c : found) {
            Map.Entry<String, JsonNode> e = estimate(c);
            sum = sum.add(new BigDecimal(e.getValue().get(PROPOSED).asString()));
            ObjectNode root = json(c), type = (ObjectNode) root.get(e.getKey()), n = (ObjectNode) type.remove(ESTIMATE);
            type.remove(AMT);
            n.put(DECISION, pendingOnly ? "반려" : "거둠").put(DECIDED_BY, me).put(DECIDED_AT, at).put(REASON, reason);
            (type.get(PAST) == null ? type.putArray(PAST) : (ArrayNode) type.get(PAST)).add(n);
            save(c, root);
        }
        return sum;
    }

    /** 이 배의 지금 추정. 없으면 비어 있다 */
    @Transactional(readOnly = true)
    public Map<String, Object> view(long shipmentId, long me) {
        Map<String, Object> out = new LinkedHashMap<>();
        BigDecimal proposed = BigDecimal.ZERO, approved = BigDecimal.ZERO;
        boolean mine = false;
        for (Map<String, Object> m : mapper.findLiveCosts(shipmentId, null)) for (Map.Entry<String, JsonNode> t : JSON.readTree(m.get("LANDED_COST_JSON").toString()).properties()) {
            JsonNode n = t.getValue().get(ESTIMATE);
            if (n == null) continue;
            out.put("landedCostTypeCd", t.getKey());
            out.put("documentKind", n.get(DOC_KIND).asString());
            out.put("documentNo", n.get(DOC_NO).asString());
            out.put("freightAmt", new BigDecimal(n.get(TOTAL).asString()));
            out.put("replacedByCharge", t.getValue().get(CHARGES) != null);
            BigDecimal amt = new BigDecimal(n.get(PROPOSED).asString());
            if (n.get(APPROVED_BY) != null) approved = approved.add(amt);
            else {
                proposed = proposed.add(amt);
                mine |= n.get(REQUESTED_BY).asLong() == me;
            }
        }
        if (out.isEmpty()) return out;
        out.put("pendingAmt", proposed);
        out.put("approvedAmt", approved);
        out.put("approvable", proposed.signum() > 0 && !mine);
        return out;
    }

    /** 증빙 PDF. 넣을 때의 지문과 다르면 주지 않는다 */
    @Transactional(readOnly = true)
    public byte[] file(long shipmentId) {
        JsonNode n = null;
        for (Map<String, Object> m : mapper.findLiveCosts(shipmentId, null)) for (Map.Entry<String, JsonNode> t : JSON.readTree(m.get("LANDED_COST_JSON").toString()).properties())
            if (t.getValue().get(ESTIMATE) != null) n = t.getValue().get(ESTIMATE);
        if (n == null) throw conflict("이 배에는 운임 추정이 없습니다.");
        return SupplierRefundService.checked(files.read(n.get(FILE).asString()), n.get(SHA).asString());
    }

    // ---------------------------------------------------------------- 도우미

    /** 배와, 아직 확정하지 않은 살아 있는 원가 행 */
    private List<ReceiptCostRow> lock(long shipmentId) {
        if (shipments.lockCargoShipment(shipmentId) == null) throw new BusinessException(ErrorCode.CARGO_SHIPMENT_NOT_FOUND, "선적이 없습니다.");
        List<Long> ids = mapper.findProvisional(shipmentId, null).stream().map(m -> ((Number) m.get("RECEIPT_COST_ID")).longValue()).toList();
        return ids.isEmpty() ? List.of() : rows.lockReceiptCosts(ids).stream().filter(c -> "PROVISIONAL".equals(c.costStatusCd)).toList();
    }

    private static List<ReceiptCostRow> waiting(List<ReceiptCostRow> all) { return all.stream().filter(FreightEstimateService::pending).toList(); }

    private static boolean pending(ReceiptCostRow c) {
        Map.Entry<String, JsonNode> e = estimate(c);
        return e != null && e.getValue().get(APPROVED_BY) == null;
    }

    /** 유형과 그 추정. 없으면 null */
    private static Map.Entry<String, JsonNode> estimate(ReceiptCostRow c) {
        for (Map.Entry<String, JsonNode> t : json(c).properties()) if (t.getValue().get(ESTIMATE) != null) return Map.entry(t.getKey(), t.getValue().get(ESTIMATE));
        return null;
    }

    private static ObjectNode json(ReceiptCostRow c) { return c.landedCostJson == null ? JSON.createObjectNode() : (ObjectNode) JSON.readTree(c.landedCostJson); }

    private void save(ReceiptCostRow c, ObjectNode root) {
        BigDecimal sum = BigDecimal.ZERO;
        for (Map.Entry<String, JsonNode> t : root.properties()) if (t.getValue().get(AMT) != null) sum = sum.add(new BigDecimal(t.getValue().get(AMT).asString()));
        c.landedCostJson = root.isEmpty() ? null : JSON.writeValueAsString(root);
        c.landedCostAmt = sum;
        c.totalCostAmt = c.goodsKrwAmt.add(c.providedMaterialCostAmt).add(sum);
        c.confirmedUnitCostAmt = ReceiptCostService.unitCost(c.totalCostAmt, c.receiptQty);
        rows.updateReceiptCost(c);
    }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.LANDED_COST_CHARGE_INPUT_INVALID, m); }

    private static BusinessException conflict(String m) { return new BusinessException(ErrorCode.LANDED_COST_CHARGE_STATE_CONFLICT, m); }
}
