package com.shop.product.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.domain.DiscountLimitChangeRow;
import com.shop.product.domain.PriceRow;
import com.shop.product.domain.StylePriceLock;
import com.shop.product.mapper.DiscountLimitMapper;
import com.shop.product.mapper.PriceBatchMapper;
import com.shop.product.service.PriceTimeline.Pair;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 상품별 할인 한도를 바꾸는 유일한 창구 (STB-123, 할인한도-1 B, 2 수정 B, 3 B, 5 수정 B, 표 A).
 * 늘리는 변경은 요청만 하고 다른 결재 권한자가 승인해야 적용된다. 줄이는 변경은 결재 권한자가 바로 적용한다.
 * 가격 요청·반영과 같은 차례(SKU → 스타일 → 가격 행)로 잠가 한 스타일의 한도 변경과 가격 반영은 하나씩 처리된다.
 * 이미 만든 주문은 건드리지 않는다. 진행 중 할인은 끝날 때까지 이어지고, 예약 할인은 적용하는 때에 가격 반영 배치가 지금 한도로 다시 본다.
 */
@Service
public class DiscountLimitService {

    static final Set<String> REASONS = Set.of("SEASON_OFF", "STOCK_CLEARANCE", "PROMOTION", "MARGIN_PROTECTION", "INPUT_CORRECTION", "OTHER");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** limitRt가 비면 회사 기본으로 되돌린다. seenLimitRt와 seenEndAt은 화면에서 본 지금 값 */
    public record ChangeInput(Integer limitRt, LocalDateTime endAt, String reasonCd, String reasonCn, Integer seenLimitRt, LocalDateTime seenEndAt) {}

    /** 새 한도를 넘는 할인 하나 */
    public record OverItem(long priceHistId, Long styleColorId, BigDecimal salePriceAmt, BigDecimal discountRt, int limitRt, LocalDateTime startAt, LocalDateTime endAt, boolean running) {}

    public record Impact(String directionCd, int beforeEffectiveRt, int afterEffectiveRt, int basisRt, List<OverItem> items) {}

    public record Changed(long id, String directionCd, String statusCd, Impact impact) {}

    /** ended: 정한 한도의 끝나는 때가 지나 지금은 회사 기본을 쓴다 */
    public record State(long styleId, String styleNo, Integer limitRt, LocalDateTime endAt, boolean ended, int effectiveRt, int companyDefaultRt, int basisRt, List<Map<String, Object>> history) {}

    private final DiscountLimitMapper mapper;
    private final PriceBatchMapper locks;
    private final PriceBatchService batch;
    private final ProductChangeLog changeLog;
    private final Clock clock;

    public DiscountLimitService(DiscountLimitMapper mapper, PriceBatchMapper locks, PriceBatchService batch, ProductChangeLog changeLog, Clock clock) {
        this.mapper = mapper;
        this.locks = locks;
        this.batch = batch;
        this.changeLog = changeLog;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public State state(long styleId) {
        LocalDateTime now = LocalDateTime.now(clock);
        Map<String, Object> s = mapper.findStyle(styleId);
        if (s == null) throw notFound("상품이 없습니다: " + styleId);
        StylePriceLock st = new StylePriceLock();
        st.styleId = styleId;
        st.discountLimitRt = s.get("limitRt") == null ? null : ((Number) s.get("limitRt")).intValue();
        st.discountLimitApplyEndAt = (LocalDateTime) s.get("endAt");
        DiscountLimit l = batch.limitOf(st);
        return new State(styleId, (String) s.get("styleNo"), l.styleRt(), l.endAt(), l.styleRt() != null && !l.styleOwn(now), l.at(now), l.companyRt(), l.basisAt(now), mapper.findHistory(styleId));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> pending(long adminId) { return mapper.findPendingList(adminId, LocalDateTime.now(clock)); }

    /** 저장하지 않고 방향과 영향만 본다 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Impact preview(long styleId, ChangeInput in) {
        LocalDateTime now = LocalDateTime.now(clock);
        Locked k = lock(styleId);
        validate(k, in, now, false);
        return impact(k, in, now);
    }

    /** 늘리면 승인 대기로, 줄이면 바로 적용. canDecide: 이 관리자에게 가격 결재 권한이 있음 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Changed change(long adminId, boolean canDecide, long styleId, ChangeInput in) {
        LocalDateTime now = LocalDateTime.now(clock);
        Locked k = lock(styleId);
        validate(k, in, now, true);
        Impact im = impact(k, in, now);
        boolean expand = "EXPAND".equals(im.directionCd());
        if (!expand && !canDecide) throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "한도를 줄이는 변경은 바로 적용되어 가격 결재 권한이 필요합니다.");
        if (expand && mapper.countPending(styleId) > 0) throw conflict("승인을 기다리는 한도 변경이 이미 있습니다. 먼저 결정하거나 철회하세요.");
        DiscountLimitChangeRow r = new DiscountLimitChangeRow();
        r.styleId = styleId;
        r.changeRequestSn = mapper.maxSn(styleId) + 1;
        r.previousChangeRequestId = mapper.findApplied(styleId).stream().findFirst().map(DiscountLimitMapper.AppliedChange::discountLimitChangeRequestId).orElse(null);
        r.limitChangeDirectionCd = im.directionCd();
        r.limitChangeStatusCd = expand ? "PENDING" : "APPLIED";
        r.beforeDiscountLimitRt = k.lim.styleRt();
        r.beforeLimitApplyEndAt = k.lim.endAt();
        r.beforeEffectiveLimitRt = im.beforeEffectiveRt();
        r.afterDiscountLimitRt = in.limitRt();
        r.afterLimitApplyEndAt = in.endAt();
        r.afterEffectiveLimitRt = im.afterEffectiveRt();
        r.companyDefaultLimitRt = k.lim.companyRt();
        r.specialDiscountBasisLimitRt = im.basisRt();
        r.limitChangeReasonCd = in.reasonCd();
        r.limitChangeReasonCn = in.reasonCn().strip();
        r.requestedByAdminUserId = adminId;
        r.requestedAt = now;
        r.appliedAt = expand ? null : now;
        fill(r, im, now);
        mapper.insert(r);
        if (!expand) apply(adminId, r, now);
        return new Changed(r.discountLimitChangeRequestId, r.limitChangeDirectionCd, r.limitChangeStatusCd, im);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Changed approve(long adminId, long id, String comment) {
        LocalDateTime now = LocalDateTime.now(clock);
        Locked k = lock(styleOf(id));
        DiscountLimitChangeRow r = pendingRow(id);
        requireOther(r, adminId);
        ChangeInput in = new ChangeInput(r.afterDiscountLimitRt, r.afterLimitApplyEndAt, r.limitChangeReasonCd, r.limitChangeReasonCn, null, null);
        if (!Objects.equals(k.lim.styleRt(), r.beforeDiscountLimitRt) || !Objects.equals(k.lim.endAt(), r.beforeLimitApplyEndAt)
                || k.lim.at(now) != r.beforeEffectiveLimitRt || k.lim.companyRt() != r.companyDefaultLimitRt)
            throw conflict("요청한 뒤 한도가 바뀌었습니다. 요청을 철회하거나 반려하고 지금 한도로 다시 요청하세요.");
        if (in.endAt() != null && !in.endAt().isAfter(now)) throw conflict("요청한 한도의 끝나는 때가 이미 지났습니다. 반려하고 다시 요청하세요.");
        Impact im = impact(k, in, now);
        r.limitChangeStatusCd = "APPLIED";
        r.decidedByAdminUserId = adminId;
        r.decidedAt = now;
        r.decisionCommentCn = comment(comment, false);
        r.appliedAt = now;
        fill(r, im, now);
        decide(r);
        apply(adminId, r, now);
        return new Changed(id, r.limitChangeDirectionCd, "APPLIED", im);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void reject(long adminId, long id, String comment) {
        lock(styleOf(id));
        DiscountLimitChangeRow r = pendingRow(id);
        requireOther(r, adminId);
        r.limitChangeStatusCd = "REJECTED";
        r.decidedByAdminUserId = adminId;
        r.decidedAt = LocalDateTime.now(clock);
        r.decisionCommentCn = comment(comment, true);
        decide(r);
    }

    /** 요청한 사람만 거둘 수 있다 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void revoke(long adminId, long id) {
        lock(styleOf(id));
        DiscountLimitChangeRow r = pendingRow(id);
        if (r.requestedByAdminUserId != adminId) throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "요청한 관리자만 철회할 수 있습니다.");
        r.limitChangeStatusCd = "REVOKED";
        r.revokedAt = LocalDateTime.now(clock);
        decide(r);
    }

    /** 요청의 스타일 (담당 브랜드 검사용) */
    public long styleOf(long id) {
        DiscountLimitChangeRow r = mapper.find(id);
        if (r == null) throw notFound("한도 변경 요청이 없습니다: " + id);
        return r.styleId;
    }

    // ---------------------------------------------------------------- 도우미

    private record Locked(StylePriceLock st, List<PriceRow> rows, List<Long> colorIds, DiscountLimit lim) {}

    private Locked lock(long styleId) {
        locks.lockStyleSkus(styleId);
        StylePriceLock st = locks.lockStyle(styleId);
        if (st == null) throw notFound("상품이 없습니다: " + styleId);
        return new Locked(st, locks.lockStyleRows(styleId), locks.findStyleColorIds(styleId), batch.limitOf(st));
    }

    private DiscountLimitChangeRow pendingRow(long id) {
        DiscountLimitChangeRow r = mapper.find(id);
        if (!"PENDING".equals(r.limitChangeStatusCd)) throw conflict("이미 결정되었거나 철회된 요청입니다.");
        return r;
    }

    private static void requireOther(DiscountLimitChangeRow r, long adminId) {
        if (r.requestedByAdminUserId == adminId) throw new BusinessException(ErrorCode.DISCOUNT_LIMIT_SELF_APPROVAL, "자기가 요청한 한도 변경은 결정할 수 없습니다.");
    }

    private static void validate(Locked k, ChangeInput in, LocalDateTime now, boolean save) {
        if (in.limitRt() != null && (in.limitRt() < 0 || in.limitRt() > 99)) throw invalid("한도는 0~99%입니다.");
        if (in.endAt() != null && in.limitRt() == null) throw invalid("회사 기본으로 되돌릴 때는 끝나는 때를 정하지 않습니다.");
        if (in.endAt() != null && !in.endAt().isAfter(now)) throw invalid("끝나는 때는 지금보다 뒤여야 합니다.");
        if (Objects.equals(in.limitRt(), k.lim.styleRt()) && Objects.equals(in.endAt(), k.lim.endAt())) throw invalid("지금 한도와 같습니다.");
        if (!save) return;
        if (in.reasonCd() == null || !REASONS.contains(in.reasonCd())) throw invalid("변경 사유가 잘못됐습니다: " + in.reasonCd());
        if (in.reasonCn() == null || in.reasonCn().isBlank() || in.reasonCn().strip().length() > 334) throw invalid("상세 사유는 1~334자로 꼭 적습니다.");
        if (!Objects.equals(in.seenLimitRt(), k.lim.styleRt()) || !Objects.equals(in.seenEndAt(), k.lim.endAt())) throw conflict("화면을 연 뒤 한도가 바뀌었습니다. 새로 고친 뒤 다시 하세요.");
    }

    /** 방향, 기준, 새 한도를 넘는 할인. 어느 때라도 한도가 커지면 늘림이다 */
    private static Impact impact(Locked k, ChangeInput in, LocalDateTime now) {
        DiscountLimit after = k.lim.with(in.limitRt(), in.endAt());
        boolean expand = Stream.of(now, k.lim.endAt(), in.endAt()).filter(t -> t != null && !t.isBefore(now)).anyMatch(t -> after.at(t) > k.lim.at(t));
        // 기준은 처음 한도에서 내려가기만 한다. 승인 없이 줄이는 것으로 기준을 올릴 수 없다. 늘릴 때는 지금 실제 한도보다 크지 않다
        int first = k.lim.basisRt() == null ? k.lim.at(now) : k.lim.basisRt();
        int basis = expand ? Math.min(first, k.lim.at(now)) : first;
        PriceTimeline tl = new PriceTimeline(k.rows, k.colorIds, k.st.listPriceAmt, now, after.endAt());
        List<OverItem> items = new ArrayList<>();
        for (PriceRow r : tl.live) {
            if (!r.isSale() || "RESTORE".equals(r.priceChangeReasonCd)) continue;
            LocalDateTime from = PriceTimeline.eff(r).isAfter(now) ? PriceTimeline.eff(r) : now;
            if (r.applyEndAt != null && !r.applyEndAt.isAfter(from)) continue;
            Pair p = after.judge(tl.pairsOver(r, from, r.applyEndAt)).over();
            if (p != null) items.add(new OverItem(r.priceHistId, r.styleColorId, r.salePriceAmt,
                    p.listAmt().subtract(r.salePriceAmt).multiply(BigDecimal.valueOf(100)).divide(p.listAmt(), 2, RoundingMode.HALF_UP), after.at(p.at()), r.applyStartAt, r.applyEndAt, r.appliedAt != null));
        }
        return new Impact(expand ? "EXPAND" : "REDUCE", k.lim.at(now), after.at(now), basis, items);
    }

    private static void fill(DiscountLimitChangeRow r, Impact im, LocalDateTime now) {
        r.runningOverLimitCnt = (int) im.items().stream().filter(OverItem::running).count();
        r.reservedOverLimitCnt = im.items().size() - r.runningOverLimitCnt;
        r.impactJson = im.items().isEmpty() ? null : JSON.writeValueAsString(im.items().stream().limit(100).map(i -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("priceHistId", i.priceHistId());
            m.put("discountRt", i.discountRt());
            m.put("startAt", String.valueOf(i.startAt()));
            m.put("endAt", i.endAt() == null ? null : i.endAt().toString());
            m.put("running", i.running());
            return m;
        }).toList());
        r.impactCheckedAt = now;
    }

    private void apply(long adminId, DiscountLimitChangeRow r, LocalDateTime now) {
        if (mapper.updateStyleLimit(r.styleId, r.afterDiscountLimitRt, r.afterLimitApplyEndAt, String.valueOf(adminId), now) != 1) throw new IllegalStateException("한도를 바꾸지 못함: 스타일 " + r.styleId);
        changeLog.discountLimit(r.styleId, r.beforeDiscountLimitRt, r.beforeLimitApplyEndAt, r.afterDiscountLimitRt, r.afterLimitApplyEndAt);
    }

    private void decide(DiscountLimitChangeRow r) {
        if (mapper.decide(r) != 1) throw conflict("이미 결정되었거나 철회된 요청입니다.");
    }

    private static String comment(String s, boolean required) {
        if (s == null || s.isBlank()) {
            if (required) throw invalid("반려 의견은 꼭 적습니다.");
            return null;
        }
        if (s.strip().length() > 334) throw invalid("의견은 334자 이내입니다.");
        return s.strip();
    }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.DISCOUNT_LIMIT_INVALID, m); }

    private static BusinessException conflict(String m) { return new BusinessException(ErrorCode.DISCOUNT_LIMIT_CONFLICT, m); }

    private static BusinessException notFound(String m) { return new BusinessException(ErrorCode.DISCOUNT_LIMIT_NOT_FOUND, m); }
}
