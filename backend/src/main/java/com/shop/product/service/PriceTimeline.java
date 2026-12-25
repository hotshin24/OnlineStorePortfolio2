package com.shop.product.service;

import com.shop.product.domain.PriceRow;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * 한 스타일의 앞으로의 정가·판매가 시간선 (요청 완료·승인·철회 판정, IM-147 A~IM-155 A).
 * 살아 있는 행은 반영 중(끝나지 않음)이거나, 반영 전·미철회이고 요청이 요청 완료이며 결재가 불필요·승인·결재 대기인 행이다
 * ("반영 중·예약·결재 대기, 다른 요청 포함", PC-268 A·PC-287 A). 반영 중 행은 실제 반영 일시, 예약 행은 적용 시작 일시부터 효력으로 본다.
 */
final class PriceTimeline {

    final List<PriceRow> live;
    final List<Long> colorIds;
    final BigDecimal cacheList;
    final LocalDateTime now;

    /** 할인 한도가 끝나는 때. 그 뒤까지 이어지는 할인을 다른 한도로도 보려고 판정 시각에 넣는다 (STB-123) */
    final LocalDateTime limitEndAt;

    PriceTimeline(List<PriceRow> rows, List<Long> colorIds, BigDecimal cacheList, LocalDateTime now) {
        this(rows, colorIds, cacheList, now, null);
    }

    PriceTimeline(List<PriceRow> rows, List<Long> colorIds, BigDecimal cacheList, LocalDateTime now, LocalDateTime limitEndAt) {
        this.limitEndAt = limitEndAt;
        List<PriceRow> alive = rows.stream().filter(PriceTimeline::live).toList();
        this.live = alive.stream().filter(x -> !willBeSuperseded(alive, x)).toList();
        this.colorIds = colorIds;
        this.cacheList = cacheList;
        this.now = now;
    }

    static boolean live(PriceRow r) {
        if (r.revokedAt != null || r.endedAt != null) return false;
        if (r.appliedAt != null) return true;
        return "REQUESTED".equals(r.requestStatusCd)
                && List.of("NOT_REQUIRED", "APPROVED", "PENDING").contains(r.approvalStatusCd);
    }

    /** 스타일 전체 복귀 행의 원래 특가. 연장·종료 변경으로 만든 복귀 행은 대상 특가를 직접 가리킨다. 복귀 행이 아니거나 못 찾으면 null */
    static PriceRow saleOf(List<PriceRow> rows, PriceRow restore) {
        if (!restoreRow(restore)) return null;
        return rows.stream().filter(s -> s.isSale() && s.styleColorId == null && !"RESTORE".equals(s.priceChangeReasonCd))
                .filter(s -> restore.extendedSalePriceHistId != null ? restore.extendedSalePriceHistId.equals(s.priceHistId)
                        : Objects.equals(s.priceChangeRequestId, restore.priceChangeRequestId) && restore.applyStartAt.equals(s.applyEndAt))
                .findFirst().orElse(null);
    }

    private static boolean restoreRow(PriceRow x) {
        return x.isSale() && x.styleColorId == null && "RESTORE".equals(x.priceChangeReasonCd);
    }

    /** 새 스타일 전체 판매가 r이 복귀 예약 restore의 시작 시각까지 이어지는가. 배치가 밀려 늦게 반영했어도 예약한 시작으로 본다. 복귀 행끼리는 보지 않는다 (STB-80) */
    static boolean outlives(PriceRow r, PriceRow restore) {
        return r.isSale() && r.styleColorId == null && !"RESTORE".equals(r.priceChangeReasonCd) && restoreRow(restore)
                && r.applyStartAt.isBefore(restore.applyStartAt) && (r.applyEndAt == null || !r.applyEndAt.isBefore(restore.applyStartAt));
    }

    /** 반영 때 대체로 철회될 복귀 예약: 원래 특가 뒤에 시작해 복귀 시각까지 이어지는 판매가가 있다 (STB-80) */
    private static boolean willBeSuperseded(List<PriceRow> alive, PriceRow x) {
        if (x.appliedAt != null) return false;
        PriceRow sale = saleOf(alive, x);
        return sale != null && alive.stream().anyMatch(r -> r != sale && outlives(r, x) && eff(sale).isBefore(eff(r)));
    }

    static LocalDateTime eff(PriceRow r) {
        return r.appliedAt != null ? r.appliedAt : r.applyStartAt;
    }

    private static final Comparator<PriceRow> LATEST = Comparator.comparing(PriceTimeline::eff).thenComparing(x -> x.priceHistId);

    PriceRow list(LocalDateTime t) {
        return live.stream().filter(PriceRow::isList).filter(x -> !eff(x).isAfter(t)).max(LATEST).orElse(null);
    }

    BigDecimal listAmt(LocalDateTime t) {
        PriceRow l = list(t);
        return l != null ? l.listPriceAmt : cacheList;
    }

    private PriceRow sale(LocalDateTime t, Predicate<PriceRow> f) {
        return live.stream().filter(PriceRow::isSale).filter(f)
                .filter(x -> !eff(x).isAfter(t) && (x.applyEndAt == null || t.isBefore(x.applyEndAt))).max(LATEST).orElse(null);
    }

    PriceRow styleSale(LocalDateTime t) {
        return sale(t, x -> x.styleColorId == null);
    }

    PriceRow colorSale(long colorId, LocalDateTime t) {
        PriceRow own = sale(t, x -> x.styleColorId != null && x.styleColorId == colorId);
        return own != null ? own : styleSale(t);
    }

    /** t에 화면에 보이는 판매가 행들 (스타일 전체와 컬러마다, 중복 제거) */
    Set<PriceRow> displayed(LocalDateTime t) {
        Set<PriceRow> s = new LinkedHashSet<>();
        PriceRow ss = styleSale(t);
        if (ss != null) s.add(ss);
        for (long c : colorIds) {
            PriceRow x = colorSale(c, t);
            if (x != null) s.add(x);
        }
        return s;
    }

    /** [from, to) 안의 판정 시각: from과 그 사이 행의 시작·종료 */
    List<LocalDateTime> points(LocalDateTime from, LocalDateTime to) {
        TreeSet<LocalDateTime> p = new TreeSet<>();
        p.add(from);
        for (PriceRow r : live) {
            LocalDateTime[] ts = {eff(r), r.applyEndAt};
            for (LocalDateTime x : ts)
                if (x != null && x.isAfter(from) && (to == null || x.isBefore(to))) p.add(x);
        }
        if (limitEndAt != null && limitEndAt.isAfter(from) && (to == null || limitEndAt.isBefore(to))) p.add(limitEndAt);
        return new ArrayList<>(p);
    }

    /** 판매가 > 정가인 판매가 행 (지금부터): 화면에 보이는 행과, 반영 전 판매가 행의 자기 기간 */
    Set<PriceRow> saleAboveList() {
        Set<PriceRow> bad = new LinkedHashSet<>();
        for (LocalDateTime t : points(now, null)) {
            BigDecimal l = listAmt(t);
            if (l == null) continue;
            for (PriceRow s : displayed(t)) if (s.salePriceAmt.compareTo(l) > 0) bad.add(s);
        }
        for (PriceRow r : live) {
            if (!r.isSale() || r.appliedAt != null) continue;
            LocalDateTime from = r.applyStartAt.isAfter(now) ? r.applyStartAt : now;
            for (LocalDateTime t : points(from, r.applyEndAt)) {
                BigDecimal l = listAmt(t);
                if (l != null && r.salePriceAmt.compareTo(l) > 0) bad.add(r);
            }
        }
        return bad;
    }

    /** 할인율 근거 한 쌍: 판매가 행과 그때의 정가 (정가 행이 없으면 스타일 캐시 정가, 행 ID NULL), at = 그 판정 시각 */
    record Pair(PriceRow sale, PriceRow list, BigDecimal listAmt, LocalDateTime at) {
        /** this가 o보다 할인율이 크면 true (나눗셈 없이: s1 × l2 < s2 × l1) */
        boolean deeper(Pair o) {
            return sale.salePriceAmt.multiply(o.listAmt).compareTo(o.sale.salePriceAmt.multiply(listAmt)) < 0;
        }
    }

    /**
     * 요청 행의 가장 큰 할인율 쌍 (PC-275 A, PC-268 A). 판매가 행은 자기 기간 동안의 정가로, 정가 행은 자기가 유효한 동안 보이는 판매가 행으로 센다.
     * 정가·판매가 쌍이 없으면(추가 금액만) NULL
     */
    Pair maxPair(List<PriceRow> requestRows) {
        return deepest(pairs(requestRows));
    }

    static Pair deepest(List<Pair> pairs) {
        Pair best = null;
        for (Pair p : pairs) if (best == null || p.deeper(best)) best = p;
        return best;
    }

    /** 요청 행이 만드는 모든 (판매가, 그때의 정가) 쌍 */
    List<Pair> pairs(List<PriceRow> requestRows) {
        List<Pair> out = new ArrayList<>();
        for (PriceRow r : requestRows) {
            if (!live.contains(r)) continue;
            LocalDateTime from = eff(r).isAfter(now) ? eff(r) : now;
            if (r.isSale()) {
                for (LocalDateTime t : points(from, r.applyEndAt)) add(out, r, t);
            } else if (r.isList()) {
                for (LocalDateTime t : points(from, null)) {
                    if (list(t) != r) continue;
                    for (PriceRow s : displayed(t)) add(out, s, t);
                }
            }
        }
        return out;
    }

    private void add(List<Pair> out, PriceRow sale, LocalDateTime t) {
        BigDecimal l = listAmt(t);
        if (l != null) out.add(new Pair(sale, list(t), l, t));
    }

    /**
     * 연장 구간 [from, to) 동안 이 판매가 행의 가장 큰 할인율 쌍 (종료 변경 연장 행·스타일 전체 특가 연장, PC-189 A, PC-281 A).
     * 판매가 행의 지금 종료와 상관없이 구간의 판정 시각마다 그때 정가와 짝짓는다. 정가가 없으면 NULL
     */
    Pair pairOver(PriceRow sale, LocalDateTime from, LocalDateTime to) {
        return deepest(pairsOver(sale, from, to));
    }

    List<Pair> pairsOver(PriceRow sale, LocalDateTime from, LocalDateTime to) {
        List<Pair> out = new ArrayList<>();
        for (LocalDateTime t : points(from, to)) add(out, sale, t);
        return out;
    }

    /** 연장 구간 [from, to) 중 판매가가 그때 정가보다 높아지는 시각이 있으면 true (PC-5 A) */
    boolean saleAboveListOver(PriceRow sale, LocalDateTime from, LocalDateTime to) {
        for (LocalDateTime t : points(from, to)) {
            BigDecimal l = listAmt(t);
            if (l != null && sale.salePriceAmt.compareTo(l) > 0) return true;
        }
        return false;
    }

    /** 스타일 전체 판매가에서 t에 보일 행 (복귀 대상 찾기, 제외할 행 빼고) */
    PriceRow styleSaleExcluding(LocalDateTime t, Set<Long> excluded) {
        return sale(t, x -> x.styleColorId == null && !excluded.contains(x.priceHistId));
    }

    static boolean overlaps(PriceRow a, LocalDateTime s, LocalDateTime e) {
        return (e == null || a.applyStartAt.isBefore(e)) && (a.applyEndAt == null || s.isBefore(a.applyEndAt));
    }

    static boolean sameScope(PriceRow a, Long colorId) {
        return Objects.equals(a.styleColorId, colorId);
    }
}
