package com.shop.warehouse.service;

import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.ProductionPlanRow;
import com.shop.inventory.domain.ReceiptLedgerRow;
import com.shop.inventory.service.ProductionInboundService;
import com.shop.inventory.service.ProductionInboundService.Received;
import com.shop.sourcing.domain.PurchaseOrderRow;
import com.shop.sourcing.service.PurchaseOrderService;
import com.shop.sourcing.service.SourcingFiles;
import com.shop.warehouse.domain.DeliveryReceiptRow;
import com.shop.warehouse.domain.ReceiptLineRow;
import com.shop.warehouse.domain.ReceiptRow;
import com.shop.warehouse.mapper.ReceiptMapper;
import com.shop.warehouse.mapper.ReceiptRowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 생산 입고 작업 (창고 WC-140 B~WC-148 A, WC-435 A). 등록(대기) → 도착(진행 중) → 센 수량 저장 → 완료. 완료가 재고 원장·검수 대기·납품 수령 기록을 한 트랜잭션에서 만든다.
 * <ul>
 *   <li>잠금은 발주 → 입고 작업 → 입고 예정 → 현재고 → 원장. 등록도 발주를 먼저 잠가 발주 취소와 엇갈리지 않는다.</li>
 *   <li>같은 예정을 받는 끝나지 않은 입고가 있으면 409 RECEIPT_ALREADY_OPEN과 그 번호. 이미 완료한 입고를 다시 완료하면 아무것도 하지 않는다.</li>
 *   <li>예정보다 많이 온 물건은 예정만큼만 받고 나머지는 "처리 대기" 줄로 남긴다. 받으려면 발주 변경 "초과분 수락"을 먼저 결재한다.</li>
 *   <li>완료한 입고는 고치지 않는다. 정정 작업이 반대 줄과 맞는 줄을 넣는다. 정정 작업은 모두 처음 작업을 가리킨다.</li>
 * </ul>
 */
@Service
public class ReceiptService {

    public record Counted(long receiptLineId, int countedQty) {}

    /** 발주에 없는 상품. 처리 대기로만 적는다 */
    public record Extra(long skuId, int countedQty) {}

    public record Corrected(long inboundPlanId, int receivedQty) {}

    static final int MAX_QTY = 1_000_000;
    static final DateTimeFormatter YMD = DateTimeFormatter.ofPattern("yyMMdd");

    private final ReceiptMapper mapper;
    private final ReceiptRowMapper rows;
    private final PurchaseOrderService orders;
    private final ProductionInboundService inbound;
    private final SourcingFiles files;
    private final StatusHistory statusHistory;
    private final NamedLock names;
    private final Clock clock;
    private final List<ReceiptOutcomeHandler> outcomes;

    public ReceiptService(ReceiptMapper mapper, ReceiptRowMapper rows, PurchaseOrderService orders, ProductionInboundService inbound, SourcingFiles files,
                          StatusHistory statusHistory, NamedLock names, Clock clock, List<ReceiptOutcomeHandler> outcomes) {
        this.mapper = mapper;
        this.rows = rows;
        this.orders = orders;
        this.inbound = inbound;
        this.files = files;
        this.statusHistory = statusHistory;
        this.names = names;
        this.clock = clock;
        this.outcomes = outcomes;
    }

    // ---------------------------------------------------------------- 등록, 도착, 세기

    @Transactional
    public String register(long warehouseId, Collection<Long> planIds, LocalDate expectedArrivalDt, LocalDateTime targetAt, Long responsibleAdminUserId) {
        TreeSet<Long> ids = planIds == null ? new TreeSet<>() : new TreeSet<>(planIds);
        if (ids.isEmpty() || ids.size() > 200) throw invalid("받을 입고 예정을 1~200개 골라 주세요.");
        List<Map<String, Object>> plans = mapper.findPlans(ids);
        if (plans.size() != ids.size()) throw invalid("생산 입고 예정이 아닌 것이 있습니다.");
        if (plans.stream().map(p -> p.get("SUPPLIER_VENDOR_ID")).distinct().count() > 1) throw invalid("한 입고에는 한 협력사의 물건만 담습니다. 수령증명서를 협력사마다 내기 때문입니다.");
        List<PurchaseOrderRow> locked = orders.lockOrders(new TreeSet<>(plans.stream().map(p -> num(p, "PURCHASE_ORDER_ID")).toList()));
        requireReceivable(locked, plans);
        List<ProductionPlanRow> rowsLocked = inbound.lockPlans(ids);
        for (Map<String, Object> p : plans) if (num(p, "WAREHOUSE_ID") != warehouseId) throw invalid("다른 창고의 입고 예정입니다: " + p.get("SKU_NO"));
        for (ProductionPlanRow p : rowsLocked) if (!p.open()) throw conflict("입고 예정 " + p.inboundPlanId + "이 이미 닫혔습니다.");
        List<String> open = mapper.findOpenReceiptNos(ids);
        if (!open.isEmpty())
            throw new BusinessException(ErrorCode.RECEIPT_ALREADY_OPEN, "이 예정을 받는 끝나지 않은 입고가 있습니다: " + open.getFirst(), Map.of("receiptNo", open.getFirst()));
        LocalDateTime now = now();
        ReceiptRow r = work(warehouseId, now);
        r.expectedArrivalDt = expectedArrivalDt;
        r.targetAt = targetAt;
        assign(r, responsibleAdminUserId, now);
        rows.insertReceipt(r);
        int sn = 0;
        for (ProductionPlanRow p : rowsLocked) {
            ReceiptLineRow l = line(r.receiptId, ++sn, p.skuId, p.inboundPlanId);
            l.plannedQty = p.plannedQty - p.receivedQty;
            rows.insertReceiptLine(l);
        }
        statusHistory.record("SCM_RECEIPT", r.receiptId, "WORK_STATUS_CD", null, "WAITING", "입고 등록", now);
        return r.receiptNo;
    }

    /** 도착. 도착 일시가 수령 일시의 원본이고 하도급 검사 통지 기한이 여기서부터 센다 */
    @Transactional
    public void arrive(String receiptNo, long rowVer, LocalDateTime arrivedAt, Integer boxCnt, String incomingWaybillNo) {
        ReceiptRow r = lock(receiptNo, rowVer);
        if (!"WAITING".equals(r.workStatusCd)) throw conflict("이미 도착을 적은 입고입니다.");
        LocalDateTime now = now();
        if (arrivedAt == null || arrivedAt.isAfter(now)) throw invalid("도착 일시는 지금까지여야 합니다.");
        if (boxCnt != null && (boxCnt < 0 || boxCnt > 10_000)) throw invalid("상자 수는 0~10,000입니다.");
        if (incomingWaybillNo != null && !incomingWaybillNo.matches("[0-9A-Za-z-]{1,30}")) throw invalid("송장번호는 영문, 숫자, - 30자까지입니다.");
        r.arrivedAt = arrivedAt;
        r.arrivedBoxCnt = boxCnt;
        r.incomingWaybillNo = incomingWaybillNo;
        r.startedAt = now;
        transition(r, "IN_PROGRESS", "도착", now);
    }

    /** 센 수량 저장. 예정보다 많은 몫과 발주에 없는 상품은 처리 대기 줄로 (다시 저장하면 그 줄을 새로 만든다) */
    @Transactional
    public void count(String receiptNo, long rowVer, List<Counted> counted, List<Extra> extras) {
        ReceiptRow r = lock(receiptNo, rowVer);
        if (!"IN_PROGRESS".equals(r.workStatusCd)) throw conflict("도착을 적은 뒤, 완료하기 전에만 셀 수 있습니다.");
        mapper.deletePendingLines(r.receiptId);
        TreeMap<Long, ReceiptLineRow> lines = new TreeMap<>();
        for (ReceiptLineRow l : lines(r)) lines.put(l.receiptLineId, l);
        TreeMap<Long, ProductionPlanRow> plans = new TreeMap<>();
        for (ProductionPlanRow p : inbound.lockPlans(lines.values().stream().map(l -> l.inboundPlanId).toList())) plans.put(p.inboundPlanId, p);
        int sn = lines.values().stream().mapToInt(l -> l.receiptLineSn).max().orElse(0);
        Set<Long> seen = new HashSet<>();
        for (Counted c : counted == null ? List.<Counted>of() : counted) {
            ReceiptLineRow l = lines.get(c.receiptLineId());
            if (l == null || !seen.add(c.receiptLineId())) throw invalid("이 입고의 줄이 아니거나 두 번 적었습니다: " + c.receiptLineId());
            qty(c.countedQty());
            ProductionPlanRow p = plans.get(l.inboundPlanId);
            int room = p.open() ? p.plannedQty - p.receivedQty : 0;
            l.countedQty = c.countedQty();
            l.receivedQty = Math.min(c.countedQty(), room);
            rows.updateReceiptLine(l);
            if (l.countedQty > l.receivedQty) pending(r, ++sn, l.skuId, l.inboundPlanId, l.countedQty - l.receivedQty);
        }
        Set<Long> skus = new HashSet<>();
        for (ReceiptLineRow l : lines.values()) skus.add(l.skuId);
        for (Extra x : extras == null ? List.<Extra>of() : extras) {
            if (!skus.add(x.skuId())) throw invalid("이미 있는 상품입니다: " + x.skuId());
            qty(x.countedQty());
            if (x.countedQty() > 0) pending(r, ++sn, x.skuId(), null, x.countedQty());
        }
        rows.updateReceipt(r);
    }

    @Transactional
    public void cancel(String receiptNo, long rowVer, String reason) {
        ReceiptRow r = lock(receiptNo, rowVer);
        if (!Set.of("WAITING", "IN_PROGRESS").contains(r.workStatusCd)) throw conflict("끝나지 않은 입고만 취소할 수 있습니다. 완료한 입고는 정정하세요.");
        LocalDateTime now = now();
        r.canceledAt = now;
        r.cancelReasonCn = text(reason, "취소 까닭");
        transition(r, "CANCELED", r.cancelReasonCn, now);
    }

    // ---------------------------------------------------------------- 완료

    /**
     * 입고 완료. 이미 완료했으면 아무것도 하지 않고 false (끊긴 뒤 다시 눌러도 한 번만).
     *
     * @param certificatePdf 하도급 적용 발주가 하나라도 있으면 필수인 수령증명서 (하도급법 8조 2항)
     */
    @Transactional
    public boolean complete(String receiptNo, long rowVer, LocalDateTime certificateIssuedAt, byte[] certificatePdf) {
        long id = id(receiptNo);
        List<PurchaseOrderRow> pos = orders.lockOrders(mapper.findOrderIds(id));
        ReceiptRow r = rows.lockReceipts(List.of(id)).getFirst();
        if ("COMPLETED".equals(r.workStatusCd)) return false;
        requireVer(r, rowVer);
        if (!"IN_PROGRESS".equals(r.workStatusCd)) throw conflict("도착을 적고 수량을 센 뒤 완료할 수 있습니다.");
        List<ReceiptLineRow> lines = lines(r);
        List<Received> in = lines.stream().filter(l -> "RECEIVE".equals(l.receiptLineHandlingCd) && l.receivedQty > 0).map(l -> new Received(l.inboundPlanId, l.receivedQty)).toList();
        if (in.isEmpty() && lines.stream().noneMatch(l -> "PENDING".equals(l.receiptLineHandlingCd))) throw conflict("센 수량이 없습니다. 온 물건이 없으면 입고를 취소하세요.");
        LocalDateTime now = now();
        TreeMap<Long, Map<String, Object>> plans = new TreeMap<>();
        if (!in.isEmpty()) for (Map<String, Object> p : mapper.findPlans(in.stream().map(Received::inboundPlanId).toList())) plans.put(num(p, "INBOUND_PLAN_ID"), p);
        requireReceivable(pos, plans.values());
        boolean subcontract = plans.values().stream().anyMatch(p -> "Y".equals(p.get("SUBCONTRACT_ACT_APPLIED_YN")));
        if (certificateIssuedAt != null && (certificateIssuedAt.isBefore(r.arrivedAt) || certificateIssuedAt.isAfter(now))) throw invalid("수령증명서 발급 일시는 도착부터 지금까지여야 합니다.");
        if ((certificateIssuedAt == null) != (certificatePdf == null)) throw invalid("수령증명서의 발급 일시와 파일을 함께 넣어 주세요.");
        if (subcontract && certificateIssuedAt == null) throw invalid("하도급법이 적용되는 발주라 수령증명서가 필요합니다.");
        SourcingFiles.Stored cert = certificatePdf == null ? null : files.putPdf("receipts/" + receiptNo, certificatePdf);

        for (ReceiptLedgerRow g : in.isEmpty() ? List.<ReceiptLedgerRow>of() : inbound.receive(id, in, r.arrivedAt, now)) {
            Map<String, Object> p = plans.get(g.inboundPlanId);
            DeliveryReceiptRow d = new DeliveryReceiptRow();
            d.stockLedgerId = g.stockLedgerId;
            d.receiptId = id;
            d.inboundPlanId = g.inboundPlanId;
            d.purchaseOrderLineId = num(p, "PURCHASE_ORDER_LINE_ID");
            d.subcontractActAppliedYn = (String) p.get("SUBCONTRACT_ACT_APPLIED_YN");
            d.receivedAt = r.arrivedAt;
            d.receivedQty = g.inspectionPendingDeltaQty;
            d.receiptCertificateIssuedAt = certificateIssuedAt;
            if (cert != null) {
                d.receiptCertificateFileUrl = cert.path();
                d.receiptCertificateFileHash = cert.sha256();
            }
            rows.insertDeliveryReceipt(d);
        }
        r.completedAt = now;
        transition(r, "COMPLETED", "입고 완료", now);
        requireShipped(plans.keySet());
        for (PurchaseOrderRow o : pos) orders.refreshReceived(o, now);
        if (!in.isEmpty()) {
            List<ReceiptOutcomeHandler.Line> got = lines.stream().filter(l -> "RECEIVE".equals(l.receiptLineHandlingCd) && l.receivedQty > 0).map(l -> outcome(id, l, plans.get(l.inboundPlanId))).toList();
            for (ReceiptOutcomeHandler h : outcomes) h.received(got, r.arrivedAt, now);
        }
        return true;
    }

    // ---------------------------------------------------------------- 처리 대기

    /**
     * 처리 대기 줄을 정한다 (WC-148 A). 돌려보내면 "미입고 반송"으로 끝난다.
     * 받으려면 발주 변경으로 예정이 먼저 늘어 있어야 하고, 도착한 그 물건을 받는 새 입고(진행 중, 수량이 채워진 채)를 만든다. 돌려주는 값은 그 입고 번호, 없으면 null.
     */
    @Transactional
    public String decide(long adminUserId, long lineId, boolean accept) {
        Long receiptId = mapper.findReceiptIdOfLine(lineId);
        if (receiptId == null) throw notFound("입고 줄이 없습니다: " + lineId);
        List<PurchaseOrderRow> pos = orders.lockOrders(mapper.findOrderIds(receiptId));
        ReceiptRow r = rows.lockReceipts(List.of(receiptId)).getFirst();
        ReceiptLineRow l = rows.lockReceiptLines(List.of(lineId)).getFirst();
        if (!"PENDING".equals(l.receiptLineHandlingCd) || l.decidedAt != null) throw conflict("이미 정한 줄이거나 처리 대기가 아닙니다.");
        if (!"COMPLETED".equals(r.workStatusCd)) throw conflict("입고를 완료한 뒤에 정할 수 있습니다.");
        LocalDateTime now = now();
        l.decidedByAdminUserId = adminUserId;
        l.decidedAt = now;
        String newNo = null;
        if (!accept) l.receiptLineHandlingCd = "RETURN_UNRECEIVED";
        else {
            if (l.inboundPlanId == null) throw conflict("발주에 없는 상품은 받을 수 없습니다. 돌려보내거나 새 발주를 내세요.");
            ProductionPlanRow p = inbound.lockPlans(List.of(l.inboundPlanId)).getFirst();
            if (!p.open() || p.plannedQty - p.receivedQty < l.countedQty) throw conflict("예정 수량이 아직 늘지 않았습니다. 발주 변경 \"초과분 수락\"을 먼저 결재해 주세요.");
            List<String> open = mapper.findOpenReceiptNos(List.of(l.inboundPlanId));
            if (!open.isEmpty()) throw new BusinessException(ErrorCode.RECEIPT_ALREADY_OPEN, "이 예정을 받는 끝나지 않은 입고가 있습니다: " + open.getFirst(), Map.of("receiptNo", open.getFirst()));
            ReceiptRow n = work(r.warehouseId, now);
            n.workStatusCd = "IN_PROGRESS";
            n.arrivedAt = r.arrivedAt;
            n.startedAt = now;
            rows.insertReceipt(n);
            ReceiptLineRow x = line(n.receiptId, 1, l.skuId, l.inboundPlanId);
            x.plannedQty = l.countedQty;
            x.countedQty = l.countedQty;
            x.receivedQty = l.countedQty;
            rows.insertReceiptLine(x);
            statusHistory.record("SCM_RECEIPT", n.receiptId, "WORK_STATUS_CD", null, "IN_PROGRESS", r.receiptNo + "의 초과분을 받음", now);
            newNo = n.receiptNo;
        }
        rows.updateReceiptLine(l);
        for (PurchaseOrderRow o : pos) orders.refreshReceived(o, now);
        return newNo;
    }

    // ---------------------------------------------------------------- 정정

    /** 잘못 센 입고를 바로잡는다 (WC-143 A). 정정 작업 하나를 완료 상태로 만들고 그 번호를 돌려준다 */
    @Transactional
    public String correct(String receiptNo, String reason, List<Corrected> lines) {
        long id = id(receiptNo);
        String why = text(reason, "정정 까닭");
        List<PurchaseOrderRow> pos = orders.lockOrders(mapper.findOrderIds(id));
        ReceiptRow root = rows.lockReceipts(List.of(id)).getFirst();
        if (root.originalReceiptId != null) throw conflict("정정은 처음 입고에서 합니다.");
        if (!"COMPLETED".equals(root.workStatusCd)) throw conflict("완료한 입고만 정정할 수 있습니다.");
        if (lines == null || lines.isEmpty()) throw invalid("고칠 줄이 없습니다.");
        TreeMap<Long, Integer> want = new TreeMap<>();
        for (Corrected c : lines) {
            qty(c.receivedQty());
            if (want.put(c.inboundPlanId(), c.receivedQty()) != null) throw invalid("같은 예정이 두 번 있습니다: " + c.inboundPlanId());
        }
        LocalDateTime now = now();
        TreeMap<Long, ReceiptLineRow> live = new TreeMap<>();
        for (Long planId : want.keySet()) {
            Long lineId = mapper.findLiveLineId(id, planId);
            if (lineId == null) throw conflict("이 입고에서 받은 것이 없는 예정입니다: " + planId);
            live.put(planId, rows.lockReceiptLines(List.of(lineId)).getFirst());
        }
        want.entrySet().removeIf(e -> live.get(e.getKey()).receivedQty.equals(e.getValue()));
        if (want.isEmpty()) throw invalid("바꾼 수량이 없습니다.");
        for (DeliveryReceiptRow d : rows.lockDeliveryReceipts(mapper.findDeliveryReceiptIds(id))) {
            Integer q = want.get(d.inboundPlanId);
            if (q == null) continue;
            if (d.inspectionNotifiedAt != null) throw conflict("협력사에 검사 결과를 이미 알려 정정할 수 없습니다. 덜 받은 것은 실사 조정과 차감, 더 받은 것은 새 입고, 검수 잘못은 불량 전환이나 해제로 처리하세요.");
            d.receivedQty = q;
            rows.updateDeliveryReceipt(d);
        }
        ReceiptRow n = work(root.warehouseId, now);
        n.originalReceiptId = id;
        n.arrivedAt = root.arrivedAt;
        n.workStatusCd = "COMPLETED";
        n.startedAt = now;
        n.completedAt = now;
        rows.insertReceipt(n);
        int sn = 0;
        TreeMap<Long, Map<String, Object>> plans = new TreeMap<>();
        for (Map<String, Object> p : mapper.findPlans(want.keySet())) plans.put(num(p, "INBOUND_PLAN_ID"), p);
        TreeMap<Long, ReceiptLineRow> rights = new TreeMap<>();
        for (ProductionPlanRow p : inbound.lockPlans(want.keySet())) {
            ReceiptLineRow was = live.get(p.inboundPlanId);
            int q = want.get(p.inboundPlanId);
            inbound.correctReceived(p, was.receiptId, n.receiptId, q, why, now);
            ReceiptLineRow back = line(n.receiptId, ++sn, was.skuId, p.inboundPlanId);
            back.countedQty = -was.countedQty;
            back.receivedQty = -was.receivedQty;
            back.reversedReceiptLineId = was.receiptLineId;
            rows.insertReceiptLine(back);
            if (q > 0) {
                ReceiptLineRow right = line(n.receiptId, ++sn, was.skuId, p.inboundPlanId);
                right.countedQty = q;
                right.receivedQty = q;
                rows.insertReceiptLine(right);
                rights.put(p.inboundPlanId, right);
            }
        }
        // 예정의 합계만 보면 안 된다: 같은 예정을 나눠 받았을 때 이 입고에서 이미 검수한 수량보다 적어질 수 있다
        for (Map.Entry<Long, Integer> e : remaining(id).entrySet())
            if (e.getValue() < 0 && plans.containsKey(e.getKey())) throw conflict("이 입고에서 이미 검수한 수량보다 적게 고칠 수 없습니다. 검수를 먼저 정정해 주세요: " + plans.get(e.getKey()).get("SKU_NO"));
        statusHistory.record("SCM_RECEIPT", n.receiptId, "WORK_STATUS_CD", null, "COMPLETED", why, now);
        requireShipped(want.keySet());
        for (PurchaseOrderRow o : pos) orders.refreshReceived(o, now);
        for (ReceiptOutcomeHandler h : outcomes) {
            for (Long planId : want.keySet())
                h.corrected(live.get(planId).receiptLineId, rights.containsKey(planId) ? outcome(id, rights.get(planId), plans.get(planId)) : null, why, root.arrivedAt, now);
            h.inspectionChanged(id, remaining(id), now);
        }
        return n.receiptNo;
    }

    // ---------------------------------------------------------------- 검수 서비스도 쓰는 것

    /** 예정마다 아직 검수하지 않은 수량 */
    TreeMap<Long, Integer> remaining(long rootId) {
        TreeMap<Long, Integer> out = new TreeMap<>();
        for (Map<String, Object> m : mapper.findProgress(rootId))
            out.put(num(m, "INBOUND_PLAN_ID"), (int) (num(m, "RECEIVED_QTY") - num(m, "NORMAL_QTY") - num(m, "DEFECTIVE_QTY")));
        return out;
    }

    void inspectionChanged(long rootId, LocalDateTime now) {
        for (ReceiptOutcomeHandler h : outcomes) h.inspectionChanged(rootId, remaining(rootId), now);
    }

    long id(String receiptNo) {
        Long id = mapper.findReceiptId(receiptNo);
        if (id == null) throw notFound("입고가 없습니다: " + receiptNo);
        return id;
    }

    static void requireVer(ReceiptRow r, long rowVer) {
        if (r.rowVer != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다. 다시 열어 주세요.");
    }

    static String next(String prefix, String max) {
        int n = max == null ? 1 : Integer.parseInt(max.substring(prefix.length())) + 1;
        if (n > 9999) throw conflict("오늘 번호를 다 썼습니다.");
        return prefix + String.format("%04d", n);
    }

    void requireAdmin(Long adminUserId) {
        if (adminUserId != null && !mapper.usableAdmin(adminUserId)) throw invalid("사용 중인 관리자를 담당으로 골라 주세요.");
    }

    // ---------------------------------------------------------------- 도우미

    /** 확정한 발주의 물건만 받는다. 대체 납품은 발주가 입고 완료여도 업체 반품을 승인했으면 받는다 */
    private static void requireReceivable(List<PurchaseOrderRow> orders, Collection<Map<String, Object>> plans) {
        for (Map<String, Object> p : plans) {
            String status = orders.stream().filter(o -> o.purchaseOrderId == num(p, "PURCHASE_ORDER_ID")).findFirst().orElseThrow().purchaseOrderStatusCd;
            String vendorReturn = (String) p.get("VENDOR_RETURN_STATUS_CD");
            if (vendorReturn == null ? !"CONFIRMED".equals(status) : !Set.of("CONFIRMED", "RECEIVED").contains(status)) throw conflict("확정한 발주의 물건만 받을 수 있습니다.");
            if (vendorReturn != null && !Set.of("APPROVED", "CARRIED_OUT", "COMPLETED").contains(vendorReturn)) throw conflict("업체 반품을 승인한 뒤에 대체 납품을 받을 수 있습니다.");
        }
    }

    /** FOB·CIF는 출항이 매입의 근거라, 선적에 적힌 수량보다 많이 받으면 근거 없는 물건이 된다 */
    private void requireShipped(Collection<Long> planIds) {
        if (planIds.isEmpty()) return;
        List<String> over = mapper.findOverShipped(planIds);
        if (!over.isEmpty()) throw conflict("선적에 적힌 수량보다 많이 받았습니다. 선적을 먼저 고쳐 주세요: " + String.join(", ", over));
    }

    private static ReceiptOutcomeHandler.Line outcome(long rootId, ReceiptLineRow l, Map<String, Object> p) {
        return new ReceiptOutcomeHandler.Line(rootId, l.receiptLineId, l.inboundPlanId, num(p, "PURCHASE_ORDER_LINE_ID"), num(p, "SUPPLIER_VENDOR_ID"), "Y".equals(p.get("SUBCONTRACT_ACT_APPLIED_YN")),
                (java.math.BigDecimal) p.get("UNIT_PRICE_AMT"), l.receivedQty, p.get("VENDOR_RETURN_STATUS_CD") != null, (String) p.get("CURRENCY_CD"), (String) p.get("INCOTERMS_CD"));
    }

    private ReceiptRow lock(String receiptNo, long rowVer) {
        ReceiptRow r = rows.lockReceipts(List.of(id(receiptNo))).getFirst();
        requireVer(r, rowVer);
        return r;
    }

    private List<ReceiptLineRow> lines(ReceiptRow r) {
        List<Long> ids = mapper.findLineIds(r.receiptId);
        return ids.isEmpty() ? new ArrayList<>() : rows.lockReceiptLines(ids);
    }

    private ReceiptRow work(long warehouseId, LocalDateTime now) {
        String prefix = "RC" + now.format(YMD) + "-";
        names.lock(List.of("RECEIPT_NO:" + prefix));
        ReceiptRow r = new ReceiptRow();
        r.receiptNo = next(prefix, mapper.maxReceiptNo(prefix));
        r.warehouseId = warehouseId;
        r.receiptTypeCd = "PRODUCTION";
        r.workStatusCd = "WAITING";
        r.workPriorityCd = "NORMAL";
        return r;
    }

    private void assign(ReceiptRow r, Long adminUserId, LocalDateTime now) {
        requireAdmin(adminUserId);
        r.responsibleAdminUserId = adminUserId;
        r.responsibleAssignedAt = adminUserId == null ? null : now;
    }

    private static ReceiptLineRow line(long receiptId, int sn, long skuId, Long planId) {
        ReceiptLineRow l = new ReceiptLineRow();
        l.receiptId = receiptId;
        l.receiptLineSn = sn;
        l.receiptLineHandlingCd = "RECEIVE";
        l.skuId = skuId;
        l.inboundPlanId = planId;
        l.countedQty = 0;
        l.receivedQty = 0;
        return l;
    }

    private void pending(ReceiptRow r, int sn, long skuId, Long planId, int qty) {
        ReceiptLineRow l = line(r.receiptId, sn, skuId, planId);
        l.receiptLineHandlingCd = "PENDING";
        l.countedQty = qty;
        rows.insertReceiptLine(l);
    }

    private void transition(ReceiptRow r, String next, String reason, LocalDateTime now) {
        String before = r.workStatusCd;
        r.workStatusCd = next;
        rows.updateReceipt(r);
        statusHistory.record("SCM_RECEIPT", r.receiptId, "WORK_STATUS_CD", before, next, reason, now);
    }

    static long num(Map<String, Object> m, String k) {
        return ((Number) m.get(k)).longValue();
    }

    static void qty(int q) {
        if (q < 0 || q > MAX_QTY) throw invalid("수량은 0~1,000,000입니다: " + q);
    }

    static String text(String v, String what) {
        String s = v == null ? "" : v.strip();
        if (s.isEmpty() || s.length() > 167) throw invalid(what + "은(는) 1~167자입니다.");
        return s;
    }

    static BusinessException invalid(String m) { return new BusinessException(ErrorCode.RECEIPT_INPUT_INVALID, m); }

    static BusinessException conflict(String m) { return new BusinessException(ErrorCode.RECEIPT_STATE_CONFLICT, m); }

    static BusinessException notFound(String m) { return new BusinessException(ErrorCode.RECEIPT_NOT_FOUND, m); }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
