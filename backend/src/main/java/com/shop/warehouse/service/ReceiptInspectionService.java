package com.shop.warehouse.service;

import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.ProductionPlanRow;
import com.shop.inventory.service.ProductionInboundService;
import com.shop.inventory.service.ProductionInboundService.Inspected;
import com.shop.sourcing.service.SourcingFiles;
import com.shop.sourcing.service.SourcingPolicy;
import com.shop.warehouse.domain.DeliveryReceiptRow;
import com.shop.warehouse.domain.ReceiptInspectionLineRow;
import com.shop.warehouse.domain.ReceiptInspectionRow;
import com.shop.warehouse.domain.ReceiptLineRow;
import com.shop.warehouse.domain.ReceiptRow;
import com.shop.warehouse.domain.StockLotRow;
import com.shop.warehouse.mapper.ReceiptMapper;
import com.shop.warehouse.mapper.ReceiptRowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static com.shop.warehouse.service.ReceiptService.conflict;
import static com.shop.warehouse.service.ReceiptService.invalid;
import static com.shop.warehouse.service.ReceiptService.num;

/**
 * 생산 입고의 검수 (창고 WC-131 A, WC-151 A~WC-157 A, 생산·소싱 WC-261 A). 지금은 전수 검수만이고 "보류"는 없다: 판단이 서지 않으면 완료하지 않고 검수 대기로 둔다.
 * <ul>
 *   <li>검수는 처음 입고에 붙는다. 한 입고를 여러 검수로 나눌 수 있고, 완료 때 입고 작업을 먼저 잠그고 남은 검수 대기를 다시 세어 두 검수가 같은 물건을 두 번 옮기지 못한다.</li>
 *   <li>완료하면 원장 "입고 검수"가 검수 대기를 정상과 불량으로 옮긴다. 정상은 그때부터 팔린다.</li>
 *   <li>로트는 입고 예정 × 라벨의 제조연월마다 하나. 불량이 있으면 사진이 한 장 이상 있어야 완료된다.</li>
 * </ul>
 */
@Service
public class ReceiptInspectionService {

    static final Set<String> DEFECTS = Set.of("STAIN", "DAMAGE", "SEWING", "FABRIC", "PRINT", "HARDWARE", "OTHER");
    static final int PHOTO_MAX = 20;

    /** 예정과 제조연월(yyyyMM, 라벨에 없으면 null)마다 한 줄 */
    public record Checked(long inboundPlanId, String manufacturedYm, int normalQty, int defectiveQty, Map<String, Integer> defectReasons, Integer labelScannedQty, Integer labelFailedQty) {
        /** 라벨을 찍어 보지 않은 줄은 비워 보내도 된다 */
        public Checked {
            if (labelScannedQty == null) labelScannedQty = 0;
            if (labelFailedQty == null) labelFailedQty = 0;
        }
    }

    public record Corrected(long receiptInspectionLineId, int normalQty, int defectiveQty, Map<String, Integer> defectReasons) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final ReceiptMapper mapper;
    private final ReceiptRowMapper rows;
    private final ReceiptService receipts;
    private final ProductionInboundService inbound;
    private final SourcingPolicy policy;
    private final SourcingFiles files;
    private final StatusHistory statusHistory;
    private final NamedLock names;
    private final Clock clock;

    public ReceiptInspectionService(ReceiptMapper mapper, ReceiptRowMapper rows, ReceiptService receipts, ProductionInboundService inbound, SourcingPolicy policy, SourcingFiles files,
                                    StatusHistory statusHistory, NamedLock names, Clock clock) {
        this.mapper = mapper;
        this.rows = rows;
        this.receipts = receipts;
        this.inbound = inbound;
        this.policy = policy;
        this.files = files;
        this.statusHistory = statusHistory;
        this.names = names;
        this.clock = clock;
    }

    @Transactional
    public String register(String receiptNo, LocalDateTime targetAt, Long responsibleAdminUserId) {
        ReceiptRow r = rows.lockReceipts(List.of(receipts.id(receiptNo))).getFirst();
        if (r.originalReceiptId != null) throw conflict("검수는 처음 입고에서 시작합니다.");
        if (!"COMPLETED".equals(r.workStatusCd)) throw conflict("입고를 완료한 뒤에 검수할 수 있습니다.");
        if (receipts.remaining(r.receiptId).values().stream().noneMatch(q -> q > 0)) throw conflict("검수를 기다리는 물건이 없습니다.");
        receipts.requireAdmin(responsibleAdminUserId);
        LocalDateTime now = now();
        boolean subcontract = rows.lockDeliveryReceipts(mapper.findDeliveryReceiptIds(r.receiptId)).stream().anyMatch(d -> "Y".equals(d.subcontractActAppliedYn));
        LocalDateTime limit = r.arrivedAt.plusDays(policy.inspectionNoticeDueDays());
        if (subcontract && targetAt != null && targetAt.isAfter(limit)) throw invalid("하도급법이 적용되는 발주라 검수 목표는 통지 기한 " + limit + "보다 늦을 수 없습니다.");
        ReceiptInspectionRow i = work(r.receiptId, now);
        i.targetAt = targetAt != null ? targetAt : subcontract ? limit : null;
        i.responsibleAdminUserId = responsibleAdminUserId;
        i.responsibleAssignedAt = responsibleAdminUserId == null ? null : now;
        rows.insertReceiptInspection(i);
        statusHistory.record("SCM_RECEIPT_INSPECTION", i.receiptInspectionId, "WORK_STATUS_CD", null, "WAITING", "검수 등록", now);
        return i.inspectionNo;
    }

    /** 검수 결과 임시 저장. 보낸 줄로 바꾸고, 같은 예정과 제조연월의 사진은 남긴다. 재고는 아직 움직이지 않는다 */
    @Transactional
    public void save(String inspectionNo, long rowVer, List<Checked> lines) {
        ReceiptInspectionRow i = lockOpen(inspectionNo, rowVer);
        if (lines == null || lines.isEmpty() || lines.size() > 500) throw invalid("검수한 줄을 1~500개 넣어 주세요.");
        ReceiptRow r = rows.lockReceipts(List.of(i.receiptId)).getFirst();
        LocalDateTime now = now();
        Map<String, ReceiptInspectionLineRow> was = new HashMap<>();
        for (ReceiptInspectionLineRow l : lines(i.receiptInspectionId)) was.put(l.receiptLineId + ":" + l.stockLotId, l);
        Set<String> kept = new HashSet<>();
        for (Checked c : lines) {
            ReceiptService.qty(c.normalQty());
            ReceiptService.qty(c.defectiveQty());
            Long lineId = mapper.findLiveLineId(r.receiptId, c.inboundPlanId());
            if (lineId == null) throw invalid("이 입고에서 받은 것이 없는 예정입니다: " + c.inboundPlanId());
            if (c.manufacturedYm() != null && (!c.manufacturedYm().matches("20[0-9]{2}(0[1-9]|1[0-2])") || c.manufacturedYm().compareTo(String.format("%tY%<tm", now)) > 0))
                throw invalid("제조연월은 이번 달까지의 연도 4자리와 월 2자리입니다: " + c.manufacturedYm());
            if (c.normalQty() + c.defectiveQty() == 0) throw invalid("정상과 불량이 모두 0인 줄은 빼 주세요.");
            if (c.labelFailedQty() < 0 || c.labelFailedQty() > c.labelScannedQty() || c.labelFailedQty() > c.defectiveQty())
                throw invalid("잘못 붙은 라벨은 고쳐서 다시 찍거나 불량으로 두어야 합니다.");
            ReceiptLineRow rl = rows.lockReceiptLines(List.of(lineId)).getFirst();
            long lotId = lot(rl.skuId, c.inboundPlanId(), c.manufacturedYm(), r.arrivedAt, now);
            String key = lineId + ":" + lotId;
            if (!kept.add(key)) throw invalid("같은 상품과 제조연월이 두 줄에 있습니다.");
            ReceiptInspectionLineRow l = was.getOrDefault(key, new ReceiptInspectionLineRow());
            l.receiptInspectionId = i.receiptInspectionId;
            l.receiptLineId = lineId;
            l.stockLotId = lotId;
            fill(l, c.normalQty(), c.defectiveQty(), c.defectReasons());
            l.labelScannedQty = c.labelScannedQty();
            l.labelFailedQty = c.labelFailedQty();
            l.labelScannedAt = c.labelScannedQty() > 0 ? now : null;
            if (l.receiptInspectionLineId == null) rows.insertReceiptInspectionLine(l);
            else rows.updateReceiptInspectionLine(l);
        }
        was.forEach((k, l) -> { if (!kept.contains(k)) mapper.deleteInspectionLine(l.receiptInspectionLineId); });
        requireRemaining(i);
        if ("WAITING".equals(i.workStatusCd)) {
            i.startedAt = now;
            transition(i, "IN_PROGRESS", "검수 시작", now);
        } else rows.updateReceiptInspection(i);
    }

    /** 불량 사진 (WC-156 A). 완료한 뒤에도 증거를 더할 수 있고 지우지는 못한다 */
    @Transactional
    public int addPhoto(long adminUserId, String inspectionNo, long lineId, String defectReasonCd, byte[] photo) {
        ReceiptInspectionRow i = rows.lockReceiptInspections(List.of(id(inspectionNo))).getFirst();
        if ("CANCELED".equals(i.workStatusCd)) throw conflict("취소한 검수입니다.");
        List<ReceiptInspectionLineRow> l = rows.lockReceiptInspectionLines(List.of(lineId));
        if (l.isEmpty() || !l.getFirst().receiptInspectionId.equals(i.receiptInspectionId) || l.getFirst().defectiveQty < 1) throw invalid("이 검수에서 불량이 있는 줄에만 사진을 올립니다.");
        if (defectReasonCd != null && !DEFECTS.contains(defectReasonCd)) throw invalid("불량 사유 값이 아닙니다: " + defectReasonCd);
        ReceiptInspectionLineRow row = l.getFirst();
        ArrayNode a = row.defectPhotoJson == null ? JSON.createArrayNode() : (ArrayNode) JSON.readTree(row.defectPhotoJson);
        if (a.size() >= PHOTO_MAX) throw invalid("사진은 줄마다 " + PHOTO_MAX + "장까지입니다.");
        SourcingFiles.Stored s = files.putPhoto("inspections/" + inspectionNo, photo);
        ObjectNode n = JSON.createObjectNode();
        n.put("path", s.path()).put("size", photo.length).put("sha256", HexFormat.of().formatHex(s.sha256())).put("uploadedAt", now().toString()).put("uploadedBy", adminUserId);
        if (defectReasonCd != null) n.put("defectReasonCd", defectReasonCd);
        a.add(n);
        row.defectPhotoJson = a.toString();
        rows.updateReceiptInspectionLine(row);
        return a.size();
    }

    /** n번째(1부터) 사진의 경로 */
    @Transactional
    public String photoPath(String inspectionNo, long lineId, int n) {
        List<ReceiptInspectionLineRow> l = rows.lockReceiptInspectionLines(List.of(lineId));
        ArrayNode a = l.isEmpty() || l.getFirst().receiptInspectionId != id(inspectionNo) || l.getFirst().defectPhotoJson == null ? JSON.createArrayNode() : (ArrayNode) JSON.readTree(l.getFirst().defectPhotoJson);
        if (n < 1 || n > a.size()) throw ReceiptService.notFound("사진이 없습니다.");
        return a.get(n - 1).get("path").asString();
    }

    /** 검수 완료. 이미 완료했으면 아무것도 하지 않고 false */
    @Transactional
    public boolean complete(String inspectionNo, long rowVer) {
        long id = id(inspectionNo);
        rows.lockReceipts(List.of(((Number) mapper.findInspection(id).get("RECEIPT_ID")).longValue()));   // 입고 작업 → 검수 순서로 잠근다
        ReceiptInspectionRow i = rows.lockReceiptInspections(List.of(id)).getFirst();
        if ("COMPLETED".equals(i.workStatusCd)) return false;
        requireVer(i, rowVer);
        if (!"IN_PROGRESS".equals(i.workStatusCd)) throw conflict("검수 결과를 저장한 뒤 완료할 수 있습니다.");
        List<ReceiptInspectionLineRow> lines = lines(id);
        requireRemaining(i);
        for (ReceiptInspectionLineRow l : lines)
            if (l.defectiveQty > 0 && l.defectPhotoJson == null) throw conflict("불량이 있는 줄에는 사진이 한 장 이상 필요합니다.");
        LocalDateTime now = now();
        Map<Long, Long> planOf = planOfLines(lines);
        inbound.inspect(id, lines.stream().map(l -> new Inspected(planOf.get(l.receiptLineId), l.normalQty, l.defectiveQty)).toList(), now);
        i.completedAt = now;
        transition(i, "COMPLETED", "검수 완료", now);
        receipts.inspectionChanged(i.receiptId, now);
        return true;
    }

    @Transactional
    public void cancel(String inspectionNo, long rowVer, String reason) {
        ReceiptInspectionRow i = lockOpen(inspectionNo, rowVer);
        LocalDateTime now = now();
        i.canceledAt = now;
        i.cancelReasonCn = ReceiptService.text(reason, "취소 까닭");
        transition(i, "CANCELED", i.cancelReasonCn, now);
    }

    /** 완료한 검수를 바로잡는다. 이미 주문에 잡힌 정상 수량 아래로는 줄이지 못한다 (재고가 막는다) */
    @Transactional
    public String correct(String inspectionNo, String reason, List<Corrected> changes) {
        long id = id(inspectionNo);
        String why = ReceiptService.text(reason, "정정 까닭");
        long receiptId = ((Number) mapper.findInspection(id).get("RECEIPT_ID")).longValue();
        rows.lockReceipts(List.of(receiptId));
        ReceiptInspectionRow root = rows.lockReceiptInspections(List.of(id)).getFirst();
        if (root.originalReceiptInspectionId != null) throw conflict("정정은 처음 검수에서 합니다.");
        if (!"COMPLETED".equals(root.workStatusCd)) throw conflict("완료한 검수만 정정할 수 있습니다.");
        if (changes == null || changes.isEmpty()) throw invalid("고칠 줄이 없습니다.");
        if (rows.lockDeliveryReceipts(mapper.findDeliveryReceiptIds(receiptId)).stream().anyMatch(d -> d.inspectionNotifiedAt != null))
            throw conflict("협력사에 검사 결과를 이미 알려 정정할 수 없습니다. 덜 받은 것은 실사 조정과 차감, 더 받은 것은 새 입고, 검수 잘못은 불량 전환이나 해제로 처리하세요.");
        LocalDateTime now = now();
        ReceiptInspectionRow n = work(receiptId, now);
        n.originalReceiptInspectionId = id;
        n.workStatusCd = "COMPLETED";
        n.startedAt = now;
        n.completedAt = now;
        rows.insertReceiptInspection(n);

        TreeMap<Long, Corrected> byLine = new TreeMap<>();
        for (Corrected c : changes) if (byLine.put(c.receiptInspectionLineId(), c) != null) throw invalid("같은 줄이 두 번 있습니다.");
        TreeMap<Long, int[]> total = new TreeMap<>();   // 예정마다 이 검수 묶음의 새 정상·불량
        TreeMap<Long, Long> live = new TreeMap<>();     // 고칠 줄 → 예정
        Set<Long> touched = new HashSet<>();
        for (Map<String, Object> m : mapper.findLiveInspectionLines(id)) {
            long lineId = num(m, "RECEIPT_INSPECTION_LINE_ID"), planId = num(m, "INBOUND_PLAN_ID");
            Corrected c = byLine.get(lineId);
            int[] t = total.computeIfAbsent(planId, k -> new int[2]);
            t[0] += c == null ? (int) num(m, "NORMAL_QTY") : c.normalQty();
            t[1] += c == null ? (int) num(m, "DEFECTIVE_QTY") : c.defectiveQty();
            if (c != null) {
                live.put(lineId, planId);
                touched.add(planId);
            }
        }
        if (live.size() != byLine.size()) throw conflict("이 검수의 줄이 아니거나 이미 정정한 줄입니다.");
        Map<Long, Long> before = new HashMap<>();
        for (Long planId : touched) before.put(planId, mapper.findLastInspectionId(id, planId));
        for (ReceiptInspectionLineRow was : rows.lockReceiptInspectionLines(live.keySet())) {
            Corrected c = byLine.get(was.receiptInspectionLineId);
            ReceiptService.qty(c.normalQty());
            ReceiptService.qty(c.defectiveQty());
            ReceiptInspectionLineRow back = copy(was, n.receiptInspectionId);
            back.inspectedQty = -was.inspectedQty;
            back.normalQty = -was.normalQty;
            back.defectiveQty = -was.defectiveQty;
            back.holdQty = 0;
            back.reversedReceiptInspectionLineId = was.receiptInspectionLineId;
            rows.insertReceiptInspectionLine(back);
            if (c.normalQty() + c.defectiveQty() == 0) continue;
            ReceiptInspectionLineRow right = copy(was, n.receiptInspectionId);
            fill(right, c.normalQty(), c.defectiveQty(), c.defectReasons());
            right.defectPhotoJson = was.defectPhotoJson;
            rows.insertReceiptInspectionLine(right);
        }
        for (ProductionPlanRow p : inbound.lockPlans(touched)) {
            int[] t = total.get(p.inboundPlanId);
            inbound.correctInspected(p, before.get(p.inboundPlanId), n.receiptInspectionId, t[0], t[1], why, now);
        }
        for (Map.Entry<Long, Integer> e : receipts.remaining(receiptId).entrySet()) if (e.getValue() < 0) throw conflict("받은 수량보다 많이 검수할 수 없습니다.");
        statusHistory.record("SCM_RECEIPT_INSPECTION", n.receiptInspectionId, "WORK_STATUS_CD", null, "COMPLETED", why, now);
        receipts.inspectionChanged(receiptId, now);
        return n.inspectionNo;
    }

    /** 검사 결과를 협력사에 서면으로 알림 (하도급법 9조 2항, WC-261 A). 모두 검수한 뒤 한 번 */
    @Transactional
    public void notifyResult(String receiptNo, LocalDateTime notifiedAt, byte[] noticePdf) {
        ReceiptRow r = rows.lockReceipts(List.of(receipts.id(receiptNo))).getFirst();
        if (r.originalReceiptId != null) throw conflict("검사 결과는 처음 입고에서 적습니다.");
        List<DeliveryReceiptRow> ds = rows.lockDeliveryReceipts(mapper.findDeliveryReceiptIds(r.receiptId)).stream().filter(d -> d.receivedQty > 0).toList();
        if (ds.isEmpty()) throw conflict("받은 물건이 없는 입고입니다.");
        if (ds.stream().anyMatch(d -> d.inspectionNotifiedAt != null)) throw conflict("이미 알린 입고입니다.");
        if (receipts.remaining(r.receiptId).values().stream().anyMatch(q -> q != 0)) throw conflict("검수가 끝나지 않은 물건이 있습니다.");
        List<String> noPhoto = mapper.findDefectsWithoutPhoto(r.receiptId);   // 정정으로 새로 생긴 불량은 정정 뒤에 사진을 올린다
        if (!noPhoto.isEmpty()) throw conflict("사진이 없는 불량이 있습니다. 검수 " + String.join(", ", noPhoto) + "에 사진을 올린 뒤 알려 주세요.");
        LocalDateTime now = now(), last = null;
        for (Map<String, Object> i : mapper.findInspections(r.receiptId)) {
            LocalDateTime c = "COMPLETED".equals(i.get("WORK_STATUS_CD")) ? time(i.get("COMPLETED_AT")) : null;
            if (c != null && (last == null || c.isAfter(last))) last = c;
        }
        if (notifiedAt == null || notifiedAt.isAfter(now) || notifiedAt.isBefore(last)) throw invalid("통지 일시는 검수를 마친 뒤부터 지금까지여야 합니다.");
        SourcingFiles.Stored f = files.putPdf("receipts/" + receiptNo, noticePdf);
        Map<Long, Map<String, Object>> p = new HashMap<>();
        for (Map<String, Object> m : mapper.findProgress(r.receiptId)) p.put(num(m, "INBOUND_PLAN_ID"), m);
        for (DeliveryReceiptRow d : ds) {
            Map<String, Object> m = p.get(d.inboundPlanId);
            d.inspectionPassedQty = (int) num(m, "NORMAL_QTY");
            d.inspectionFailedQty = (int) num(m, "DEFECTIVE_QTY");
            d.inspectionResultCd = d.inspectionFailedQty == 0 ? "PASSED" : d.inspectionPassedQty == 0 ? "FAILED" : "PARTIAL_FAILED";
            d.inspectionCompletedDt = last.toLocalDate();
            d.inspectionNotifiedAt = notifiedAt;
            d.inspectionNoticeFileUrl = f.path();
            rows.updateDeliveryReceipt(d);
        }
    }

    // ---------------------------------------------------------------- 도우미

    private void requireRemaining(ReceiptInspectionRow i) {
        TreeMap<Long, Integer> left = receipts.remaining(i.receiptId);
        List<ReceiptInspectionLineRow> lines = lines(i.receiptInspectionId);
        Map<Long, Long> planOf = planOfLines(lines);
        for (ReceiptInspectionLineRow l : lines) left.merge(planOf.get(l.receiptLineId), -l.inspectedQty, Integer::sum);
        if (left.values().stream().anyMatch(q -> q < 0))
            throw new BusinessException(ErrorCode.RECEIPT_QTY_EXCEEDED, "정상과 불량의 합이 검수를 기다리는 수량보다 많습니다. 다른 검수가 먼저 끝났는지 확인해 주세요.");
    }

    private Map<Long, Long> planOfLines(List<ReceiptInspectionLineRow> lines) {
        Map<Long, Long> m = new HashMap<>();
        if (!lines.isEmpty()) for (ReceiptLineRow l : rows.lockReceiptLines(lines.stream().map(x -> x.receiptLineId).distinct().sorted().toList())) m.put(l.receiptLineId, l.inboundPlanId);
        return m;
    }

    private List<ReceiptInspectionLineRow> lines(long inspectionId) {
        List<Long> ids = mapper.findInspectionLineIds(inspectionId);
        return ids.isEmpty() ? new ArrayList<>() : rows.lockReceiptInspectionLines(ids);
    }

    private long lot(long skuId, long planId, String ym, LocalDateTime arrivedAt, LocalDateTime now) {
        Long id = mapper.findLotId(planId, ym);
        if (id != null) return id;
        String prefix = "LT" + now.format(ReceiptService.YMD) + "-";
        names.lock(List.of("STOCK_LOT_NO:" + prefix));
        id = mapper.findLotId(planId, ym);
        if (id != null) return id;
        StockLotRow t = new StockLotRow();
        t.stockLotNo = ReceiptService.next(prefix, mapper.maxLotNo(prefix));
        t.skuId = skuId;
        t.unknownLotYn = "N";
        t.inboundPlanId = planId;
        t.manufacturedYm = ym;
        t.firstReceivedAt = arrivedAt;
        t.shipmentStopYn = "N";
        rows.insertStockLot(t);
        return t.stockLotId;
    }

    private static void fill(ReceiptInspectionLineRow l, int normal, int defective, Map<String, Integer> reasons) {
        Map<String, Integer> d = reasons == null ? Map.of() : reasons;
        if (!DEFECTS.containsAll(d.keySet()) || d.values().stream().anyMatch(q -> q == null || q < 1) || d.values().stream().mapToLong(Integer::longValue).sum() != defective)
            throw invalid("불량 사유마다의 수량을 더한 값이 불량 " + defective + "개와 같아야 합니다.");
        l.inspectedQty = normal + defective;
        l.normalQty = normal;
        l.defectiveQty = defective;
        l.holdQty = 0;
        l.openedQty = l.inspectedQty;   // 전수
        l.defectReasonJson = d.isEmpty() ? null : JSON.writeValueAsString(new TreeMap<>(d));
        if (defective == 0) l.defectPhotoJson = null;
    }

    private static ReceiptInspectionLineRow copy(ReceiptInspectionLineRow was, long inspectionId) {
        ReceiptInspectionLineRow l = new ReceiptInspectionLineRow();
        l.receiptInspectionId = inspectionId;
        l.receiptLineId = was.receiptLineId;
        l.stockLotId = was.stockLotId;
        l.labelScannedQty = 0;
        l.labelFailedQty = 0;
        return l;
    }

    private ReceiptInspectionRow work(long receiptId, LocalDateTime now) {
        String prefix = "IN" + now.format(ReceiptService.YMD) + "-";
        names.lock(List.of("INSPECTION_NO:" + prefix));
        ReceiptInspectionRow i = new ReceiptInspectionRow();
        i.inspectionNo = ReceiptService.next(prefix, mapper.maxInspectionNo(prefix));
        i.receiptId = receiptId;
        i.workStatusCd = "WAITING";
        i.receiptInspectionMethodCd = "FULL";
        i.workPriorityCd = "NORMAL";
        return i;
    }

    private long id(String inspectionNo) {
        Long id = mapper.findInspectionId(inspectionNo);
        if (id == null) throw ReceiptService.notFound("검수가 없습니다: " + inspectionNo);
        return id;
    }

    /** 입고 작업 → 검수 순서로 잠근다 */
    private ReceiptInspectionRow lockOpen(String inspectionNo, long rowVer) {
        long id = id(inspectionNo);
        rows.lockReceipts(List.of(((Number) mapper.findInspection(id).get("RECEIPT_ID")).longValue()));
        ReceiptInspectionRow i = rows.lockReceiptInspections(List.of(id)).getFirst();
        requireVer(i, rowVer);
        if (!Set.of("WAITING", "IN_PROGRESS").contains(i.workStatusCd)) throw conflict("이미 끝난 검수입니다. 완료한 검수는 정정하세요.");
        return i;
    }

    private static void requireVer(ReceiptInspectionRow i, long rowVer) {
        if (i.rowVer != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다. 다시 열어 주세요.");
    }

    private void transition(ReceiptInspectionRow i, String next, String reason, LocalDateTime now) {
        String before = i.workStatusCd;
        i.workStatusCd = next;
        rows.updateReceiptInspection(i);
        statusHistory.record("SCM_RECEIPT_INSPECTION", i.receiptInspectionId, "WORK_STATUS_CD", before, next, reason, now);
    }

    static LocalDateTime time(Object o) {
        return o == null ? null : o instanceof LocalDateTime t ? t : ((java.sql.Timestamp) o).toLocalDateTime();
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
