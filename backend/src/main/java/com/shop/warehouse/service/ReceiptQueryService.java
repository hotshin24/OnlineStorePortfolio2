package com.shop.warehouse.service;

import com.shop.common.web.CamelRows;
import com.shop.sourcing.service.SourcingPolicy;
import com.shop.sourcing.service.SourcingQueryService.Page;
import com.shop.warehouse.mapper.ReceiptMapper;
import com.shop.warehouse.mapper.ReceiptMapper.ReceiptFilter;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 생산 입고와 검수 조회. actions의 값이 null이면 할 수 있고, 글이면 막힌 까닭이다 */
@Service
public class ReceiptQueryService {

    static final int NOTICE_SOON_DAYS = 3;   // 통지 기한이 이만큼 남은 것부터 "가까운 것"

    private final ReceiptMapper mapper;
    private final ReceiptService receipts;
    private final SourcingPolicy policy;
    private final Clock clock;

    public ReceiptQueryService(ReceiptMapper mapper, ReceiptService receipts, SourcingPolicy policy, Clock clock) {
        this.mapper = mapper;
        this.receipts = receipts;
        this.policy = policy;
        this.clock = clock;
    }

    /** @param warehouses 담당 창고. 전체 담당이면 null */
    public List<Map<String, Object>> expected(List<Long> warehouses, String orderNo) {
        if (warehouses != null && warehouses.isEmpty()) return List.of();
        LocalDate today = LocalDate.now(clock);
        List<Map<String, Object>> l = CamelRows.all(mapper.findExpected(warehouses, orderNo, 200));
        for (Map<String, Object> m : l) m.put("overdue", LocalDate.parse(m.get("plannedDt").toString()).isBefore(today));
        return l;
    }

    public Page list(String receiptNo, String orderNo, Long warehouseId, String stage, boolean pendingOnly, boolean noticeSoon, List<Long> warehouses, int page, int size) {
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        if (warehouses != null && warehouses.isEmpty()) return new Page(p, s, 0, List.of());
        LocalDate by = noticeSoon ? LocalDate.now(clock).minusDays(Math.max(0, policy.inspectionNoticeDueDays() - NOTICE_SOON_DAYS)).plusDays(1) : null;
        ReceiptFilter f = new ReceiptFilter(receiptNo, orderNo, warehouseId, "ALL".equals(stage) ? null : stage, pendingOnly, by, warehouses);
        return new Page(p, s, mapper.countReceipts(f), CamelRows.all(mapper.findReceipts(f, s, (long) (p - 1) * s)));
    }

    /** 담당 창고를 볼 때 쓴다. 없으면 404 */
    public long warehouseOfReceipt(String receiptNo) {
        return ReceiptService.num(mapper.findReceipt(receipts.id(receiptNo)), "WAREHOUSE_ID");
    }

    public long warehouseOfInspection(String inspectionNo) {
        return ReceiptService.num(mapper.findInspection(inspectionId(inspectionNo)), "WAREHOUSE_ID");
    }

    /** 예정들의 창고 */
    public List<Long> warehousesOfPlans(List<Long> planIds) {
        return planIds == null || planIds.isEmpty() ? List.of() : mapper.findPlans(planIds).stream().map(m -> ReceiptService.num(m, "WAREHOUSE_ID")).distinct().toList();
    }

    /** 담당 브랜드 확인용. 상품을 모르는 줄이면 null */
    public Long brandOfLine(long lineId) { return mapper.findBrandIdOfLine(lineId); }

    public String receiptNoOfLine(long lineId) {
        Long id = mapper.findReceiptIdOfLine(lineId);
        if (id == null) throw ReceiptService.notFound("입고 줄이 없습니다: " + lineId);
        return (String) mapper.findReceipt(id).get("RECEIPT_NO");
    }

    public long receiptId(String receiptNo) {
        return receipts.id(receiptNo);
    }

    public long inspectionId(String inspectionNo) {
        Long id = mapper.findInspectionId(inspectionNo);
        if (id == null) throw ReceiptService.notFound("검수가 없습니다: " + inspectionNo);
        return id;
    }

    public String certificatePath(String receiptNo) {
        return path(mapper.findCertificatePath(receipts.id(receiptNo)), "수령증명서");
    }

    public String noticePath(String receiptNo) {
        return path(mapper.findNoticePath(receipts.id(receiptNo)), "검사 결과 통지서");
    }

    private static String path(String p, String what) {
        if (p == null) throw ReceiptService.notFound(what + " 파일이 없습니다.");
        return p;
    }

    public Map<String, Object> receipt(String receiptNo, boolean canWork, boolean canDecide) {
        long id = receipts.id(receiptNo);
        Map<String, Object> row = mapper.findReceipt(id);
        Map<String, Object> d = CamelRows.one(row);
        String st = (String) row.get("WORK_STATUS_CD");
        boolean root = row.get("ORIGINAL_RECEIPT_ID") == null;
        Map<Long, Map<String, Object>> progress = new HashMap<>();
        long left = 0;
        for (Map<String, Object> m : mapper.findProgress(id)) {
            progress.put(ReceiptService.num(m, "INBOUND_PLAN_ID"), m);
            left += ReceiptService.num(m, "RECEIVED_QTY") - ReceiptService.num(m, "NORMAL_QTY") - ReceiptService.num(m, "DEFECTIVE_QTY");
        }
        List<Map<String, Object>> lines = CamelRows.all(mapper.findLines(id));
        boolean subcontract = false;
        for (Map<String, Object> l : lines) {
            subcontract |= "Y".equals(l.get("subcontractActAppliedYn"));
            Map<String, Object> g = l.get("inboundPlanId") == null || !"RECEIVE".equals(l.get("receiptLineHandlingCd")) ? null : progress.get(((Number) l.get("inboundPlanId")).longValue());
            if (g != null) {   // 정정까지 반영한 지금 수량
                l.put("currentReceivedQty", g.get("RECEIVED_QTY"));
                l.put("normalQty", g.get("NORMAL_QTY"));
                l.put("defectiveQty", g.get("DEFECTIVE_QTY"));
                l.put("uninspectedQty", ReceiptService.num(g, "RECEIVED_QTY") - ReceiptService.num(g, "NORMAL_QTY") - ReceiptService.num(g, "DEFECTIVE_QTY"));
            }
            if ("PENDING".equals(l.get("receiptLineHandlingCd")) && l.get("decidedAt") == null && "COMPLETED".equals(st) && canDecide) {
                Map<String, String> a = new LinkedHashMap<>();
                a.put("returnGoods", null);
                Object room = l.get("planRemainingQty");
                a.put("accept", l.get("inboundPlanId") == null ? "발주에 없는 상품입니다." : room == null || ((Number) room).longValue() < ((Number) l.get("countedQty")).longValue()
                        ? "발주 변경 \"초과분 수락\"을 먼저 결재해야 합니다." : null);
                l.put("actions", a);
            }
        }
        List<Map<String, Object>> dr = CamelRows.all(mapper.findDeliveryReceipts(id));
        boolean notified = dr.stream().anyMatch(x -> x.get("inspectionNotifiedAt") != null);
        LocalDateTime arrived = ReceiptInspectionService.time(row.get("ARRIVED_AT"));
        d.put("lines", lines);
        d.put("corrections", CamelRows.all(mapper.findCorrections(id)));
        d.put("inspections", CamelRows.all(mapper.findInspections(id)));
        d.put("deliveryReceipts", dr);
        d.put("certificateRequired", subcontract);
        if (subcontract && arrived != null) {
            d.put("noticeDueAt", arrived.plusDays(policy.inspectionNoticeDueDays()));
            d.put("noticeOverdue", "COMPLETED".equals(st) && !notified && !dr.isEmpty() && LocalDateTime.now(clock).isAfter(arrived.plusDays(policy.inspectionNoticeDueDays())));
        }
        Map<String, String> a = new LinkedHashMap<>();
        if (canWork) {
            if ("WAITING".equals(st)) a.put("arrive", null);
            if ("IN_PROGRESS".equals(st)) {
                a.put("count", null);
                a.put("complete", lines.stream().allMatch(l -> ((Number) l.get("countedQty")).longValue() == 0) ? "센 수량이 없습니다." : null);
            }
            if (Set.of("WAITING", "IN_PROGRESS").contains(st)) a.put("cancel", null);
            if ("COMPLETED".equals(st) && root) {
                a.put("startInspection", left > 0 ? null : "검수를 기다리는 물건이 없습니다.");
                a.put("correct", notified ? "협력사에 검사 결과를 이미 알렸습니다." : null);
            }
        }
        if ((canWork || canDecide) && "COMPLETED".equals(st) && root && !dr.isEmpty()) a.put("notifyResult", notified ? "이미 알렸습니다." : left > 0 ? "검수가 끝나지 않았습니다." : null);
        d.put("actions", a);
        return d;
    }

    public Map<String, Object> inspection(String inspectionNo, boolean canWork) {
        long id = inspectionId(inspectionNo);
        Map<String, Object> row = mapper.findInspection(id);
        Map<String, Object> d = CamelRows.one(row);
        String st = (String) row.get("WORK_STATUS_CD");
        List<Map<String, Object>> lines = CamelRows.all(mapper.findInspectionLines(id));
        d.put("lines", lines);
        // 검수할 수 있는 물건: 예정마다 아직 검수하지 않은 수량
        Map<Long, Long> left = new HashMap<>();
        for (Map<String, Object> m : mapper.findProgress(ReceiptService.num(row, "RECEIPT_ID")))
            left.put(ReceiptService.num(m, "INBOUND_PLAN_ID"), ReceiptService.num(m, "RECEIVED_QTY") - ReceiptService.num(m, "NORMAL_QTY") - ReceiptService.num(m, "DEFECTIVE_QTY"));
        d.put("targets", CamelRows.all(mapper.findLines(ReceiptService.num(row, "RECEIPT_ID"))).stream()
                .filter(l -> "RECEIVE".equals(l.get("receiptLineHandlingCd")) && l.get("inboundPlanId") != null)
                .peek(l -> l.put("uninspectedQty", left.getOrDefault(((Number) l.get("inboundPlanId")).longValue(), 0L))).toList());
        boolean notified = CamelRows.all(mapper.findDeliveryReceipts(ReceiptService.num(row, "RECEIPT_ID"))).stream().anyMatch(x -> x.get("inspectionNotifiedAt") != null);
        Map<String, String> a = new LinkedHashMap<>();
        if (canWork) {
            if (Set.of("WAITING", "IN_PROGRESS").contains(st)) {
                a.put("save", null);
                a.put("complete", lines.isEmpty() ? "검수 결과를 먼저 저장해 주세요."
                        : lines.stream().anyMatch(l -> ((Number) l.get("defectiveQty")).longValue() > 0 && ((Number) l.get("defectPhotoCnt")).longValue() == 0) ? "불량이 있는 줄에는 사진이 필요합니다." : null);
                a.put("cancel", null);
            }
            if ("COMPLETED".equals(st) && row.get("ORIGINAL_RECEIPT_INSPECTION_ID") == null) a.put("correct", notified ? "협력사에 검사 결과를 이미 알렸습니다." : null);
        }
        d.put("actions", a);
        return d;
    }
}
