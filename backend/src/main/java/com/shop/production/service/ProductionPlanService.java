package com.shop.production.service;

import com.shop.common.history.DataChangeLog;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.production.domain.ProductionPlanRow;
import com.shop.production.mapper.ProductionPlanMapper;
import com.shop.production.mapper.ProductionPlanMapper.Filter;
import com.shop.sourcing.service.ProductionPlanGate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 생산 계획: 스타일 하나를 몇 번째로 몇 장 만들지 (4차, WC-415 A). 처음 승인한 수량과 목표일은 다시 바뀌지 않는다.
 * 고치면 승인이 풀려 다시 승인받기 전에는 발주에 쓸 수 없다. 마지막으로 고친 사람이 담당이 되고, 담당은 승인하지 못한다.
 */
@Service
@Transactional
public class ProductionPlanService implements ProductionPlanGate {

    public record PlanForm(Integer plannedQty, LocalDate targetInboundDt, Boolean reorder, String planReasonCn) {}

    private static final String TABLE = "SCM_PRODUCTION_PLAN", STATUS = "PRODUCTION_PLAN_STATUS_CD";

    private final ProductionPlanMapper mapper;
    private final StatusHistory statusHistory;
    private final DataChangeLog changeLog;
    private final NamedLock names;
    private final Clock clock;

    public ProductionPlanService(ProductionPlanMapper mapper, StatusHistory statusHistory, DataChangeLog changeLog, NamedLock names, Clock clock) {
        this.mapper = mapper;
        this.statusHistory = statusHistory;
        this.changeLog = changeLog;
        this.names = names;
        this.clock = clock;
    }

    /** 차수는 서버가 스타일 안에서 1부터 매긴다. 2차부터는 리오더가 처음 값 */
    public long create(long adminUserId, String styleNo, PlanForm f) {
        check(f);
        Map<String, Object> s = style(styleNo);
        long styleId = num(s, "STYLE_ID");
        names.lock(List.of("production-plan:" + styleId));
        LocalDateTime now = now();
        ProductionPlanRow p = new ProductionPlanRow();
        p.styleId = styleId;
        p.productionRoundSn = mapper.maxRound(styleId) + 1;
        p.seasonId = num(s, "SEASON_ID");
        p.productionPlanStatusCd = "DRAFT";
        p.reorderYn = (f.reorder() == null ? p.productionRoundSn > 1 : f.reorder()) ? "Y" : "N";
        Map<String, Object> season = mapper.findSeasonPlanOf(p.seasonId, num(s, "TOP_BRAND_ID"));
        LocalDate deadline = season == null ? null : date(season.get("REORDER_REQUEST_DEADLINE_DT"));
        p.reorderDeadlinePassedYn = "Y".equals(p.reorderYn) && deadline != null && now.toLocalDate().isAfter(deadline) ? "Y" : "N";
        fill(p, adminUserId, f);
        p.rowVer = 0L;
        mapper.insertProductionPlan(p);
        statusHistory.record(TABLE, p.productionPlanId, STATUS, null, "DRAFT", null, now);
        return p.productionPlanId;
    }

    /** @param reason 한 번이라도 승인한 계획을 고치면 필수 */
    public void edit(long adminUserId, long planId, long rowVer, PlanForm f, String reason) {
        check(f);
        ProductionPlanRow p = lock(planId, rowVer, "DRAFT", "APPROVED", "ORDERED");
        String why = p.initialPlannedQty == null ? null : text(reason, "바꾸는 까닭", 334);
        LocalDateTime now = now();
        Map<String, Object[]> diff = new LinkedHashMap<>();
        if (!f.plannedQty().equals(p.plannedQty)) diff.put("PLANNED_QTY", new Object[]{p.plannedQty, f.plannedQty()});
        if (!f.targetInboundDt().equals(p.targetInboundDt)) diff.put("TARGET_INBOUND_DT", new Object[]{String.valueOf(p.targetInboundDt), f.targetInboundDt().toString()});
        fill(p, adminUserId, f);
        p.approvedByAdminUserId = null;
        p.approvedAt = null;
        move(p, "DRAFT", why, now);
        if (!diff.isEmpty()) changeLog.record(TABLE, planId, diff, "SCREEN", null, why, now);
    }

    public void approve(long adminUserId, long planId, long rowVer) {
        ProductionPlanRow p = lock(planId, rowVer, "DRAFT");
        if (p.responsibleAdminUserId == adminUserId) throw new BusinessException(ErrorCode.PRODUCTION_PLAN_SELF_APPROVAL, "마지막으로 고친 사람은 승인할 수 없습니다.");
        LocalDateTime now = now();
        p.approvedByAdminUserId = adminUserId;
        p.approvedAt = now;
        if (p.initialPlannedQty == null) {
            p.initialPlannedQty = p.plannedQty;
            p.initialTargetInboundDt = p.targetInboundDt;
        }
        move(p, mapper.countPlacedOrders(planId) > 0 ? "ORDERED" : "APPROVED", null, now);
    }

    /** 이 계획을 가리키는 발주가 하나라도 살아 있으면 취소할 수 없다 */
    public void cancel(long planId, long rowVer, String reason) {
        ProductionPlanRow p = lock(planId, rowVer, "DRAFT", "APPROVED");
        String why = text(reason, "취소 까닭", 334);
        if (mapper.countOrders(planId, null) > 0) throw conflict("이 계획의 발주가 있습니다. 먼저 발주를 취소하세요.", p.productionPlanStatusCd);
        move(p, "CANCELED", why, now());
    }

    /** 발주한 물건을 모두 받은 뒤에 끝낸다. 계획 수량과 받은 수량이 달라도 된다 */
    public void close(long planId, long rowVer) {
        ProductionPlanRow p = lock(planId, rowVer, "ORDERED");
        if (mapper.countOrders(planId, true) == 0 || mapper.countOrders(planId, false) > 0) throw conflict("아직 끝나지 않은 발주가 있습니다.", p.productionPlanStatusCd);
        move(p, "CLOSED", null, now());
    }

    // ---------------------------------------------------------------- 발주가 부르는 것 (협력사 → 생산 계획 → 발주 순으로 잠근다)

    /** 발주를 만들거나 확정하기 전에. 승인된 계획이고 같은 스타일이어야 한다 */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireApproved(long planId, long styleId) {
        ProductionPlanRow p = mapper.lockProductionPlan(planId);
        if (p == null || p.styleId != styleId) throw invalid("이 스타일의 생산 계획이 아닙니다.");
        if (!List.of("APPROVED", "ORDERED").contains(p.productionPlanStatusCd)) throw conflict("승인된 생산 계획이 아닙니다.", p.productionPlanStatusCd);
    }

    /** 발주를 확정한 트랜잭션에서. 같은 계획의 두 번째 발주면 할 일이 없다 */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void ordered(long planId) {
        ProductionPlanRow p = mapper.lockProductionPlan(planId);
        if ("APPROVED".equals(p.productionPlanStatusCd)) move(p, "ORDERED", null, now());
    }

    // ---------------------------------------------------------------- 조회

    @Transactional(readOnly = true)
    public Map<String, Object> list(Filter f, int page, int size) {
        return Map.of("page", page, "size", size, "totalCnt", mapper.count(f), "items", CamelRows.all(mapper.find(f, size, (long) (page - 1) * size)));
    }

    /** actions: 할 수 있는 일마다 까닭. null이면 할 수 있다 */
    @Transactional(readOnly = true)
    public Map<String, Object> detail(long planId, long adminUserId, boolean write, boolean approve) {
        Map<String, Object> r = mapper.findOne(planId);
        if (r == null) throw notFound();
        Map<String, Object> m = new LinkedHashMap<>(CamelRows.one(r));
        m.put("orders", CamelRows.all(mapper.findOrders(planId)));
        m.put("changes", CamelRows.all(mapper.findChanges(TABLE, planId)));
        String s = (String) r.get("PRODUCTION_PLAN_STATUS_CD");
        Map<String, String> a = new LinkedHashMap<>();
        if (write && List.of("DRAFT", "APPROVED", "ORDERED").contains(s)) a.put("edit", null);
        if (write && List.of("DRAFT", "APPROVED").contains(s)) a.put("cancel", mapper.countOrders(planId, null) > 0 ? "이 계획의 발주가 있습니다." : null);
        if (write && "ORDERED".equals(s)) a.put("close", mapper.countOrders(planId, true) == 0 || mapper.countOrders(planId, false) > 0 ? "아직 끝나지 않은 발주가 있습니다." : null);
        if (approve && "DRAFT".equals(s)) a.put("approve", num(r, "RESPONSIBLE_ADMIN_USER_ID") == adminUserId ? "마지막으로 고친 사람은 승인할 수 없습니다." : null);
        m.put("actions", a);
        return m;
    }

    @Transactional(readOnly = true)
    public Long brandOf(long planId) { return mapper.findBrandOfPlan(planId); }

    // ---------------------------------------------------------------- 안에서만

    private void check(PlanForm f) {
        if (f == null || f.plannedQty() == null || f.plannedQty() < 1 || f.plannedQty() > 1_000_000) throw invalid("계획 수량은 1~1,000,000장입니다.");
        if (f.targetInboundDt() == null || f.targetInboundDt().isBefore(LocalDate.now(clock))) throw invalid("목표 입고일은 오늘이나 그 뒤여야 합니다.");
        if (f.planReasonCn() != null && f.planReasonCn().strip().length() > 334) throw invalid("계획 사유는 334자까지입니다.");
    }

    private static void fill(ProductionPlanRow p, long adminUserId, PlanForm f) {
        p.plannedQty = f.plannedQty();
        p.targetInboundDt = f.targetInboundDt();
        if (f.reorder() != null) p.reorderYn = f.reorder() ? "Y" : "N";
        p.planReasonCn = f.planReasonCn() == null || f.planReasonCn().isBlank() ? null : f.planReasonCn().strip();
        p.responsibleAdminUserId = adminUserId;
    }

    private Map<String, Object> style(String styleNo) {
        Map<String, Object> s = mapper.findStyle(styleNo);
        if (s == null) throw invalid("품번을 찾을 수 없습니다.");
        return s;
    }

    private ProductionPlanRow lock(long planId, long rowVer, String... allowed) {
        ProductionPlanRow p = mapper.lockProductionPlan(planId);
        if (p == null) throw notFound();
        if (!List.of(allowed).contains(p.productionPlanStatusCd)) throw conflict("지금 상태에서는 할 수 없습니다. 다시 열어 확인해 주세요.", p.productionPlanStatusCd);
        if (p.rowVer != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다. 다시 열어 주세요.");
        return p;
    }

    private void move(ProductionPlanRow p, String next, String reason, LocalDateTime now) {
        String before = p.productionPlanStatusCd;
        p.productionPlanStatusCd = next;
        mapper.updateProductionPlan(p);
        if (!before.equals(next)) statusHistory.record(TABLE, p.productionPlanId, STATUS, before, next, reason, now);
    }

    static LocalDate date(Object v) { return v == null ? null : v instanceof Date d ? d.toLocalDate() : (LocalDate) v; }

    static String text(String v, String what, int max) {
        String s = v == null ? "" : v.strip();
        if (s.isEmpty() || s.length() > max) throw invalid(what + "은(는) 1~" + max + "자입니다.");
        return s;
    }

    static long num(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }

    static BusinessException notFound() { return new BusinessException(ErrorCode.PRODUCTION_PLAN_NOT_FOUND, "찾을 수 없습니다."); }

    static BusinessException invalid(String m) { return new BusinessException(ErrorCode.PRODUCTION_PLAN_INPUT_INVALID, m); }

    static BusinessException conflict(String m, String status) { return new BusinessException(ErrorCode.PRODUCTION_PLAN_STATE_CONFLICT, m, status == null ? Map.of() : Map.of("productionPlanStatusCd", status)); }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
