package com.shop.production.service;

import com.shop.common.history.DataChangeLog;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.CamelRows;
import com.shop.common.web.ErrorCode;
import com.shop.production.domain.SeasonPlanRow;
import com.shop.production.domain.StyleTargetCostRow;
import com.shop.production.mapper.ProductionPlanMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import static com.shop.production.service.ProductionPlanService.conflict;
import static com.shop.production.service.ProductionPlanService.invalid;
import static com.shop.production.service.ProductionPlanService.notFound;
import static com.shop.production.service.ProductionPlanService.num;
import static com.shop.production.service.ProductionPlanService.text;

/** 시즌 생산 계획(시즌 × 브랜드의 매입 예산)과 스타일 목표 원가 (4차, WC-415 A). 목표 원가는 고치지 않고 새 버전을 만든다 */
@Service
@Transactional
public class SeasonPlanService {

    public record SeasonForm(BigDecimal purchaseBudgetAmt, Integer plannedStyleCnt, Integer plannedProductionQty, LocalDate designFreezeTargetDt, LocalDate firstInboundTargetDt, LocalDate reorderRequestDeadlineDt) {}

    /** 목표 원가 합계는 서버가 더한다 */
    public record CostForm(String productionMethodCd, String versionReasonCn, BigDecimal targetSalePriceAmt, BigDecimal fabricCostAmt, BigDecimal trimCostAmt, BigDecimal laborCostAmt,
                           BigDecimal expectedLandedCostAmt, BigDecimal otherCostAmt, String memoCn) {}

    private final ProductionPlanMapper mapper;
    private final DataChangeLog changeLog;
    private final NamedLock names;
    private final Clock clock;

    public SeasonPlanService(ProductionPlanMapper mapper, DataChangeLog changeLog, NamedLock names, Clock clock) {
        this.mapper = mapper;
        this.changeLog = changeLog;
        this.names = names;
        this.clock = clock;
    }

    public long create(long adminUserId, long seasonId, long brandId, SeasonForm f) {
        check(f);
        if (mapper.countSeason(seasonId) == 0 || mapper.countTopBrand(brandId) == 0) throw invalid("시즌과 브랜드를 고르세요. 라인이 아니라 브랜드여야 합니다.");
        names.lock(List.of("season-plan:" + seasonId + ":" + brandId));
        if (mapper.findSeasonPlanOf(seasonId, brandId) != null) throw conflict("이 시즌과 브랜드의 계획이 이미 있습니다.", null);
        SeasonPlanRow p = new SeasonPlanRow();
        p.seasonId = seasonId;
        p.brandId = brandId;
        fill(p, adminUserId, f);
        p.rowVer = 0L;
        mapper.insertSeasonPlan(p);
        return p.seasonPlanId;
    }

    /** 무엇이든 고치면 승인이 풀린다. 예산을 바꾸면 까닭이 필수다 */
    public void edit(long adminUserId, long id, long rowVer, SeasonForm f, String reason) {
        check(f);
        SeasonPlanRow p = lock(id, rowVer);
        BigDecimal before = p.purchaseBudgetAmt;
        boolean budget = before.compareTo(f.purchaseBudgetAmt()) != 0;
        String why = budget ? text(reason, "예산을 바꾸는 까닭", 334) : null;
        fill(p, adminUserId, f);
        p.approvedByAdminUserId = null;
        p.approvedAt = null;
        mapper.updateSeasonPlan(p);
        if (budget) changeLog.record("SCM_SEASON_PLAN", id, Map.of("PURCHASE_BUDGET_AMT", new Object[]{before, p.purchaseBudgetAmt}), "SCREEN", null, why, now());
    }

    public void approve(long adminUserId, long id, long rowVer) {
        SeasonPlanRow p = lock(id, rowVer);
        if (p.approvedAt != null) throw conflict("이미 승인했습니다.", null);
        if (Objects.equals(p.responsibleAdminUserId, adminUserId)) throw new BusinessException(ErrorCode.PRODUCTION_PLAN_SELF_APPROVAL, "마지막으로 고친 사람은 승인할 수 없습니다.");
        p.approvedByAdminUserId = adminUserId;
        p.approvedAt = now();
        mapper.updateSeasonPlan(p);
    }

    /** 예산과 발주 금액의 비교는 알림일 뿐 막지 않는다. 승인하지 않은 예산은 비교하지 않는다 */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(Long seasonId, List<Long> brands) {
        return mapper.findSeasonPlans(seasonId, brands).stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>(CamelRows.one(r));
            m.put("overBudget", r.get("APPROVED_AT") != null && new BigDecimal(r.get("ORDERED_KRW_AMT").toString()).compareTo((BigDecimal) r.get("PURCHASE_BUDGET_AMT")) > 0);
            return m;
        }).toList();
    }

    @Transactional(readOnly = true)
    public Long brandOf(long id) {
        return mapper.findSeasonPlans(null, null).stream().filter(r -> num(r, "SEASON_PLAN_ID") == id).map(r -> num(r, "BRAND_ID")).findFirst().orElse(null);
    }

    // ---------------------------------------------------------------- 목표 원가

    public long createCost(long adminUserId, String styleNo, CostForm f) {
        if (f == null || !Set.of("FOB", "CMT", "ODM").contains(Objects.toString(f.productionMethodCd(), ""))) throw invalid("생산 방식을 고르세요.");
        StyleTargetCostRow c = new StyleTargetCostRow();
        c.targetSalePriceAmt = won(f.targetSalePriceAmt(), "목표 판매가");
        c.fabricCostAmt = won(f.fabricCostAmt(), "원단비");
        c.trimCostAmt = won(f.trimCostAmt(), "부자재비");
        c.laborCostAmt = won(f.laborCostAmt(), "공임");
        c.expectedLandedCostAmt = won(f.expectedLandedCostAmt(), "예상 부대비");
        c.otherCostAmt = won(f.otherCostAmt(), "기타 원가");
        c.targetCostAmt = c.fabricCostAmt.add(c.trimCostAmt).add(c.laborCostAmt).add(c.expectedLandedCostAmt).add(c.otherCostAmt);
        if (c.targetCostAmt.signum() == 0 || c.targetCostAmt.precision() > 15) throw invalid("목표 원가의 합계가 0원이거나 너무 큽니다.");
        Map<String, Object> s = mapper.findStyle(styleNo);
        if (s == null) throw invalid("품번을 찾을 수 없습니다.");
        c.styleId = num(s, "STYLE_ID");
        names.lock(List.of("target-cost:" + c.styleId));
        c.costVer = mapper.maxCostVer(c.styleId) + 1;
        c.productionMethodCd = f.productionMethodCd();
        c.versionReasonCn = text(f.versionReasonCn(), "작성 사유", 334);
        c.memoCn = f.memoCn() == null || f.memoCn().isBlank() ? null : text(f.memoCn(), "메모", 334);
        c.requestedByAdminUserId = adminUserId;
        mapper.insertStyleTargetCost(c);
        return c.styleTargetCostId;
    }

    public void approveCost(long adminUserId, long id) {
        StyleTargetCostRow c = mapper.lockStyleTargetCost(id);
        if (c == null) throw notFound();
        if (c.approvedAt != null) throw conflict("이미 승인했습니다.", null);
        if (c.costVer != mapper.maxCostVer(c.styleId)) throw conflict("더 새로운 버전이 있습니다. 새 버전을 승인하세요.", null);
        if (c.requestedByAdminUserId == adminUserId) throw new BusinessException(ErrorCode.PRODUCTION_PLAN_SELF_APPROVAL, "작성한 사람은 승인할 수 없습니다.");
        c.approvedByAdminUserId = adminUserId;
        c.approvedAt = now();
        mapper.updateStyleTargetCost(c);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> costs(String styleNo) {
        Map<String, Object> s = mapper.findStyle(styleNo);
        if (s == null) throw notFound();
        return CamelRows.all(mapper.findTargetCosts(num(s, "STYLE_ID")));
    }

    @Transactional(readOnly = true)
    public Long brandOfCost(long id) { return mapper.findBrandOfTargetCost(id); }

    @Transactional(readOnly = true)
    public Long brandOfStyle(String styleNo) {
        Map<String, Object> s = mapper.findStyle(styleNo);
        return s == null ? null : num(s, "BRAND_ID");
    }

    // ---------------------------------------------------------------- 안에서만

    private static void check(SeasonForm f) {
        if (f == null) throw invalid("시즌 계획을 적으세요.");
        won(f.purchaseBudgetAmt(), "매입 예산");
        if (f.plannedStyleCnt() != null && f.plannedStyleCnt() < 0 || f.plannedProductionQty() != null && f.plannedProductionQty() < 0) throw invalid("계획 수는 0 이상입니다.");
    }

    private static void fill(SeasonPlanRow p, long adminUserId, SeasonForm f) {
        p.purchaseBudgetAmt = won(f.purchaseBudgetAmt(), "매입 예산");
        p.plannedStyleCnt = f.plannedStyleCnt();
        p.plannedProductionQty = f.plannedProductionQty();
        p.designFreezeTargetDt = f.designFreezeTargetDt();
        p.firstInboundTargetDt = f.firstInboundTargetDt();
        p.reorderRequestDeadlineDt = f.reorderRequestDeadlineDt();
        p.responsibleAdminUserId = adminUserId;
    }

    private SeasonPlanRow lock(long id, long rowVer) {
        SeasonPlanRow p = mapper.lockSeasonPlan(id);
        if (p == null) throw notFound();
        if (p.rowVer != rowVer) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "다른 사람이 먼저 고쳤습니다. 다시 열어 주세요.");
        return p;
    }

    private static BigDecimal won(BigDecimal v, String what) {
        if (v == null || v.signum() < 0 || v.stripTrailingZeros().scale() > 0 || v.precision() - v.scale() > 14) throw invalid(what + "은(는) 0 이상의 원 단위 숫자입니다.");
        return v.setScale(0);
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
