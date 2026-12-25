package com.shop.product.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.product.domain.PendingApproval;
import com.shop.product.domain.PriceAudit;
import com.shop.product.domain.PriceRow;
import com.shop.product.domain.StylePriceLock;
import com.shop.product.ProductPolicy;
import com.shop.product.mapper.DiscountLimitMapper;
import com.shop.product.mapper.PriceBatchMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * 상품 가격 배치 (IM-139 A~IM-143 A). 원천은 가격 이력 PRD_PRICE_HIST이고 스타일·컬러·SKU 가격 컬럼은 캐시다.
 * <ul>
 *   <li>가격 반영 PRD_PRICE_APPLY (1분): 스타일 1개 = 트랜잭션 1개. SKU 행 → 스타일 행 → 그 스타일 가격 행 순으로 잠그고,
 *       ① 적용 종료가 지난 반영 전 판매가 행 자동 철회(PC-290 A) ② 적용 시작이 지난 행을 시작 순서대로 판매가 ≤ 정가(PC-288 B)·
 *       할인율 판정(PC-276 A, PC-280 A, PC-285 A) 뒤 반영 ③ 종료가 지난 컬러 특가 끝냄(PC-119 A) ④ 캐시를 마지막에 한 번 쓴다.</li>
 *   <li>결재 기한 경과 정리 PRD_PRICE_APPROVAL_EXPIRY (10분): 기한이 지난 결재 대기 요청을 기한 경과로, 반영 전 행·종료 변경 행을 철회 (PC-63 A, PC-293 A).</li>
 * </ul>
 * MD 알림은 알림 구현 전이라 실행 결과 요약 JSON의 md_alerts 목록과 경고 로그로 남긴다 (IM-143 A).
 */
@Service
public class PriceBatchService {

    public static final String APPLY_JOB = "PRD_PRICE_APPLY";
    public static final String EXPIRY_JOB = "PRD_PRICE_APPROVAL_EXPIRY";
    static final String AUTO_WITHDRAWN = "DISCOUNT_BASIS_AUTO_REVOKED";
    static final String PERIOD_EXPIRED = "APPLY_PERIOD_EXPIRED";
    static final String APPROVAL_EXPIRED = "APPROVAL_EXPIRED";
    /** 비교 기준가: 지금 표시 가격이 적용되기 시작한 시각 전 20일 안 최저 판매가 (PC-320 A, 부당한 표시·광고 고시 3-나(1)) */
    static final int COMPARE_DAYS = 20;

    private static final Logger log = LoggerFactory.getLogger(PriceBatchService.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final BatchRunner runner;
    private final PriceBatchMapper mapper;
    private final TransactionTemplate tx;
    private final DiscountLimitMapper limits;
    private final ProductPolicy policy;

    public PriceBatchService(BatchRunner runner, PriceBatchMapper mapper, PlatformTransactionManager tm, DiscountLimitMapper limits, ProductPolicy policy) {
        this.limits = limits;
        this.policy = policy;
        this.runner = runner;
        this.mapper = mapper;
        this.tx = new TransactionTemplate(tm);
    }

    /** 스타일 하나를 처리하며 모은 알림·건수. 트랜잭션이 커밋된 뒤에만 실행 결과에 옮긴다 */
    static final class Notes {
        final List<Map<String, Object>> alerts = new ArrayList<>();
        final Map<String, Integer> counts = new LinkedHashMap<>();

        void count(String k) {
            counts.merge(k, 1, Integer::sum);
        }
    }

    // ================================================================ 가격 반영

    @Scheduled(fixedDelayString = "${shop.batch.schedule.prd-price-apply:PT1M}", initialDelayString = "PT50S")
    @BatchJob(APPLY_JOB)
    public BatchRunRow applyPrices() {
        return runner.run(APPLY_JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findApplyTargetStyles(ctx.now(), after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "STYLE:" + id, id -> {
                    Notes n = new Notes();
                    Outcome o = tx.execute(s -> applyStyle(id, ctx.now(), n));
                    n.alerts.forEach(a -> ctx.note("md_alerts", a));
                    n.counts.forEach((k, v) -> { for (int i = 0; i < v; i++) ctx.count(k); });
                    return o;
                });
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
            // 종료 지연 감시: 반영됐는데 적용 종료가 지나도 끝나지 않은 판매가 행. 가격은 자동으로 바꾸지 않는다 (PC-286 A, PC-289 A)
            for (Map<String, Object> d : mapper.findDelayedEnds(ctx.now())) {
                Map<String, Object> a = alert(num(d.get("styleId")), num(d.get("priceHistId")), "END_DELAYED", (Number) d.get("mdAdminId"));
                log.warn("가격 종료 지연: {}", a);
                ctx.note("md_alerts", a);
            }
        });
    }

    /** 잠근 스타일의 한도. 가격 요청·승인도 같은 값을 쓴다 */
    DiscountLimit limitOf(StylePriceLock st) { return DiscountLimit.of(st, policy.maxDiscountRateDefault(), limits.findApplied(st.styleId)); }

    Outcome applyStyle(long styleId, LocalDateTime now, Notes notes) {
        // 잠금 순서 SKU → 스타일 → 가격 행: 주문 상품 INSERT가 FK로 SKU → 스타일 → 가격 이력 순으로 공유 잠금을 건다 (IM-146 A 동시성 시험에서 찾음)
        mapper.lockStyleSkus(styleId);
        StylePriceLock st = mapper.lockStyle(styleId);
        if (st == null) return Outcome.SKIPPED;
        List<PriceRow> rows = mapper.lockStyleRows(styleId);
        Work w = new Work(st, rows, now, notes);

        // ① 적용 종료가 지난 반영 전 판매가 행: 적용 기간 경과 자동 철회와 그 특가의 반영 전 복귀 행 (PC-290 A, PC-291 A)
        for (PriceRow r : sorted(rows, x -> x.isSale() && x.waiting() && x.reflectable() && x.applyEndAt != null && !x.applyEndAt.isAfter(now)))
            if (r.waiting()) w.withdraw(r, PERIOD_EXPIRED, "APPLY_PERIOD_EXPIRED");

        // ② 적용 시작이 지난 행을 시작 순서대로
        for (PriceRow r : sorted(rows, x -> x.waiting() && x.reflectable() && !x.applyStartAt.isAfter(now)))
            if (r.waiting()) w.applyOne(r);

        // ③ 종료가 지난 컬러 특가: 복귀 행 없이 끝내고 컬러 캐시는 그 시각의 스타일 판매가로 (PC-119 A)
        for (PriceRow r : sorted(rows, x -> x.isSale() && x.styleColorId != null && x.active() && x.applyEndAt != null && !x.applyEndAt.isAfter(now))) {
            w.end(r);
            notes.count("ended_color_specials");
        }

        // ④ 캐시
        writeCaches(st, rows, now);
        return Outcome.SUCCESS;
    }

    /** 한 스타일 트랜잭션 안의 반영 작업. 바꾼 값은 행 객체에도 적어 다음 판정과 캐시 계산이 같은 상태를 본다 */
    private final class Work {
        final StylePriceLock st;
        final List<PriceRow> rows;
        final Map<Long, PriceRow> byId = new HashMap<>();
        final LocalDateTime now;
        final Notes notes;
        final PriceAudit audit = new PriceAudit();
        final DiscountLimit limit;
        final List<Long> colorIds;

        Work(StylePriceLock st, List<PriceRow> rows, LocalDateTime now, Notes notes) {
            this.st = st;
            this.rows = rows;
            this.now = now;
            this.notes = notes;
            this.limit = limitOf(st);
            this.colorIds = mapper.findStyleColorIds(st.styleId);
            rows.forEach(r -> byId.put(r.priceHistId, r));
        }

        void applyOne(PriceRow r) {
            if (r.isExtra()) {
                apply(r, current(rows, x -> x.isExtra() && Objects.equals(x.skuId, r.skuId)));
                return;
            }
            String blocked;
            PriceRow curList = current(rows, PriceRow::isList);
            BigDecimal oldList = curList != null ? curList.listPriceAmt : st.listPriceAmt;
            if (r.isList()) {
                BigDecimal list = r.listPriceAmt;
                List<PriceRow> sales = rows.stream().filter(x -> x.isSale() && x.active()).toList();
                BigDecimal minSale = sales.stream().map(x -> x.salePriceAmt).min(Comparator.naturalOrder()).orElse(null);
                // 판매가 ≤ 정가를 할인율보다 먼저 (PC-288 B): 정가를 내려 지금 판매가보다 낮아지면 정가 행을 철회
                if (minSale != null && sales.stream().anyMatch(x -> x.salePriceAmt.compareTo(list) > 0)) {
                    withdraw(r, AUTO_WITHDRAWN, "SALE_ABOVE_LIST");
                    return;
                }
                // 정가를 올려 할인율이 커지면 한도·결재 근거로 판정 (PC-268 A, PC-276 A)
                if (minSale != null && oldList != null && list.compareTo(oldList) > 0 && (blocked = exceeds(r, minSale, list)) != null) {
                    withdraw(r, AUTO_WITHDRAWN, "DISCOUNT_LIMIT", blocked);
                    return;
                }
                apply(r, curList);
                return;
            }
            // 판매가 행
            BigDecimal list = oldList;
            if (list == null || r.salePriceAmt.compareTo(list) > 0) {
                withdraw(r, AUTO_WITHDRAWN, "SALE_ABOVE_LIST");
                return;
            }
            PriceRow curStyle = current(rows, x -> x.isSale() && x.styleColorId == null);
            PriceRow same = r.styleColorId == null ? curStyle : current(rows, x -> x.isSale() && Objects.equals(x.styleColorId, r.styleColorId));
            PriceRow ending = same != null ? same : curStyle;
            BigDecimal curSale = ending != null ? ending.salePriceAmt : list;
            // 원래 가격으로 돌아가는 행은 지금보다 할인이 작거나 같으면 막지 않는다 (PC-285 A). 새 할인은 지금 할인보다 작아도 한도와 견준다 (STB-123)
            if ((!"RESTORE".equals(r.priceChangeReasonCd) || r.salePriceAmt.compareTo(curSale) < 0) && (blocked = exceeds(r, r.salePriceAmt, list)) != null) {
                withdraw(r, AUTO_WITHDRAWN, "DISCOUNT_LIMIT", blocked);
                return;
            }
            apply(r, same);
            if (r.styleColorId == null) supersedeRestores(r);
        }

        /**
         * 새 스타일 전체 판매가가 옛 특가를 끝냈으면 그 특가의 복귀 예약을 대체로 철회한다 (STB-80, 결정 대기 36번 A). 두면 옛 종료일에 새 가격을 덮는다.
         * 새 가격이 그 복귀 시각까지 이어질 때만이다. 긴 특가 안의 짧은 특가는 먼저 끝나고 긴 특가 가격으로 돌아가므로, 긴 특가의 복귀 예약이 있어야 한다.
         */
        void supersedeRestores(PriceRow r) {
            for (PriceRow x : rows) {
                if (!x.waiting() || x == r || !PriceTimeline.outlives(r, x)) continue;
                PriceRow sale = PriceTimeline.saleOf(rows, x);
                if (sale == null || sale == r || sale.endedAt == null) continue;   // 아직 시작하지 않은 다른 특가의 복귀 예약은 그대로
                if (mapper.supersedeRestore(x.priceHistId, r.priceHistId, r.priceChangeRequestId, now, audit) != 1)
                    throw new IllegalStateException("가격 이력 " + x.priceHistId + " 복귀 예약 철회 실패");
                x.revokedAt = now;
                x.priceRevocationReasonCd = "SUPERSEDED";
                x.supersededByPriceHistId = r.priceHistId;
                notes.count("superseded_restores");
            }
        }

        /**
         * 할인율 판정 (STB-123, 할인한도-5 수정 B·6 A). 막을 까닭을 돌려주고, 적용해도 되면 null이다.
         * 한도를 넘으면 승인받은 예약이라도 막는다. 한도 안이어도 기준을 넘는 특별 할인은 승인이 있어야 하고, 그 승인자가 한도를 올린 사람이면 안 된다.
         * 결재받은 스타일은 결재 근거의 금액보다 할인율이 커졌으면 막는다 (PC-275 A, PC-280 A, 나눗셈 없이 비교).
         */
        String exceeds(PriceRow r, BigDecimal sale, BigDecimal list) {
            DiscountLimit.Judged j = new DiscountLimit.Judged(null, false);
            PriceTimeline tl = new PriceTimeline(rows, colorIds, st.listPriceAmt, now, limit.endAt());
            if (r.isSale()) j = limit.judge(tl.pairsOver(r, now, r.applyEndAt));
            else if (r.isList()) j = limit.judge(listPairs(tl, r));
            if (overLimit(sale, list, limit.at(now)) || j.over() != null)
                return "할인율이 지금 한도 " + (j.over() == null ? limit.at(now) : limit.at(j.over().at())) + "%를 넘어 적용하지 않았습니다. 할인 한도를 먼저 올린 뒤 다시 요청하세요.";
            boolean approved = "APPROVED".equals(r.approvalStatusCd);
            if (j.special() || overLimit(sale, list, limit.basisAt(now))) {
                if (!approved) return "기준 한도 " + limit.basisAt(now) + "%를 넘는 특별 할인인데 승인이 없어 적용하지 않았습니다. 다시 요청해 승인을 받으세요.";
                if (limit.parties().contains(r.approvalDecidedByAdminUserId))
                    return "이 할인을 승인한 관리자가 할인 한도를 올린 당사자라 적용하지 않았습니다. 다시 요청해 다른 관리자의 승인을 받으세요.";
            }
            JsonNode e = approved ? basis(r.approvalBasisJson, r.styleId) : null;
            if (e == null) return null;
            PriceRow bs = byId.get(e.path("판매가 행 ID").asLong());
            PriceRow bl = byId.get(e.path("근거 정가 행 ID").asLong());
            if (bs != null && bl != null && bs.salePriceAmt != null && bl.listPriceAmt != null
                    && sale.multiply(bl.listPriceAmt).compareTo(bs.salePriceAmt.multiply(list)) < 0)
                return "할인율이 승인받은 것보다 커져 적용하지 않았습니다. 다시 요청해 승인을 받으세요.";
            return null;
        }

        /** 새 정가가 쓰이는 동안 보이는 판매가와의 쌍. 아직 적용되지 않은 새 할인은 자기가 적용될 때 따로 본다 */
        private List<PriceTimeline.Pair> listPairs(PriceTimeline tl, PriceRow r) {
            List<PriceTimeline.Pair> out = new ArrayList<>();
            for (LocalDateTime t : tl.points(now, null)) {
                PriceRow l = tl.list(t);
                if (l != null && l != r && PriceTimeline.eff(l).isAfter(now)) break;   // 다음 정가가 이어받음
                for (PriceRow s : tl.displayed(t))
                    if (s.appliedAt != null || "RESTORE".equals(s.priceChangeReasonCd)) out.add(new PriceTimeline.Pair(s, r, r.listPriceAmt, t));
            }
            return out;
        }

        void apply(PriceRow r, PriceRow previous) {
            if (mapper.markApplied(r.priceHistId, now, audit) != 1) throw new IllegalStateException("가격 이력 " + r.priceHistId + " 반영 실패");
            r.appliedAt = now;
            if (previous != null) end(previous);
            notes.count("applied_rows");
        }

        void end(PriceRow r) {
            if (mapper.markEnded(r.priceHistId, now, audit) != 1) throw new IllegalStateException("가격 이력 " + r.priceHistId + " 종료 실패");
            r.endedAt = now;
        }

        /** 자동 철회. 스타일 전체 특가면 그 특가의 반영 전 복귀 행(같은 저장 + 다른 요청의 연장 복귀 행)도 같은 사유로 (PC-291 A, PC-293 A) */
        void withdraw(PriceRow r, String reason, String why) { withdraw(r, reason, why, null); }

        /** cn: 담당자가 볼 까닭과 다음에 할 일. 철회 상세 사유에 남는다 */
        void withdraw(PriceRow r, String reason, String why, String cn) {
            withdrawOnly(r, reason, cn);
            notes.alerts.add(alert(r.styleId, r.priceHistId, reason + ":" + why, st.responsibleMdAdminUserId));
            log.warn("가격 자동 철회: 스타일 {} 가격 이력 {} {} ({})", r.styleId, r.priceHistId, reason, why);
            if (r.isSale() && r.styleColorId == null && !"RESTORE".equals(r.priceChangeReasonCd)) {
                for (PriceRow x : sorted(rows, x -> x.waiting() && "RESTORE".equals(x.priceChangeReasonCd) && x.styleColorId == null
                        && (Objects.equals(x.extendedSalePriceHistId, r.priceHistId)
                        || (Objects.equals(x.priceChangeRequestId, r.priceChangeRequestId) && x.extendedSalePriceHistId == null
                            && r.applyEndAt != null && r.applyEndAt.equals(x.applyStartAt))))) {
                    withdrawOnly(x, reason, cn);
                    notes.alerts.add(alert(x.styleId, x.priceHistId, reason + ":RESTORE_OF_" + r.priceHistId, st.responsibleMdAdminUserId));
                }
            }
        }

        void withdrawOnly(PriceRow r, String reason, String cn) {
            if (mapper.withdrawRow(r.priceHistId, reason, cn, now, audit) != 1) throw new IllegalStateException("가격 이력 " + r.priceHistId + " 철회 실패");
            r.revokedAt = now;
            r.priceRevocationReasonCd = reason;
            notes.count("withdrawn_rows");
        }
    }

    // ================================================================ 캐시 (IM-144 C)

    /** 잠근 스타일의 가격 캐시를 다시 쓴다. 가격 변경 요청 완료·승인·반려·철회도 같은 계산을 쓴다 (IM-154 A) */
    public void writeCaches(StylePriceLock st, List<PriceRow> rows, LocalDateTime now) {
        PriceAudit audit = new PriceAudit();
        PriceRow list = current(rows, PriceRow::isList);
        BigDecimal listAmt = list != null ? list.listPriceAmt : st.listPriceAmt;
        PriceRow ss = current(rows, x -> x.isSale() && x.styleColorId == null);
        PriceRow styleNext = next(rows, now, x -> x.isSale() && x.styleColorId == null);

        BigDecimal lowest = null;
        int lowestRate = 0;
        for (long colorId : mapper.findStyleColorIds(st.styleId)) {
            PriceRow own = current(rows, x -> x.isSale() && Objects.equals(x.styleColorId, colorId));
            PriceRow cur = own != null ? own : ss;
            PriceRow nx = next(rows, now, x -> x.isSale() && Objects.equals(x.styleColorId, colorId));
            if (nx == null) nx = styleNext;
            Compare cmp = compareBase(rows, colorId, now);
            Map<String, Object> p = new HashMap<>();
            p.put("styleColorId", colorId);
            p.put("currentSalePriceAmt", cur == null ? null : cur.salePriceAmt);
            p.put("currentPriceHistId", cur == null ? null : cur.priceHistId);
            p.put("nextSalePriceAmt", nx == null ? null : nx.salePriceAmt);
            p.put("nextPriceApplyStartAt", nx == null ? null : nx.applyStartAt);
            p.put("comparisonBasePriceAmt", cmp == null ? null : cmp.amt());
            p.put("comparisonPeriodStartAt", cmp == null ? null : cmp.from());
            p.put("now", now);
            mapper.updateColorCache(p, audit);
            if (cur != null) {
                if (lowest == null || cur.salePriceAmt.compareTo(lowest) < 0) lowest = cur.salePriceAmt;
                if (cmp != null) lowestRate = Math.max(lowestRate, rate(cmp.amt(), cur.salePriceAmt));
            }
        }
        Map<String, Object> p = new HashMap<>();
        p.put("styleId", st.styleId);
        p.put("listPriceAmt", listAmt);
        p.put("currentSalePriceAmt", ss == null ? null : ss.salePriceAmt);
        p.put("currentPriceHistId", ss == null ? null : ss.priceHistId);
        p.put("currentPriceApplyEndAt", ss == null ? null : ss.applyEndAt);
        p.put("currentDiscountRt", ss == null || listAmt == null ? null : rate(listAmt, ss.salePriceAmt));
        p.put("lowestSalePriceAmt", lowest != null ? lowest : ss == null ? null : ss.salePriceAmt);
        p.put("maxDisplayDiscountRt", lowestRate);
        p.put("nextSalePriceAmt", styleNext == null ? null : styleNext.salePriceAmt);
        p.put("nextPriceApplyStartAt", styleNext == null ? null : styleNext.applyStartAt);
        p.put("now", now);
        mapper.updateStyleCache(p, audit);

        for (long skuId : mapper.findSkuIds(st.styleId)) {
            PriceRow cur = current(rows, x -> x.isExtra() && Objects.equals(x.skuId, skuId));
            PriceRow nx = next(rows, now, x -> x.isExtra() && Objects.equals(x.skuId, skuId));
            mapper.updateSkuCache(skuId, cur == null ? BigDecimal.ZERO : cur.extraPriceAmt, cur == null ? null : cur.priceHistId,
                    nx == null ? null : nx.extraPriceAmt, nx == null ? null : nx.applyStartAt, now, audit);
        }
    }

    /** 비교 기준가와 그 기간 시작 (PC-320 A) */
    record Compare(BigDecimal amt, LocalDateTime from) {}

    /**
     * 컬러 표시 가격의 실제 반영 구간(APPLIED_AT ~ ENDED_AT)으로 시간선을 만든다. 컬러 행이 있으면 컬러 행, 없으면 스타일 전체 행 (PC-119 A).
     * 지금 표시 가격이 시작된 시각 S 전 20일 안에 표시된 가장 낮은 판매가와 S − 20일. S 전 표시 가격이 없으면 NULL (PC-320 A)
     */
    static Compare compareBase(List<PriceRow> rows, long colorId, LocalDateTime now) {
        Segs s = segments(rows, colorId, now);
        if (s == null) return null;
        LocalDateTime from = s.start.minusDays(COMPARE_DAYS);
        BigDecimal min = null;
        for (Seg g : s.before) {
            if (g.row == null || !g.end.isAfter(from)) continue;
            if (min == null || g.row.salePriceAmt.compareTo(min) < 0) min = g.row.salePriceAmt;
        }
        return min == null ? null : new Compare(min, from);
    }

    record Seg(LocalDateTime start, LocalDateTime end, PriceRow row) {}

    record Segs(LocalDateTime start, List<Seg> before) {}

    private static Segs segments(List<PriceRow> rows, long colorId, LocalDateTime now) {
        List<PriceRow> src = rows.stream().filter(x -> x.isSale() && x.appliedAt != null
                && (x.styleColorId == null || x.styleColorId == colorId)).toList();
        TreeSet<LocalDateTime> bp = new TreeSet<>();
        for (PriceRow r : src) {
            if (!r.appliedAt.isAfter(now)) bp.add(r.appliedAt);
            if (r.endedAt != null && !r.endedAt.isAfter(now)) bp.add(r.endedAt);
        }
        if (displayed(src, colorId, now) == null) return null;
        bp.add(now);
        List<LocalDateTime> pts = new ArrayList<>(bp);
        List<Seg> segs = new ArrayList<>();
        for (int i = 0; i < pts.size(); i++) {
            LocalDateTime a = pts.get(i);
            LocalDateTime b = i + 1 < pts.size() ? pts.get(i + 1) : now;
            if (!b.isAfter(a) && i + 1 < pts.size()) continue;   // 길이 0인 중간 구간
            PriceRow r = displayed(src, colorId, a);
            if (!segs.isEmpty() && segs.getLast().row == r) segs.set(segs.size() - 1, new Seg(segs.getLast().start, b, r));
            else segs.add(new Seg(a, b, r));
        }
        Seg last = segs.getLast();
        return new Segs(last.start, segs.subList(0, segs.size() - 1));
    }

    private static PriceRow displayed(List<PriceRow> src, long colorId, LocalDateTime t) {
        Predicate<PriceRow> at = x -> !x.appliedAt.isAfter(t) && (x.endedAt == null || t.isBefore(x.endedAt));
        Comparator<PriceRow> latest = Comparator.comparing((PriceRow x) -> x.appliedAt).thenComparing(x -> x.priceHistId);
        return src.stream().filter(x -> x.styleColorId != null && x.styleColorId == colorId).filter(at).max(latest)
                .orElseGet(() -> src.stream().filter(x -> x.styleColorId == null).filter(at).max(latest).orElse(null));
    }

    // ================================================================ 결재 기한 경과

    @Scheduled(fixedDelayString = "${shop.batch.schedule.prd-price-approval-expiry:PT10M}", initialDelayString = "PT55S")
    @BatchJob(EXPIRY_JOB)
    public BatchRunRow expireApprovals() {
        return runner.run(EXPIRY_JOB, ctx -> {
            long after = 0;
            while (true) {
                List<PendingApproval> page = mapper.findPendingApprovals(after, ctx.pageSize());
                if (page.isEmpty()) break;
                List<Long> due = page.stream().filter(p -> p.dueAt() != null && !p.dueAt().isAfter(ctx.now())).map(p -> p.priceChangeRequestId).toList();
                ctx.each(due, id -> "REQUEST:" + id, id -> {
                    Notes n = new Notes();
                    Outcome o = tx.execute(s -> expireOne(id, ctx.now(), n));
                    n.alerts.forEach(a -> ctx.note("md_alerts", a));
                    n.counts.forEach((k, v) -> { for (int i = 0; i < v; i++) ctx.count(k); });
                    return o;
                });
                after = page.getLast().priceChangeRequestId;
                if (page.size() < ctx.pageSize()) break;
            }
        });
    }

    Outcome expireOne(long requestId, LocalDateTime now, Notes notes) {
        mapper.lockRequestStyles(requestId);   // 반영 배치와 같은 잠금 순서: 스타일 → 요청
        PendingApproval p = mapper.lockPendingApproval(requestId);
        if (p == null || p.dueAt() == null || p.dueAt().isAfter(now)) return Outcome.SKIPPED;   // 그사이 결재되거나 기한이 늦춰짐
        PriceAudit audit = new PriceAudit();
        if (mapper.expireRequest(requestId, now, audit) != 1) return Outcome.SKIPPED;
        List<Long> own = mapper.findWaitingRowIds(requestId);
        for (long id : own) {
            if (mapper.withdrawRow(id, APPROVAL_EXPIRED, null, now, audit) != 1) throw new IllegalStateException("가격 이력 " + id + " 철회 실패");
            notes.count("withdrawn_rows");
        }
        // 이 요청의 특가를 연장한 다른 요청의 반영 전 복귀 행도 같은 사유로 (PC-293 A)
        if (!own.isEmpty())
            for (long id : mapper.findExtensionRestoreIds(own)) {
                if (mapper.withdrawRow(id, APPROVAL_EXPIRED, null, now, audit) != 1) throw new IllegalStateException("가격 이력 " + id + " 철회 실패");
                notes.count("withdrawn_extension_restores");
            }
        int ends = mapper.withdrawEndChanges(requestId, now, audit);
        for (int i = 0; i < ends; i++) notes.count("withdrawn_end_changes");
        notes.count("expired_requests");
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("priceChangeRequestId", requestId);
        a.put("reason", APPROVAL_EXPIRED);
        a.put("requestedByAdminUserId", p.requestedByAdminUserId);
        notes.alerts.add(a);
        log.warn("가격 변경 요청 결재 기한 경과: {}", a);
        return Outcome.SUCCESS;
    }

    // ================================================================ 도우미

    /** 반영됐고 끝나지 않은 행 중 가장 늦게 반영된 행 */
    static PriceRow current(List<PriceRow> rows, Predicate<PriceRow> f) {
        return rows.stream().filter(PriceRow::active).filter(f)
                .max(Comparator.comparing((PriceRow x) -> x.appliedAt).thenComparing(x -> x.priceHistId)).orElse(null);
    }

    /** 다음 예약: 반영 전·철회 안 됨·반영할 수 있는 요청의 가장 가까운 미래 행 */
    static PriceRow next(List<PriceRow> rows, LocalDateTime now, Predicate<PriceRow> f) {
        return rows.stream().filter(x -> x.waiting() && x.reflectable() && x.applyStartAt.isAfter(now)).filter(f)
                .min(Comparator.comparing((PriceRow x) -> x.applyStartAt).thenComparing(x -> x.priceHistId)).orElse(null);
    }

    private static List<PriceRow> sorted(List<PriceRow> rows, Predicate<PriceRow> f) {
        return rows.stream().filter(f).sorted(Comparator.comparing((PriceRow x) -> x.applyStartAt).thenComparing(x -> x.priceHistId)).toList();
    }

    /** 할인율 (%) 내림, 0 미만은 0 */
    static int rate(BigDecimal base, BigDecimal price) {
        if (base == null || price == null || base.signum() <= 0 || price.compareTo(base) >= 0) return 0;
        return base.subtract(price).multiply(HUNDRED).divide(base, 0, RoundingMode.FLOOR).intValue();
    }

    /** 판매가 < 정가 × (1 − 한도/100), 나눗셈 없이 */
    static boolean overLimit(BigDecimal sale, BigDecimal list, int limit) {
        return sale.multiply(HUNDRED).compareTo(list.multiply(BigDecimal.valueOf(100L - limit))) < 0;
    }

    private static JsonNode basis(String json, long styleId) {
        if (json == null || json.isBlank()) return null;
        for (JsonNode e : JSON.readTree(json))
            if (e.path("스타일 ID").asLong() == styleId) return e;
        return null;
    }

    private static Map<String, Object> alert(long styleId, long priceHistId, String reason, Number mdAdminId) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("styleId", styleId);
        a.put("priceHistId", priceHistId);
        a.put("reason", reason);
        a.put("mdAdminId", mdAdminId == null ? null : mdAdminId.longValue());
        return a;
    }

    private static long num(Object o) {
        return ((Number) o).longValue();
    }
}
