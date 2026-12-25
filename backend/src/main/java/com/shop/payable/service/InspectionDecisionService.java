package com.shop.payable.service;

import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payable.domain.InspectionDecision;
import com.shop.payable.mapper.InspectionDecisionMapper;
import com.shop.payable.mapper.PayableMapper;
import com.shop.payable.mapper.PayableRowMapper;
import com.shop.sourcing.mapper.SourcingRowMapper;
import com.shop.sourcing.service.SourcingFiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * 검수한 물건의 대금을 어떻게 할지 정한 기록 (WC-440 A). 납품마다 뒤에만 더하는 목록이고, 앞 판단을 바꿀 때는 뒤집는 항목을 더한다.
 * 살아 있는 "불량이지만 치름"은 담을 수 있는 수량을 늘리고, "합격 간주를 보류"는 줄인다. 재고의 상태와 합격 수량은 바꾸지 않는다.
 * 승인자가 담당자를 지정해 한 번에 넣는다(재고 실사 조정과 같은 방식). 담당자와 승인자는 다른 사람이고 권한은 컨트롤러가 본다.
 */
@Service
public class InspectionDecisionService {

    /**
     * @param kind        DEFECT_PAYMENT 불량 대금 | DEEMED_PASSED 합격 간주 | NOTICE 통지 | REVERSAL 앞 판단을 바꿈
     * @param decision    PAY | HOLD. 앞의 두 종류만
     * @param faultCd     누구 탓인지. 불량 대금만 (업체 반품의 귀책과 같은 값)
     * @param reversedSn  바꾸는 앞 판단의 순번. REVERSAL만
     */
    public record DecisionForm(String kind, Integer qty, String decision, String faultCd, String reason, Integer reversedSn, Long handledByAdminUserId) {}

    private static final Set<String> FAULTS = Set.of("SUPPLIER", "COMPANY_MATERIAL_DEFECT", "COMPANY_MATERIAL_DELAY", "OTHER");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final InspectionDecisionMapper mapper;
    private final PayableMapper payables;
    private final PayableRowMapper rows;
    private final SourcingRowMapper orders;
    private final SourcingFiles files;
    private final PolicyValues policy;
    private final Clock clock;

    public InspectionDecisionService(InspectionDecisionMapper mapper, PayableMapper payables, PayableRowMapper rows, SourcingRowMapper orders, SourcingFiles files, PolicyValues policy, Clock clock) {
        this.mapper = mapper;
        this.payables = payables;
        this.rows = rows;
        this.orders = orders;
        this.files = files;
        this.policy = policy;
        this.clock = clock;
    }

    /** @return 더한 항목의 순번 */
    @Transactional
    public int record(long approverId, long deliveryReceiptId, DecisionForm f, byte[] evidencePdf) {
        if (f == null || f.kind() == null || !Set.of("DEFECT_PAYMENT", "DEEMED_PASSED", "NOTICE", "REVERSAL").contains(f.kind())) throw invalid("판단의 종류를 골라 주세요.");
        if (f.handledByAdminUserId() == null) throw invalid("담당자를 골라 주세요.");
        if (f.handledByAdminUserId() == approverId) throw new BusinessException(ErrorCode.SUPPLIER_PAYMENT_SELF_APPROVAL, "담당자는 승인할 수 없습니다.");
        boolean defect = "DEFECT_PAYMENT".equals(f.kind()), deemed = "DEEMED_PASSED".equals(f.kind()), reversal = "REVERSAL".equals(f.kind());
        if ((defect || deemed) != Set.of("PAY", "HOLD").contains(Objects.toString(f.decision(), ""))) throw invalid(defect || deemed ? "치를지 보류할지 골라 주세요." : "이 종류에는 지급 판단을 적지 않습니다.");
        if (defect != (f.faultCd() != null && FAULTS.contains(f.faultCd()))) throw invalid(defect ? "누구 탓인지 골라 주세요." : "귀책은 불량 대금에만 적습니다.");
        if (reversal != (f.reversedSn() != null)) throw invalid("바꾸는 판단의 순번은 판단을 바꿀 때만 적습니다.");
        if (reversal == (f.qty() != null)) throw invalid(reversal ? "판단을 바꿀 때의 수량은 앞 판단의 것입니다. 적지 않습니다." : "수량을 적어 주세요.");
        String why = f.reason() == null ? "" : f.reason().strip();
        if (why.isEmpty() || why.length() > 334) throw invalid("까닭은 1~334자입니다.");

        // 발주 → 납품 → 입고 예정 → 매입 원장. 지급에 담는 처리와 원장에서 줄을 선다
        orders.lockPurchaseOrders(List.of(num(delivery(deliveryReceiptId), "PURCHASE_ORDER_ID")));
        mapper.lockDelivery(deliveryReceiptId);
        Map<String, Object> d = delivery(deliveryReceiptId);
        mapper.sharePlan(num(d, "INBOUND_PLAN_ID"));
        List<Long> ids = mapper.findLedgerIds(num(d, "RECEIPT_ID"), num(d, "INBOUND_PLAN_ID"));
        if (!ids.isEmpty()) rows.lockPurchaseLedgers(ids);
        ArrayNode all = entries(d);

        String kind = f.kind(), decision = f.decision(), fault = f.faultCd();
        long qty;
        ObjectNode e = JSON.createObjectNode();
        int sn = all.size() + 1;
        e.put("sn", sn);
        e.put("kind", kind);
        if (reversal) {
            JsonNode o = f.reversedSn() >= 1 && f.reversedSn() <= all.size() ? all.get(f.reversedSn() - 1) : null;
            if (o == null || "REVERSAL".equals(o.get("kind").asString())) throw invalid("바꿀 수 있는 판단이 아닙니다.");
            if (reversed(all).contains(f.reversedSn())) throw conflict("이미 바꾼 판단입니다.", Map.of());
            e.put("reversedSn", f.reversedSn());
            e.put("reversedKind", o.get("kind").asString());
            decision = o.get("decision") == null ? null : o.get("decision").asString();
            fault = o.get("faultCd") == null ? null : o.get("faultCd").asString();
            qty = o.get("qty").asLong();
        } else {
            qty = f.qty();
            long max = limit(d, all, kind);
            if (qty < 1 || qty > max) throw conflict("판단할 수 있는 수량은 " + max + "장입니다.", Map.of("availableQty", max));
        }
        e.put("qty", qty);
        if (decision != null) e.put("decision", decision);
        if (fault != null) e.put("faultCd", fault);
        e.put("reason", why);
        SourcingFiles.Stored file = files.putPdf("inspection-decision", evidencePdf);
        e.put("evidencePath", file.path());
        e.put("evidenceSha256", HexFormat.of().formatHex(file.sha256()));
        e.put("handledByAdminUserId", f.handledByAdminUserId());
        e.put("approvedByAdminUserId", approverId);
        e.put("decidedAt", LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS).toString());

        Map<Object, DeliveryQty> before = quantities(ids);
        InspectionDecision u = new InspectionDecision();
        u.deliveryReceiptId = deliveryReceiptId;
        u.entryJson = JSON.writeValueAsString(e);
        if (mapper.append(u) != 1) throw new IllegalStateException("납품이 없음: " + deliveryReceiptId);
        quantities(ids).forEach((k, q) -> {   // 이미 지급에 담긴 물건의 근거를 없애지 못한다
            if (q.payable() < q.inPayment() && q.payable() < before.get(k).payable())
                throw conflict("이미 지급에 담긴 수량(" + q.inPayment() + "장)보다 담을 수 있는 수량이 적어집니다. 그 지급을 먼저 취소하거나 고치세요.", Map.of("inPaymentQty", q.inPayment()));
        });
        return sn;
    }

    /** 이 납품의 판단 목록과 종류마다 더 정할 수 있는 수량. 목록의 reversed가 참이면 뒤에서 바꾼 판단이다 */
    @Transactional(readOnly = true)
    public Map<String, Object> list(long deliveryReceiptId) {
        Map<String, Object> d = delivery(deliveryReceiptId), out = new LinkedHashMap<>();
        ArrayNode all = entries(d);
        Set<Integer> gone = reversed(all);
        TreeSet<Long> admins = new TreeSet<>();
        for (JsonNode e : all) for (String k : List.of("handledByAdminUserId", "approvedByAdminUserId")) admins.add(e.get(k).asLong());
        Map<Long, Object> names = new HashMap<>();
        if (!admins.isEmpty()) for (Map<String, Object> m : mapper.findAdminNames(admins)) names.put(num(m, "ADMIN_USER_ID"), m.get("ADMIN_NM"));
        List<Map<String, Object>> items = new ArrayList<>();
        for (JsonNode e : all) {
            Map<String, Object> m = new LinkedHashMap<>();
            for (String k : List.of("sn", "kind", "qty", "decision", "faultCd", "reason", "reversedSn", "reversedKind", "decidedAt")) m.put(k, e.get(k) == null ? null : e.get(k).isNumber() ? e.get(k).asLong() : e.get(k).asString());
            m.put("handledByAdminNm", names.get(e.get("handledByAdminUserId").asLong()));
            m.put("approvedByAdminNm", names.get(e.get("approvedByAdminUserId").asLong()));
            m.put("reversed", gone.contains(e.get("sn").asInt()));
            items.add(m);
        }
        out.put("deliveryReceiptId", deliveryReceiptId);
        out.put("receiptNo", d.get("RECEIPT_NO"));
        out.put("available", Map.of("DEFECT_PAYMENT", limit(d, all, "DEFECT_PAYMENT"), "DEEMED_PASSED", limit(d, all, "DEEMED_PASSED"), "NOTICE", limit(d, all, "NOTICE")));
        out.put("decisions", items);
        return out;
    }

    /** 판단의 증빙 PDF. 열 때마다 지문을 비교한다 */
    @Transactional(readOnly = true)
    public byte[] evidence(long deliveryReceiptId, int sn) {
        ArrayNode all = entries(delivery(deliveryReceiptId));
        if (sn < 1 || sn > all.size()) throw invalid("없는 판단입니다.");
        return SupplierRefundService.checked(files.read(all.get(sn - 1).get("evidencePath").asString()), all.get(sn - 1).get("evidenceSha256").asString());
    }

    // ---------------------------------------------------------------- 도우미

    /** 불량 대금: 불량 - 업체 반품에 쓴 수량 - 이미 정한 수량. 합격 간주: 받고 검수하지 않은 수량 - 이미 정한 수량. 통지: 받은 수량 */
    private static long limit(Map<String, Object> d, ArrayNode all, String kind) {
        Set<Integer> gone = reversed(all);
        long live = 0;
        for (JsonNode e : all) if (kind.equals(e.get("kind").asString()) && !gone.contains(e.get("sn").asInt())) live += e.get("qty").asLong();
        return Math.max(0, switch (kind) {
            case "DEFECT_PAYMENT" -> num(d, "DEFECTIVE_QTY") - num(d, "RETURNED_QTY") - live;
            case "DEEMED_PASSED" -> num(d, "RECEIVED_QTY") - num(d, "INSPECTED_QTY") - live;
            default -> num(d, "RECEIVED_QTY");
        });
    }

    private Map<Object, DeliveryQty> quantities(List<Long> ids) {
        Map<Object, DeliveryQty> q = new HashMap<>();
        LocalDate today = LocalDate.now(clock);
        int days = policy.number(PolicyKey.SOURCING_INSPECTION_NOTICE_DUE_DAYS);
        if (!ids.isEmpty()) for (Map<String, Object> m : payables.deliveriesOf(ids)) q.put(m.get("DELIVERY_KEY"), DeliveryQty.of(m, today, days));
        return q;
    }

    private static Set<Integer> reversed(ArrayNode all) {
        Set<Integer> s = new TreeSet<>();
        for (JsonNode e : all) if (e.get("reversedSn") != null) s.add(e.get("reversedSn").asInt());
        return s;
    }

    private Map<String, Object> delivery(long id) {
        Map<String, Object> d = mapper.findDelivery(id);
        if (d == null) throw invalid("납품 기록을 찾을 수 없습니다.");
        return d;
    }

    private static ArrayNode entries(Map<String, Object> d) {
        Object j = d.get("INSPECTION_DECISION_JSON");
        return j == null ? JSON.createArrayNode() : (ArrayNode) JSON.readTree(j.toString());
    }

    private static long num(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.SUPPLIER_PAYMENT_INPUT_INVALID, m); }

    private static BusinessException conflict(String m, Map<String, Object> p) { return new BusinessException(ErrorCode.INSPECTION_DECISION_CONFLICT, m, p); }
}
