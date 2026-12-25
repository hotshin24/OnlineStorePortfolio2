package com.shop.product.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.ProductPolicy;
import com.shop.product.domain.PendingApproval;
import com.shop.product.domain.PriceAudit;
import com.shop.product.domain.PriceApplyEndChangeRow;
import com.shop.product.domain.PriceHistInsert;
import com.shop.product.domain.PriceRequestRow;
import com.shop.product.domain.PriceRow;
import com.shop.product.domain.StylePriceLock;
import com.shop.product.mapper.PriceBatchMapper;
import com.shop.product.mapper.PriceChangeMapper;
import com.shop.product.service.PriceTimeline.Pair;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 관리자 가격 변경 요청·결재 (구현 결정 IM-147 A~IM-157 A, 상품 정책명세 "가격 변경과 예약"·"가격 결재").
 * <ul>
 *   <li>요청 생성 = 요청 완료 한 번 (IM-148 A): 정가, 스타일 전체 판매가(종료가 있으면 복귀 행 자동 생성, PC-49 A), 컬러 특가(복귀 행 없음, PC-119 A),
 *       SKU 추가 금액. 엑셀 업로드는 이번 범위 밖 (IM-147 A).</li>
 *   <li>종료 변경 (IM-158 A~IM-165 A): 컬러 특가는 종료 변경 행(처음 종료 정하기·연장·앞당기기), 스타일 전체 특가는 연장만 새 복귀 행으로.
 *       결재가 필요 없으면 요청 완료 트랜잭션, 필요하면 승인 트랜잭션에서 반영한다 (PC-66 A, PC-277 A).</li>
 *   <li>모든 변경 트랜잭션은 스타일마다 SKU → 스타일 → 가격 행 순으로 잠그고(스타일 ID 순, 그다음 요청 행), 끝에 반영 배치와 같은 캐시 계산을 쓴다 (IM-154 A).</li>
 * </ul>
 * 권한·브랜드 범위 검사는 컨트롤러가 한다 (IM-149 재확인 A).
 */
@Service
public class PriceChangeService {

    static final Set<String> REQUEST_REASONS = Set.of("INITIAL", "MARKDOWN", "PRICE_INCREASE", "LIST_PRICE_DECREASE", "EXTRA_PRICE_CHANGE");
    /** MD가 직접 고르는 철회 사유. 다른 변경으로 대체·결재 반려·기한 경과·자동 철회는 서버가 쓴다 (PC-52 A, PC-279 A) */
    static final Set<String> MD_WITHDRAW_REASONS = Set.of("INPUT_ERROR", "PLAN_CHANGED", "DISCOUNT_EXTENDED", "DISCOUNT_BASIS_CHANGED", "OTHER");
    static final int MAX_LINES = 500;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final PriceChangeMapper mapper;
    private final PriceBatchMapper locks;
    private final PriceBatchService batch;
    private final ProductPolicy props;
    private final Clock clock;

    private final ProductChangeLog changeLog;

    public PriceChangeService(PriceChangeMapper mapper, PriceBatchMapper locks, PriceBatchService batch, ProductPolicy props, Clock clock,
                              ProductChangeLog changeLog) {
        this.changeLog = changeLog;
        this.mapper = mapper;
        this.locks = locks;
        this.batch = batch;
        this.props = props;
        this.clock = clock;
    }

    // ================================================================ 입력·결과

    /** 가격 행 한 줄. 복귀 행은 넣지 않는다 (서버가 만든다) */
    public record Line(String priceRowTypeCd, Long styleId, Long styleColorId, Long skuId, BigDecimal amount,
                       LocalDateTime applyStartAt, LocalDateTime applyEndAt, String priceChangeReasonCd) {}

    /**
     * 종료 변경 한 줄 (IM-159 A, IM-160 A). 대상이 컬러 판매가 행이면 종료 변경 행(처음 종료 정하기·연장·앞당기기),
     * 스타일 전체 판매가 행이면 새 복귀 행을 서버가 만든다: 연장(IM-158 A)과 앞당기기·처음 종료 정하기(PC-345 A, 구현 IM-324 A·IM-325 A). 재요청 원래 행은 컬러만 (IM-162 A)
     */
    public record EndChange(Long priceHistId, LocalDateTime newApplyEndAt, String reasonCd, String reasonCn, Long retryOfEndChangeId) {}

    /** overlapChoices: 스타일 ID → EXCLUDE(이 스타일을 요청에서 뺌) 또는 WITHDRAW_EXISTING(겹치는 기존 예약 철회) (PC-58 A, IM-152 A). 종료 변경 겹침은 EXCLUDE만 (IM-161 A) */
    public record CreateInput(String title, String desc, List<Line> lines, Map<Long, String> overlapChoices, List<EndChange> endChanges) {
        public CreateInput(String title, String desc, List<Line> lines, Map<Long, String> overlapChoices) {
            this(title, desc, lines, overlapChoices, List.of());
        }
    }

    public record StyleBasis(long styleId, BigDecimal maxDiscountRt, Long salePriceHistId, Long listPriceHistId, int limitRt,
                             String limitSource, boolean overLimit, int basisLimitRt) {}

    /** 종료 변경 결과. 컬러는 종료 변경 행 ID, 스타일 전체 연장은 새 복귀 행 ID (IM-160 A) */
    public record EndChangeResult(Long priceApplyEndChangeId, long priceHistId, String applyEndChangeTypeCd, String statusCd, String failureReasonCd,
                                  Long restorePriceHistId) {}

    public record Created(String requestNo, String approvalStatusCd, boolean approvalRequired, int targetStyleCnt, int targetPriceRowCnt,
                          int maxRequestedDiscountRt, int overLimitStyleCnt, List<StyleBasis> styles, List<Long> priceHistIds,
                          List<Long> supersededPriceHistIds, List<EndChangeResult> endChanges) {}

    public record Decided(String requestNo, String approvalStatusCd, List<Long> withdrawnPriceHistIds, List<EndChangeResult> endChanges) {}

    public record Withdrawn(String requestNo, List<Long> withdrawnPriceHistIds) {}

    public record EndChangeWithdrawn(String requestNo, long priceApplyEndChangeId, boolean requestClosed) {}

    /** 잠근 뒤 확인한 종료 변경 한 줄 */
    private record EndPlan(EndChange in, long styleId, PriceRow target, String type, PriceRow oldRestore) {
        boolean styleWide() { return target.styleColorId == null; }
        LocalDateTime before() { return target.applyEndAt; }
        LocalDateTime after() { return in.newApplyEndAt(); }
    }

    // ================================================================ 요청 생성 (요청 완료)

    /** 대상 스타일의 브랜드 (컨트롤러의 브랜드 범위 검사용) */
    public List<Long> brandsOfStyles(Collection<Long> styleIds) {
        List<Long> ids = styleIds.stream().filter(Objects::nonNull).distinct().toList();
        return ids.isEmpty() ? List.of() : mapper.findStyleBrandIds(ids);
    }

    /** 새 요청의 브랜드: 가격 행 스타일과 종료 변경 대상 행의 스타일 */
    public List<Long> brandsOfCreate(Collection<Long> lineStyleIds, Collection<Long> endTargetHistIds) {
        List<Long> s = new ArrayList<>(lineStyleIds);
        for (Long h : endTargetHistIds) if (h != null) s.add(mapper.findHistStyleId(h));
        return brandsOfStyles(s);
    }

    /** 작업 로그의 대상 ID */
    public long requestId(String requestNo) { return mapper.findRequestByNo(requestNo).priceChangeRequestId; }

    public List<Long> brandsOfRequest(String requestNo) {
        return brandsOfStyles(mapper.findRequestStyleIds(request(requestNo).priceChangeRequestId));
    }

    public List<Long> brandsOfHist(long priceHistId) {
        Long s = mapper.findHistStyleId(priceHistId);
        if (s == null) throw new BusinessException(ErrorCode.PRICE_REQUEST_NOT_FOUND, "가격 이력 행이 없습니다.");
        return brandsOfStyles(List.of(s));
    }

    public List<Long> brandsOfEndChange(long priceApplyEndChangeId) {
        Long s = mapper.findEndChangeStyleId(priceApplyEndChangeId);
        if (s == null) throw new BusinessException(ErrorCode.PRICE_REQUEST_NOT_FOUND, "종료 변경 행이 없습니다.");
        return brandsOfStyles(List.of(s));
    }

    /**
     * READ COMMITTED (구현 IM-781 A 반영 중 찾은 결함): 잠금 조회(FOR UPDATE OF k 등)가 함께 조인한 테이블은 스냅샷으로 읽는데,
     * REPEATABLE READ면 그 스냅샷이 잠금을 기다리기 전에 잡혀 먼저 커밋된 요청의 요청 행이 안 보였다 (겹침 검사를 지나고 요청 번호가 겹침)
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Created create(long adminId, CreateInput in) {
        LocalDateTime now = LocalDateTime.now(clock);
        List<Line> inLines = in.lines() == null ? List.of() : in.lines();
        List<EndChange> inEnds = in.endChanges() == null ? List.of() : in.endChanges();
        validateInput(in.title(), in.desc(), inLines, inEnds, now);
        TreeSet<Long> styleIds = new TreeSet<>();
        inLines.forEach(l -> styleIds.add(l.styleId()));
        long[] endStyle = new long[inEnds.size()];
        for (int i = 0; i < inEnds.size(); i++) {
            Long s = mapper.findHistStyleId(inEnds.get(i).priceHistId());
            if (s == null) throw invalid("종료 변경 대상 가격 이력 행이 없습니다: " + inEnds.get(i).priceHistId());
            endStyle[i] = s;
            styleIds.add(s);
        }
        Map<Long, String> choices = in.overlapChoices() == null ? Map.of() : in.overlapChoices();
        for (Map.Entry<Long, String> e : choices.entrySet())
            if (!List.of("EXCLUDE", "WITHDRAW_EXISTING").contains(e.getValue()) || !styleIds.contains(e.getKey()))
                throw invalid("겹침 처리 선택은 요청 안 스타일의 EXCLUDE 또는 WITHDRAW_EXISTING입니다: " + e.getKey());

        // ① 잠금 (스타일 ID 순으로 SKU → 스타일 → 가격 행)
        Map<Long, Locked> locked = new LinkedHashMap<>();
        for (long s : styleIds) locked.put(s, lock(s));
        for (Line l : inLines) validateTarget(l, locked.get(l.styleId()));
        List<EndPlan> allPlans = new ArrayList<>();
        for (int i = 0; i < inEnds.size(); i++) allPlans.add(planEnd(inEnds.get(i), endStyle[i], locked.get(endStyle[i]), inLines, now));

        // ② 겹침: 선택이 없는 스타일이 기존 예약과 겹치면 409 (IM-152 A). 종료 변경 연장 구간도 (PC-186 A, IM-161 A)
        List<Map<String, Object>> conflicts = new ArrayList<>();
        Map<Long, List<PriceRow[]>> overlapByStyle = new HashMap<>();   // [기존 행]마다 겹친 입력 줄 번호는 아래에서 다시 찾음
        for (long s : styleIds) {
            for (Line l : inLines) {
                if (l.styleId() != s || !"SALE_PRICE".equals(l.priceRowTypeCd())) continue;
                for (PriceRow x : locked.get(s).rows) {
                    if (!x.isSale() || x.appliedAt != null || "RESTORE".equals(x.priceChangeReasonCd) || !PriceTimeline.live(x)) continue;
                    if (!PriceTimeline.sameScope(x, l.styleColorId()) || !PriceTimeline.overlaps(x, l.applyStartAt(), l.applyEndAt())) continue;
                    overlapByStyle.computeIfAbsent(s, k -> new ArrayList<>()).add(new PriceRow[]{x});
                    if (!choices.containsKey(s)) conflicts.add(conflict(s, l.styleColorId(), l.applyStartAt(), l.applyEndAt(), x, null));
                }
            }
            for (EndPlan p : allPlans) {
                if (p.styleId() != s || !"EXTEND".equals(p.type())) continue;
                for (PriceRow x : extensionOverlaps(locked.get(s).rows, p.target(), p.before(), p.after())) {
                    if ("WITHDRAW_EXISTING".equals(choices.get(s)))
                        throw invalid("종료 변경 연장 구간이 겹치는 스타일은 EXCLUDE만 고를 수 있습니다. 다른 예약은 먼저 철회합니다 (PC-186 A): 스타일 " + s);
                    if (!choices.containsKey(s)) conflicts.add(conflict(s, p.target().styleColorId, p.before(), p.after(), x, p.target().priceHistId));
                }
            }
        }
        if (!conflicts.isEmpty())
            throw new BusinessException(ErrorCode.PRICE_SCHEDULE_OVERLAP, "기존 가격 예약과 기간이 겹칩니다. 스타일마다 제외 또는 기존 예약 철회를 골라 다시 요청하세요.",
                    Map.of("overlaps", conflicts));
        List<Line> lines = inLines.stream().filter(l -> !"EXCLUDE".equals(choices.get(l.styleId()))).toList();
        List<EndPlan> plans = allPlans.stream().filter(p -> !"EXCLUDE".equals(choices.get(p.styleId()))).toList();
        if (lines.isEmpty() && plans.isEmpty()) throw invalid("모든 스타일을 제외해 요청할 가격 행이 없습니다.");
        styleIds.removeIf(s -> "EXCLUDE".equals(choices.get(s)));

        // ③ 요청 행 (작성 중)
        PriceRequestRow req = new PriceRequestRow();
        req.priceChangeTitleNm = in.title().strip();
        req.priceChangeDesc = in.desc() == null || in.desc().isBlank() ? null : in.desc().strip();
        req.requestedByAdminUserId = adminId;
        req.requestDefaultDiscountLimitRt = props.maxDiscountRateDefault();
        insertWithNumber(req, now);

        // ④ 가격 행과 복귀 행, 기존 예약 대체, 종료 변경
        PriceAudit audit = new PriceAudit();
        List<Long> histIds = new ArrayList<>();
        List<Long> superseded = new ArrayList<>();
        Map<Long, List<PriceApplyEndChangeRow>> colorEnds = new HashMap<>();
        List<EndChangeResult> endResults = new ArrayList<>();
        for (long s : styleIds) {
            Locked lk = locked.get(s);
            List<Line> mine = lines.stream().filter(l -> l.styleId() == s).toList();
            // 대체할 기존 예약과 그 복귀 행 (같은 저장의 복귀 행 + 연장 복귀 행, PC-291 A·PC-293 A)
            Map<Long, PriceRow> replace = new LinkedHashMap<>();
            if ("WITHDRAW_EXISTING".equals(choices.get(s)))
                for (PriceRow[] o : overlapByStyle.getOrDefault(s, List.of())) {
                    replace.put(o[0].priceHistId, o[0]);
                    for (PriceRow r : restoresOf(lk.rows, o[0])) replace.put(r.priceHistId, r);
                }
            PriceTimeline before = new PriceTimeline(lk.rows.stream().filter(r -> !replace.containsKey(r.priceHistId)).toList(), lk.colorIds, lk.st.listPriceAmt, now, lk.lim.endAt());
            int round = mapper.maxMarkdownRound(s);
            Map<Line, Long> newIds = new LinkedHashMap<>();
            for (Line l : mine) {
                PriceHistInsert h = hist(req.priceChangeRequestId, l);
                if ("MARKDOWN".equals(l.priceChangeReasonCd())) h.markdownRoundSn = ++round;
                mapper.insertHist(h);
                newIds.put(l, h.priceHistId);
                histIds.add(h.priceHistId);
            }
            // 스타일 전체 기간 한정 판매가는 종료 시각에 복귀 행 (같은 요청에 그 시각 시작 스타일 전체 판매가 행이 있으면 만들지 않음)
            for (Line l : mine) {
                if (!"SALE_PRICE".equals(l.priceRowTypeCd()) || l.styleColorId() != null || l.applyEndAt() == null) continue;
                boolean next = mine.stream().anyMatch(x -> "SALE_PRICE".equals(x.priceRowTypeCd()) && x.styleColorId() == null && l.applyEndAt().equals(x.applyStartAt()));
                if (next) continue;
                PriceRow back = before.styleSaleExcluding(l.applyEndAt(), Set.of());
                if (back == null)
                    throw invalid("스타일 " + s + " 판매가 " + l.applyEndAt() + " 종료 뒤 돌아갈 판매가가 없습니다 (가격 공백).");
                PriceHistInsert h = restoreRow(req.priceChangeRequestId, s, l.applyEndAt(), back.salePriceAmt, back.priceHistId);
                mapper.insertHist(h);
                histIds.add(h.priceHistId);
            }
            // 기존 예약 철회: 대체 행은 같은 범위(컬러)의 새 판매가 행 (PC-58 A, CK_PRD_PRICE_HIST_SUPERSEDED)
            for (PriceRow x : replace.values()) {
                Long by = mine.stream().filter(l -> "SALE_PRICE".equals(l.priceRowTypeCd()) && Objects.equals(l.styleColorId(), x.styleColorId))
                        .map(newIds::get).findFirst().orElseGet(() -> newIds.values().iterator().next());
                if (mapper.withdrawRowBy(x.priceHistId, adminId, "SUPERSEDED", null, by, now, audit) != 1)
                    throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "대체할 가격 행 " + x.priceHistId + "이 이미 반영·철회됐습니다.");
                superseded.add(x.priceHistId);
            }
            // 종료 변경: 스타일 전체 연장은 새 복귀 행(PC-281 A), 컬러는 종료 변경 행(PC-120 A)
            for (EndPlan p : plans) {
                if (p.styleId() != s) continue;
                if (p.styleWide()) {
                    BigDecimal amt;
                    long prev;
                    if ("EXTEND".equals(p.type())) {
                        Set<Long> skip = new HashSet<>();
                        skip.add(p.target().priceHistId);
                        restoresOf(lk.rows, p.target()).forEach(r -> skip.add(r.priceHistId));
                        PriceRow back = before.styleSaleExcluding(p.after(), skip);
                        amt = back != null ? back.salePriceAmt : p.oldRestore().salePriceAmt;
                        prev = back != null ? back.priceHistId : p.oldRestore().previousPriceHistId;
                    } else {
                        // 앞당기기는 대체할 복귀 행 금액 그대로, 처음 종료 정하기는 특가 시작 직전 스타일 판매가 (구현 IM-325 A)
                        PriceRow back = "SHORTEN".equals(p.type()) ? null : previousStyleSale(lk.rows, p.target());
                        if (!"SHORTEN".equals(p.type()) && back == null)
                            throw invalid("스타일 " + s + " 특가 " + p.target().priceHistId + "를 끝낸 뒤 돌아갈 판매가가 없습니다 (특가 시작 전 판매가 없음).");
                        amt = back != null ? back.salePriceAmt : p.oldRestore().salePriceAmt;
                        // 반영된 적 없는 복귀 행의 금액을 쓸 때는 그 행이 기준으로 삼은 행을 기준으로 적는다
                        prev = back == null ? p.oldRestore().previousPriceHistId : back.appliedAt == null && back.previousPriceHistId != null ? back.previousPriceHistId : back.priceHistId;
                        if (amt.compareTo(before.listAmt(p.after())) > 0)
                            throw invalid("돌아갈 판매가 " + amt + "원이 " + p.after() + " 정가보다 높습니다 (PC-5 A): 가격 이력 " + p.target().priceHistId);
                    }
                    PriceHistInsert h = restoreRow(req.priceChangeRequestId, s, p.after(), amt, prev);
                    h.extendedSalePriceHistId = p.target().priceHistId;
                    h.replacedRestorePriceHistId = p.oldRestore() == null ? null : p.oldRestore().priceHistId;
                    mapper.insertHist(h);
                    histIds.add(h.priceHistId);
                    endResults.add(new EndChangeResult(null, p.target().priceHistId, p.type(), "PENDING", null, h.priceHistId));
                    continue;
                }
                PriceApplyEndChangeRow e = new PriceApplyEndChangeRow();
                e.priceChangeRequestId = req.priceChangeRequestId;
                e.priceHistId = p.target().priceHistId;
                e.beforeApplyEndAt = p.before();
                e.afterApplyEndAt = p.after();
                e.applyEndChangeReasonCd = p.in().reasonCd();
                e.applyEndChangeReasonCn = blankToNull(p.in().reasonCn());
                e.beforeApplyEndChangeRequestId = p.target().applyEndChangeRequestId;
                e.retryOfPriceApplyEndChangeId = p.in().retryOfEndChangeId();
                e.overLimitYn = "N";
                if ("EXTEND".equals(p.type())) {
                    // 연장 구간 최대 할인율·근거 정가 행·시각·적용 한도·출처 (PC-189 A)
                    Pair pair = before.pairOver(p.target(), p.before(), p.after());
                    if (pair == null || pair.list() == null)
                        throw invalid("연장 구간의 정가 행이 없어 할인 한도를 판정할 수 없습니다: 가격 이력 " + p.target().priceHistId);
                    StyleBasis b = basis(lk, pair, lk.lim.judge(before.pairsOver(p.target(), p.before(), p.after())).special());
                    e.discountBasisListPriceHistId = pair.list().priceHistId;
                    e.discountBasisAt = pair.at();
                    e.extendedMaxDiscountRt = b.maxDiscountRt().setScale(0, RoundingMode.CEILING).intValue();
                    e.appliedDiscountLimitRt = b.limitRt();
                    e.discountLimitSourceCd = "STYLE_OVERRIDE".equals(b.limitSource()) ? "STYLE_OVERRIDE" : "DEFAULT_POLICY";
                    e.overLimitYn = b.overLimit() ? "Y" : "N";
                }
                mapper.insertEndChange(e);
                colorEnds.computeIfAbsent(s, k -> new ArrayList<>()).add(e);
                endResults.add(new EndChangeResult(e.priceApplyEndChangeId, e.priceHistId, p.type(), "PENDING", null, null));
            }
        }

        // ⑤ 다시 읽어 판매가 ≤ 정가와 할인율 판정 (종료 변경 연장 행·스타일 전체 연장 구간 포함, PC-189 A, PC-281 A)
        int rowCnt = 0, overCnt = 0;
        List<Map<String, Object>> blocked = new ArrayList<>();   // 한도를 넘는 스타일 (할인한도-6 A)
        Pair overall = null;
        List<StyleBasis> bases = new ArrayList<>();
        List<Map<String, Object>> basisJson = new ArrayList<>();
        Set<Long> beforeIds = new HashSet<>();
        for (long s : styleIds) {
            Locked lk = locked.get(s);
            beforeIds.clear();
            Set<PriceRow> badBefore = new PriceTimeline(lk.rows, lk.colorIds, lk.st.listPriceAmt, now).saleAboveList();
            badBefore.forEach(r -> beforeIds.add(r.priceHistId));
            List<PriceRow> rows = locks.lockStyleRows(s);
            List<PriceRow> own = asPending(rows, req.priceChangeRequestId);
            List<PriceApplyEndChangeRow> ends = colorEnds.getOrDefault(s, List.of());
            rowCnt += own.size() + ends.size();
            PriceTimeline tl = new PriceTimeline(rows, lk.colorIds, lk.st.listPriceAmt, now, lk.lim.endAt());
            for (PriceRow b : tl.saleAboveList())
                if (!beforeIds.contains(b.priceHistId))
                    throw invalid("판매가가 정가보다 높아집니다: 스타일 " + s + " 판매가 행 " + b.priceHistId + " " + b.salePriceAmt + "원 (PC-5 A, PC-268 A)");
            boolean over = false;
            List<Pair> judged = requestPairs(tl, rows, own);
            for (PriceApplyEndChangeRow e : ends) {
                if (e.extendedMaxDiscountRt == null) continue;   // 연장 행만 한도 검사 (PC-189 A)
                judged.addAll(tl.pairsOver(byId(rows, e.priceHistId), e.beforeApplyEndAt, e.afterApplyEndAt));
                over |= "Y".equals(e.overLimitYn);
                Pair ep = tl.pairOver(byId(rows, e.priceHistId), e.beforeApplyEndAt, e.afterApplyEndAt);
                if (ep != null && (overall == null || ep.deeper(overall))) overall = ep;
            }
            Pair p = requestPair(tl, rows, own);
            if (p != null) {
                StyleBasis sb = basis(lk, p, lk.lim.judge(requestPairs(tl, rows, own)).special());
                bases.add(sb);
                basisJson.add(basisElement(sb));
                over |= sb.overLimit();
                if (overall == null || p.deeper(overall)) overall = p;
            }
            DiscountLimit.Judged j = lk.lim.judge(judged);
            if (j.over() != null) blocked.add(overLimit(lk, j.over()));
            if (over) overCnt++;
        }
        requireWithinLimit(blocked);
        req.requestedAt = now;
        req.targetStyleCnt = styleIds.size();
        req.targetPriceRowCnt = rowCnt;
        req.maxRequestedDiscountRt = overall == null ? 0 : exact(overall).setScale(0, RoundingMode.CEILING).intValue();
        req.overLimitStyleCnt = overCnt;
        req.approvalBasisJson = basisJson.isEmpty() ? null : JSON.writeValueAsString(basisJson);
        req.approvalRequiredYn = overCnt > 0 ? "Y" : "N";
        req.priceChangeApprovalStatusCd = overCnt > 0 ? "PENDING" : "NOT_REQUIRED";
        if (mapper.completeRequest(req, audit) != 1) throw new IllegalStateException("가격 변경 요청 " + req.priceChangeRequestId + " 완료 실패");

        // ⑥ 결재가 필요 없으면 종료 변경을 지금 반영 (PC-66 A, PC-277 A), 캐시 (다음 예약가)
        if (overCnt == 0 && !endResults.isEmpty()) endResults = applyEnds(req.priceChangeRequestId, locked, adminId, now);
        for (long s : styleIds) caches(locked.get(s).st, now);
        return new Created(req.priceChangeRequestNo, req.priceChangeApprovalStatusCd, overCnt > 0, req.targetStyleCnt, rowCnt,
                req.maxRequestedDiscountRt, overCnt, bases, histIds, superseded, endResults);
    }

    /** 잠근 스타일에서 종료 변경 한 줄을 확인한다 (PC-120 A, PC-185 A, PC-283 A, IM-158 A, IM-162 A) */
    private EndPlan planEnd(EndChange e, long styleId, Locked lk, List<Line> lines, LocalDateTime now) {
        PriceRow t = byId(lk.rows, e.priceHistId());
        if (!t.isSale() || "RESTORE".equals(t.priceChangeReasonCd))
            throw invalid("종료 변경 대상은 판매가 행(복귀 행 제외)입니다: " + t.priceHistId);
        if (!PriceTimeline.live(t))
            throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "끝났거나 철회된 가격 행의 종료는 바꿀 수 없습니다: " + t.priceHistId);
        LocalDateTime after = e.newApplyEndAt();
        if (after.equals(t.applyEndAt)) throw invalid("새 종료 일시가 지금 종료 일시와 같습니다: " + t.priceHistId);
        if (!after.isAfter(t.applyStartAt)) throw invalid("새 종료 일시는 적용 시작보다 뒤여야 합니다: " + t.priceHistId);
        String type = t.applyEndAt == null ? "SET_END" : after.isAfter(t.applyEndAt) ? "EXTEND" : "SHORTEN";
        // 반영 마감: 연장이면 지금 종료, 앞당기기·처음 종료 정하기면 새 종료 (PC-185 A)
        LocalDateTime deadline = "EXTEND".equals(type) ? t.applyEndAt : after;
        if (!deadline.isAfter(now))
            throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "반영 마감이 지났습니다 (" + deadline + "): 이미 끝난 특가를 되살리거나 지난 시각으로 앞당기지 않습니다.");
        PriceRow oldRestore = null;
        if (t.styleColorId == null) {
            if (e.retryOfEndChangeId() != null) throw invalid("재요청 원래 행은 컬러 종료 변경에만 둡니다 (IM-162 A).");
            // 연장·앞당기기는 기존 복귀 행을 대체하고, 처음 종료 정하기는 대체할 복귀 행이 없다 (PC-345 A)
            if (!"SET_END".equals(type))
                oldRestore = restoresOf(lk.rows, t).stream().filter(r -> r.applyStartAt.equals(t.applyEndAt)).findFirst()
                        .orElseThrow(() -> new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "종료를 바꿀 특가의 반영 전 복귀 행이 없습니다: " + t.priceHistId));
        } else if (e.retryOfEndChangeId() != null) {
            PriceApplyEndChangeRow o = mapper.findEndChange(e.retryOfEndChangeId());
            if (o == null || !List.of("NOT_APPLIED", "REVOKED").contains(o.applyEndChangeStatusCd) || !Objects.equals(o.priceHistId, t.priceHistId))
                throw invalid("재요청 원래 행은 같은 대상의 반영하지 않음·철회된 종료 변경 행이어야 합니다 (PC-190 A): " + e.retryOfEndChangeId());
        }
        if ("EXTEND".equals(type)) {
            if (new PriceTimeline(lk.rows, lk.colorIds, lk.st.listPriceAmt, now).saleAboveListOver(t, t.applyEndAt, after))
                throw invalid("연장 구간에서 판매가가 정가보다 높아집니다 (PC-5 A): 가격 이력 " + t.priceHistId);
            for (Line l : lines)
                if (l.styleId() == styleId && "SALE_PRICE".equals(l.priceRowTypeCd()) && Objects.equals(l.styleColorId(), t.styleColorId)
                        && l.applyStartAt().isBefore(after) && (l.applyEndAt() == null || t.applyEndAt.isBefore(l.applyEndAt())))
                    throw invalid("같은 요청의 판매가 행이 연장 구간과 겹칩니다: 가격 이력 " + t.priceHistId);
        }
        return new EndPlan(e, styleId, t, type, oldRestore);
    }

    /** 연장 구간 [from, to)과 겹치는 같은 범위의 살아 있는 반영 전 판매가 행 (복귀 행·대상 제외, 결재 대기 포함, PC-186 A) */
    private static List<PriceRow> extensionOverlaps(List<PriceRow> rows, PriceRow target, LocalDateTime from, LocalDateTime to) {
        return rows.stream().filter(x -> x.isSale() && x.appliedAt == null && !"RESTORE".equals(x.priceChangeReasonCd) && PriceTimeline.live(x)
                && !Objects.equals(x.priceHistId, target.priceHistId) && PriceTimeline.sameScope(x, target.styleColorId)
                && PriceTimeline.overlaps(x, from, to)).toList();
    }

    private static Map<String, Object> conflict(long styleId, Long colorId, LocalDateTime start, LocalDateTime end, PriceRow x, Long endTarget) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("styleId", styleId);
        c.put("styleColorId", colorId);
        c.put("requestedApplyStartAt", start);
        c.put("requestedApplyEndAt", end);
        if (endTarget != null) c.put("endChangePriceHistId", endTarget);
        c.put("existingPriceHistId", x.priceHistId);
        c.put("existingPriceChangeRequestId", x.priceChangeRequestId);
        c.put("existingSalePriceAmt", x.salePriceAmt);
        c.put("existingApplyStartAt", x.applyStartAt);
        c.put("existingApplyEndAt", x.applyEndAt);
        return c;
    }

    private static PriceHistInsert restoreRow(long requestId, long styleId, LocalDateTime start, BigDecimal amt, long previousId) {
        PriceHistInsert h = new PriceHistInsert();
        h.priceChangeRequestId = requestId;
        h.styleId = styleId;
        h.priceRowTypeCd = "SALE_PRICE";
        h.salePriceAmt = amt;
        h.applyStartAt = start;
        h.priceChangeReasonCd = "RESTORE";
        h.previousPriceHistId = previousId;
        return h;
    }

    /**
     * 요청 행의 가장 큰 할인율 쌍: 가격 행(maxPair)과 스타일 전체 특가 연장 구간(기존 종료 ~ 새 종료, PC-281 A).
     * 연장 구간 시작은 대체할 기존 복귀 행의 적용 시작이다
     */
    private static Pair requestPair(PriceTimeline tl, List<PriceRow> rows, List<PriceRow> own) {
        Pair p = tl.maxPair(own);
        for (PriceRow r : own) {
            if (!r.waiting() || r.extendedSalePriceHistId == null) continue;
            PriceRow t = find(rows, r.extendedSalePriceHistId), old = find(rows, r.replacedRestorePriceHistId);
            // 앞당기기·처음 종료 정하기는 할인이 줄어드는 변경이라 한도 판정에 넣지 않음 (PC-345 A)
            if (t == null || old == null || !r.applyStartAt.isAfter(old.applyStartAt)) continue;
            Pair e = tl.pairOver(t, old.applyStartAt, r.applyStartAt);
            if (e != null && (p == null || e.deeper(p))) p = e;
        }
        return p;
    }

    /**
     * 종료 변경 반영 (결재가 필요 없으면 요청 완료 트랜잭션, 필요하면 승인 트랜잭션, 스타일 잠금 뒤).
     * 스타일 전체 연장: 특가 종료 일시를 새 종료로, 기존 복귀 행은 할인 연장으로 철회 (PC-277 A, 검사는 승인 전 extensionChanged).
     * 컬러: 대상 행이 변경 전 값과 같고(<=>), 반영 마감 전이며, 끝나거나 철회되지 않았고, 다른 컬러 특가와 겹치지 않고,
     * 연장 할인율이 결재 근거보다 커지지 않았을 때만 반영하고, 아니면 그 행만 반영하지 않음 (PC-182 A, PC-184 A, PC-186 A, PC-267 A)
     */
    private List<EndChangeResult> applyEnds(long requestId, Map<Long, Locked> locked, long adminId, LocalDateTime now) {
        PriceAudit audit = new PriceAudit();
        Map<Long, List<PriceRow>> rowsBy = new LinkedHashMap<>();
        for (long s : locked.keySet()) rowsBy.put(s, locks.lockStyleRows(s));
        List<EndChangeResult> out = new ArrayList<>();
        for (Map.Entry<Long, List<PriceRow>> en : rowsBy.entrySet()) {
            List<PriceRow> rows = en.getValue();
            for (PriceRow r : rows) {
                if (!Objects.equals(r.priceChangeRequestId, requestId) || !r.waiting() || r.extendedSalePriceHistId == null) continue;
                PriceRow t = byId(rows, r.extendedSalePriceHistId);
                LocalDateTime oldEnd = t.applyEndAt;
                String type = oldEnd == null ? "SET_END" : r.applyStartAt.isAfter(oldEnd) ? "EXTEND" : "SHORTEN";
                if (mapper.changeHistEnd(t.priceHistId, r.applyStartAt, requestId, now, audit) != 1)
                    throw new BusinessException(ErrorCode.PRICE_EXTENSION_TARGET_CHANGED, "종료를 바꿀 특가 " + t.priceHistId + "이 끝났거나 철회됐습니다.");
                // 기존 복귀 행: 연장이면 할인 연장으로, 앞당기기면 다른 변경으로 대체(대체 행 = 새 복귀 행)로 철회 (PC-277 A, PC-345 A)
                if (r.replacedRestorePriceHistId != null) {
                    if ("EXTEND".equals(type)) withdrawBy(r.replacedRestorePriceHistId, adminId, "DISCOUNT_EXTENDED", null, now, audit);
                    else if (mapper.withdrawRowBy(r.replacedRestorePriceHistId, adminId, "SUPERSEDED", null, r.priceHistId, now, audit) != 1)
                        throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "대체할 복귀 행 " + r.replacedRestorePriceHistId + "이 이미 반영·철회됐습니다.");
                    byId(rows, r.replacedRestorePriceHistId).revokedAt = now;
                }
                t.applyEndAt = r.applyStartAt;
                t.applyEndChangeRequestId = requestId;
                changeLog.priceEnd(t.priceHistId, oldEnd, r.applyStartAt);   // 데이터 변경 로그 (SY-69 A, 구현 IM-327 A)
                out.add(new EndChangeResult(null, t.priceHistId, type, "APPLIED", null, r.priceHistId));
            }
        }
        for (PriceApplyEndChangeRow e : mapper.lockPendingEndChanges(requestId)) {
            List<PriceRow> rows = rowsBy.values().stream().filter(l -> find(l, e.priceHistId) != null).findFirst().orElseThrow();
            PriceRow t = find(rows, e.priceHistId);
            Locked lk = locked.get(t.styleId);
            String fail = null, cn = null;
            LocalDateTime observedEnd = null;
            Long observedReq = null;
            if (t.endedAt != null || t.revokedAt != null || !PriceTimeline.live(t)) {
                fail = "TARGET_CLOSED";
            } else if (!Objects.equals(t.applyEndAt, e.beforeApplyEndAt) || !Objects.equals(t.applyEndChangeRequestId, e.beforeApplyEndChangeRequestId)) {
                fail = "BASE_CHANGED";
                observedEnd = t.applyEndAt;
                observedReq = t.applyEndChangeRequestId;
                cn = "요청 때 종료 " + e.beforeApplyEndAt + ", 반영 때 종료 " + t.applyEndAt;
            } else if (!e.applyDeadlineAt.isAfter(now)) {
                fail = "DEADLINE_PASSED";
            } else if (e.extend()) {
                List<PriceRow> ov = extensionOverlaps(rows, t, e.beforeApplyEndAt, e.afterApplyEndAt);
                if (!ov.isEmpty()) {
                    fail = "PERIOD_OVERLAP";
                    PriceRow x = ov.getFirst();
                    cn = "가격 이력 " + x.priceHistId + " " + x.salePriceAmt + "원 " + x.applyStartAt + "~" + (x.applyEndAt == null ? "" : x.applyEndAt) + " 예약과 겹침";
                } else {
                    PriceTimeline tl = new PriceTimeline(rows, lk.colorIds, lk.st.listPriceAmt, now, lk.lim.endAt());
                    DiscountLimit.Judged j = lk.lim.judge(tl.pairsOver(t, e.beforeApplyEndAt, e.afterApplyEndAt));
                    Pair cur = tl.pairOver(t, e.beforeApplyEndAt, e.afterApplyEndAt);
                    PriceRow bl = find(rows, e.discountBasisListPriceHistId);
                    boolean grew = cur != null && bl != null && cur.deeper(new Pair(t, bl, bl.listPriceAmt, e.discountBasisAt));
                    boolean newlyOver = j.over() != null || "N".equals(e.overLimitYn) && j.special();
                    if (grew || newlyOver || tl.saleAboveListOver(t, e.beforeApplyEndAt, e.afterApplyEndAt)) {
                        fail = "DISCOUNT_BASIS_CHANGED";
                        cn = "연장 구간 할인율 " + (cur == null ? "-" : exact(cur)) + "%, 요청 때 " + e.extendedMaxDiscountRt + "%, 한도 " + lk.lim.at(j.over() == null ? e.beforeApplyEndAt : j.over().at()) + "%";
                    }
                }
            }
            if (fail == null && mapper.changeHistEnd(t.priceHistId, e.afterApplyEndAt, requestId, now, audit) != 1) fail = "TARGET_CLOSED";
            if (fail != null) {
                if (mapper.markEndChangeNotApplied(e.priceApplyEndChangeId, fail, cn, observedEnd, observedReq, now, audit) != 1)
                    throw new IllegalStateException("종료 변경 " + e.priceApplyEndChangeId + " 반영하지 않음 기록 실패");
            } else {
                if (mapper.markEndChangeApplied(e.priceApplyEndChangeId, now, audit) != 1) throw new IllegalStateException("종료 변경 " + e.priceApplyEndChangeId + " 반영 실패");
                changeLog.priceEnd(t.priceHistId, t.applyEndAt, e.afterApplyEndAt);   // 데이터 변경 로그 (SY-69 A, 구현 IM-327 A)
                t.applyEndAt = e.afterApplyEndAt;
                t.applyEndChangeRequestId = requestId;
            }
            out.add(new EndChangeResult(e.priceApplyEndChangeId, e.priceHistId, e.applyEndChangeTypeCd, fail == null ? "APPLIED" : "NOT_APPLIED", fail, null));
        }
        return out;
    }

    /** 스타일 전체 연장의 승인 전 검사: 특가가 살아 있고 종료가 기존 복귀 행 시작과 같으며 기존 복귀 행이 반영·철회되지 않았는지 (PC-277 A, PC-283 A) */
    private static List<Map<String, Object>> extensionChanged(Map<Long, Locked> locked, long requestId) {
        List<Map<String, Object>> bad = new ArrayList<>();
        for (Locked lk : locked.values())
            for (PriceRow r : lk.rows) {
                if (!Objects.equals(r.priceChangeRequestId, requestId) || !r.waiting() || r.extendedSalePriceHistId == null) continue;
                PriceRow t = find(lk.rows, r.extendedSalePriceHistId), old = find(lk.rows, r.replacedRestorePriceHistId);
                String why = null;
                if (t == null || t.revokedAt != null || t.endedAt != null) why = "TARGET_CLOSED";
                else if (!t.isSale() || t.styleColorId != null || "RESTORE".equals(t.priceChangeReasonCd)) why = "TARGET_NOT_STYLE_SALE";
                else if (r.replacedRestorePriceHistId == null) { if (t.applyEndAt != null) why = "RESTORE_MISMATCH"; }   // 처음 종료 정하기 (PC-345 A)
                else if (old == null || !old.waiting()) why = "RESTORE_APPLIED_OR_WITHDRAWN";
                else if (!"RESTORE".equals(old.priceChangeReasonCd) || old.styleColorId != null || !Objects.equals(t.applyEndAt, old.applyStartAt))
                    why = "RESTORE_MISMATCH";
                if (why != null) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("restorePriceHistId", r.priceHistId);
                    m.put("extendedSalePriceHistId", r.extendedSalePriceHistId);
                    m.put("replacedRestorePriceHistId", r.replacedRestorePriceHistId);
                    m.put("reason", why);
                    bad.add(m);
                }
            }
        return bad;
    }

    // ================================================================ 결재

    @Transactional
    public Decided approve(long adminId, String requestNo, String comment) {
        LocalDateTime now = LocalDateTime.now(clock);
        PriceRequestRow req = request(requestNo);
        Map<Long, Locked> locked = lockRequest(req.priceChangeRequestId);
        PendingApproval p = pending(req, adminId, now);
        // 행이 모두 철회된 요청은 승인하지 않는다 (예: 연장 대상 특가를 MD가 철회해 새 복귀 행도 함께 철회됨, PC-292 A)
        if (mapper.countWaitingHists(req.priceChangeRequestId) == 0 && mapper.countPendingEndChanges(req.priceChangeRequestId) == 0)
            throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "반영할 가격 행·종료 변경이 남지 않은 요청입니다. 요청을 철회합니다.");
        // 승인 재검사: 스타일별 결재 근거의 근거 행 금액과 지금 계산을 나눗셈 없이 비교 (PC-275 A, PC-280 A, PC-282 A, IM-155 A)
        Map<Long, JsonNode> basis = new HashMap<>();
        if (req.approvalBasisJson != null)
            for (JsonNode e : JSON.readTree(req.approvalBasisJson)) basis.put(e.path("스타일 ID").asLong(), e);
        List<Map<String, Object>> changed = new ArrayList<>();
        List<Map<String, Object>> ext = extensionChanged(locked, req.priceChangeRequestId);
        if (!ext.isEmpty())
            throw new BusinessException(ErrorCode.PRICE_EXTENSION_TARGET_CHANGED,
                    "연장할 특가가 끝났거나 기존 복귀 행이 반영·철회돼 승인할 수 없습니다 (PC-277 A, PC-283 A).", Map.of("extensions", ext));
        // 한도와 승인자 (할인한도-5 수정 B·6 A): 요청 뒤 한도가 바뀌었을 수 있어 지금 한도로 다시 본다. 옛 규칙으로 기다리던 요청도 여기서 막힌다
        List<Map<String, Object>> blocked = new ArrayList<>();
        List<Long> partyOf = new ArrayList<>();
        List<PriceApplyEndChangeRow> pendingEnds = mapper.lockPendingEndChanges(req.priceChangeRequestId);
        for (Locked lk : locked.values()) {
            PriceTimeline tl = new PriceTimeline(lk.rows, lk.colorIds, lk.st.listPriceAmt, now, lk.lim.endAt());
            List<Pair> pairs = requestPairs(tl, lk.rows, lk.rows.stream().filter(r -> Objects.equals(r.priceChangeRequestId, req.priceChangeRequestId)).toList());
            boolean wasSpecial = basis.containsKey(lk.st.styleId) && "Y".equals(basis.get(lk.st.styleId).path("한도 초과").asString());
            for (PriceApplyEndChangeRow e : pendingEnds) {
                PriceRow t = find(lk.rows, e.priceHistId);
                if (t == null || !e.extend()) continue;
                pairs.addAll(tl.pairsOver(t, e.beforeApplyEndAt, e.afterApplyEndAt));
                wasSpecial |= "Y".equals(e.overLimitYn);
            }
            DiscountLimit.Judged j = lk.lim.judge(pairs);
            if (j.over() != null) blocked.add(overLimit(lk, j.over()));
            if ((j.special() || wasSpecial) && lk.lim.parties().contains(adminId)) partyOf.add(lk.st.styleId);
        }
        requireWithinLimit(blocked);
        if (!partyOf.isEmpty())
            throw new BusinessException(ErrorCode.PRICE_LIMIT_PARTY_APPROVAL, "할인 한도를 올려 달라고 요청했거나 승인한 관리자는 그 한도로 나가는 특별 할인을 승인할 수 없습니다. 다른 관리자가 승인해야 합니다.",
                    Map.of("styleIds", partyOf));
        for (Locked lk : locked.values()) {
            List<PriceRow> own = asPending(lk.rows, req.priceChangeRequestId);
            PriceTimeline tl = new PriceTimeline(lk.rows, lk.colorIds, lk.st.listPriceAmt, now, lk.lim.endAt());
            Pair cur = requestPair(tl, lk.rows, own);
            if (cur == null) continue;
            StyleBasis nb = basis(lk, cur, lk.lim.judge(requestPairs(tl, lk.rows, own)).special());
            JsonNode e = basis.get(lk.st.styleId);
            boolean grew = false, newlyOver;
            BigDecimal was = null;
            if (e != null) {
                PriceRow bs = byId(lk.rows, e.path("판매가 행 ID").asLong());
                PriceRow bl = e.path("근거 정가 행 ID").isNull() || e.path("근거 정가 행 ID").isMissingNode() ? null : byId(lk.rows, e.path("근거 정가 행 ID").asLong());
                BigDecimal bsAmt = bs == null ? null : bs.salePriceAmt;
                BigDecimal blAmt = bl == null ? lk.st.listPriceAmt : bl.listPriceAmt;
                if (bsAmt != null && blAmt != null)
                    grew = cur.sale().salePriceAmt.multiply(blAmt).compareTo(bsAmt.multiply(cur.listAmt())) < 0;
                was = e.path("최대 할인율").decimalValue();
                newlyOver = !"Y".equals(e.path("한도 초과").asString()) && nb.overLimit();
            } else {
                newlyOver = nb.overLimit();
            }
            if (grew || newlyOver) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("styleId", lk.st.styleId);
                c.put("requestedDiscountRt", was);
                c.put("currentDiscountRt", nb.maxDiscountRt());
                c.put("salePriceHistId", nb.salePriceHistId());
                c.put("listPriceHistId", nb.listPriceHistId());
                c.put("limitRt", nb.limitRt());
                c.put("reason", grew ? "DISCOUNT_GREW" : "NEWLY_OVER_LIMIT");
                changed.add(c);
            }
        }
        if (!changed.isEmpty())
            throw new BusinessException(ErrorCode.PRICE_APPROVAL_BASIS_CHANGED,
                    "요청 뒤 할인율이 커지거나 한도 초과가 새로 생겨 승인할 수 없습니다. 요청자가 할인 근거 변경으로 철회한 뒤 다시 요청합니다.", Map.of("styles", changed));
        if (mapper.approve(p.priceChangeRequestId, adminId, blankToNull(comment), now, new PriceAudit()) != 1)
            throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "결재 대기 요청이 아닙니다.");
        List<EndChangeResult> ends = applyEnds(req.priceChangeRequestId, locked, adminId, now);
        for (Locked lk : locked.values()) caches(lk.st, now);
        return new Decided(req.priceChangeRequestNo, "APPROVED", List.of(), ends);
    }

    @Transactional
    public Decided reject(long adminId, String requestNo, String comment) {
        if (comment == null || comment.isBlank()) throw invalid("반려 의견은 필수입니다 (PC-72 A).");
        LocalDateTime now = LocalDateTime.now(clock);
        PriceRequestRow req = request(requestNo);
        Map<Long, Locked> locked = lockRequest(req.priceChangeRequestId);
        PendingApproval p = pending(req, adminId, now);
        PriceAudit audit = new PriceAudit();
        if (mapper.reject(p.priceChangeRequestId, adminId, comment.strip(), now, audit) != 1)
            throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "결재 대기 요청이 아닙니다.");
        // 반려하면 미반영 행을 모두 철회하고 그 특가를 연장한 다른 요청의 복귀 행도 같은 사유·관리자로 (PC-63 A, PC-293 A)
        List<Long> own = locks.findWaitingRowIds(req.priceChangeRequestId);
        List<Long> out = new ArrayList<>();
        for (long id : own) out.add(withdrawBy(id, adminId, "APPROVAL_REJECTED", null, now, audit));
        if (!own.isEmpty())
            for (long id : locks.findExtensionRestoreIds(own)) out.add(withdrawBy(id, adminId, "APPROVAL_REJECTED", null, now, audit));
        if (mapper.countPendingEndChanges(req.priceChangeRequestId) > 0)
            mapper.withdrawEndChangesBy(req.priceChangeRequestId, adminId, "APPROVAL_REJECTED", null, now, audit);
        for (Locked lk : locked.values()) caches(lk.st, now);
        return new Decided(req.priceChangeRequestNo, "REJECTED", out, List.of());
    }

    // ================================================================ 철회

    @Transactional
    public Withdrawn withdrawRequest(long adminId, String requestNo, String reasonCd, String reasonCn) {
        checkReason(reasonCd, reasonCn);
        LocalDateTime now = LocalDateTime.now(clock);
        PriceRequestRow req = request(requestNo);
        Map<Long, Locked> locked = lockRequest(req.priceChangeRequestId);
        PriceRequestRow cur = mapper.findRequestById(req.priceChangeRequestId);
        if (cur.revokedAt != null || !List.of("NOT_REQUIRED", "APPROVED", "PENDING").contains(cur.priceChangeApprovalStatusCd))
            throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "이미 철회·반려·기한 경과한 요청입니다.");
        Map<Long, PriceRow> set = new LinkedHashMap<>();
        for (Locked lk : locked.values())
            for (PriceRow r : lk.rows)
                if (Objects.equals(r.priceChangeRequestId, req.priceChangeRequestId) && r.waiting() && extensionApplied(lk.rows, r))
                    throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT,
                            "반영된 특가 연장의 복귀 행이 있어 요청 전체를 철회할 수 없습니다. 다른 행은 행 단위로 철회합니다: 복귀 행 " + r.priceHistId);
        for (Locked lk : locked.values())
            for (PriceRow r : lk.rows)
                if (Objects.equals(r.priceChangeRequestId, req.priceChangeRequestId) && r.waiting()) {
                    set.put(r.priceHistId, r);
                    restoresOf(lk.rows, r).forEach(x -> set.put(x.priceHistId, x));
                }
        int ends = mapper.countPendingEndChanges(req.priceChangeRequestId);
        if (set.isEmpty() && ends == 0)
            throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "철회할 반영 전 가격 행이 없습니다 (모두 반영됨).");
        if (ends > 0 && "DISCOUNT_EXTENDED".equals(reasonCd)) throw invalid("종료 변경 행은 할인 연장 사유로 철회할 수 없습니다.");
        checkListWithdraw(locked, set.keySet(), now);
        PriceAudit audit = new PriceAudit();
        if (mapper.withdrawRequest(req.priceChangeRequestId, adminId, reasonCd, blankToNull(reasonCn), now, audit) != 1)
            throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "이미 철회된 요청입니다.");
        List<Long> out = new ArrayList<>();
        for (long id : set.keySet()) out.add(withdrawBy(id, adminId, reasonCd, reasonCn, now, audit));
        if (ends > 0) mapper.withdrawEndChangesBy(req.priceChangeRequestId, adminId, reasonCd, blankToNull(reasonCn), now, audit);
        for (Locked lk : locked.values()) caches(lk.st, now);
        return new Withdrawn(req.priceChangeRequestNo, out);
    }

    @Transactional
    public Withdrawn withdrawRow(long adminId, long priceHistId, String reasonCd, String reasonCn) {
        checkReason(reasonCd, reasonCn);
        LocalDateTime now = LocalDateTime.now(clock);
        Long styleId = mapper.findHistStyleId(priceHistId);
        if (styleId == null) throw new BusinessException(ErrorCode.PRICE_REQUEST_NOT_FOUND, "가격 이력 행이 없습니다.");
        Locked lk = lock(styleId);
        PriceRow r = byId(lk.rows, priceHistId);
        if (!r.waiting() || !"REQUESTED".equals(r.requestStatusCd))
            throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "반영 전 가격 행만 철회할 수 있습니다.");
        if ("RESTORE".equals(r.priceChangeReasonCd)) {
            // 복귀 행만 철회하면 특가가 끝난 뒤 가격이 돌아가지 않는다 (가격 공백, PC-49 A): 특가와 함께 철회한다
            // 결재 대기 중인 연장의 새 복귀 행은 특가가 아직 기존 종료를 가리켜 혼자 철회해도 된다 (IM-163 A)
            boolean specialAlive = extensionApplied(lk.rows, r) || lk.rows.stream().anyMatch(x -> x.isSale() && x.styleColorId == null && x.revokedAt == null
                    && x.endedAt == null && Objects.equals(x.priceChangeRequestId, r.priceChangeRequestId) && r.applyStartAt.equals(x.applyEndAt));
            if (specialAlive) throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "복귀 행은 특가 행과 함께 철회합니다.");
        }
        Map<Long, PriceRow> set = new LinkedHashMap<>();
        set.put(r.priceHistId, r);
        restoresOf(lk.rows, r).forEach(x -> set.put(x.priceHistId, x));
        checkListWithdraw(Map.of(styleId, lk), set.keySet(), now);
        PriceAudit audit = new PriceAudit();
        List<Long> out = new ArrayList<>();
        for (long id : set.keySet()) out.add(withdrawBy(id, adminId, reasonCd, reasonCn, now, audit));
        caches(lk.st, now);
        PriceRequestRow req = mapper.findRequestById(r.priceChangeRequestId);
        return new Withdrawn(req.priceChangeRequestNo, out);
    }

    /**
     * 종료 변경 행 단위 철회 (PC-183 A, IM-163 A). 대기 행만, 사유는 MD 사유 중 할인 연장을 뺀 것.
     * 요청에 남은 대기 종료 변경 행·반영 전 가격 행이 없으면 요청을 같은 사유로 철회해 닫는다
     */
    @Transactional
    public EndChangeWithdrawn withdrawEndChange(long adminId, long priceApplyEndChangeId, String reasonCd, String reasonCn) {
        checkReason(reasonCd, reasonCn);
        if ("DISCOUNT_EXTENDED".equals(reasonCd)) throw invalid("종료 변경 행은 할인 연장 사유로 철회할 수 없습니다 (PC-183 A).");
        LocalDateTime now = LocalDateTime.now(clock);
        Long styleId = mapper.findEndChangeStyleId(priceApplyEndChangeId);
        if (styleId == null) throw new BusinessException(ErrorCode.PRICE_REQUEST_NOT_FOUND, "종료 변경 행이 없습니다: " + priceApplyEndChangeId);
        lock(styleId);
        PriceApplyEndChangeRow e = mapper.findEndChange(priceApplyEndChangeId);
        PriceAudit audit = new PriceAudit();
        if (!"PENDING".equals(e.applyEndChangeStatusCd) || mapper.withdrawEndChangeRow(priceApplyEndChangeId, adminId, reasonCd, blankToNull(reasonCn), now, audit) != 1)
            throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "대기 중인 종료 변경 행만 철회할 수 있습니다 (이미 반영·반영하지 않음·철회).");
        long reqId = e.priceChangeRequestId;
        boolean closed = mapper.countPendingEndChanges(reqId) == 0 && mapper.countWaitingHists(reqId) == 0
                && mapper.withdrawRequest(reqId, adminId, reasonCd, blankToNull(reasonCn), now, audit) == 1;
        return new EndChangeWithdrawn(mapper.findRequestById(reqId).priceChangeRequestNo, priceApplyEndChangeId, closed);
    }

    // ================================================================ 조회

    @Transactional(readOnly = true)
    /** 관리자 09 목록 (IM-627 A): 담당 브랜드 범위, 쪽 번호·총건수 */
    public record Page(int page, int size, long totalCnt, List<Map<String, Object>> items) {}

    public Page list(long adminUserId, String status, String approval, boolean waitingForMe, LocalDateTime from, LocalDateTime to, String styleNo,
                     int page, int size) {
        int sz = Math.min(Math.max(size, 1), 100), pg = Math.max(page, 1);
        String no = styleNo == null || styleNo.isBlank() ? null : styleNo.trim().toUpperCase();
        var f = new PriceChangeMapper.RequestFilter(adminUserId, LocalDateTime.now(clock), status, approval, waitingForMe ? adminUserId : null,
                from, to, no, sz, (pg - 1) * sz);
        return new Page(pg, sz, mapper.countRequests(f), mapper.findRequests(f));
    }

    /** 관리자 09 스타일 가격 행 (IM-628 A) */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> stylePrices(long styleId) {
        return mapper.findStylePrices(styleId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(String requestNo) {
        PriceRequestRow r = request(requestNo);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestNo", r.priceChangeRequestNo);
        m.put("title", r.priceChangeTitleNm);
        m.put("desc", r.priceChangeDesc);
        m.put("requestStatusCd", r.priceChangeRequestStatusCd);
        m.put("approvalStatusCd", r.priceChangeApprovalStatusCd);
        m.put("approvalRequired", "Y".equals(r.approvalRequiredYn));
        m.put("requestedByAdminUserId", r.requestedByAdminUserId);
        m.put("requestedByAdminNm", mapper.findAdminName(r.requestedByAdminUserId));
        m.put("requestedAt", r.requestedAt);
        m.put("targetStyleCnt", r.targetStyleCnt);
        m.put("targetPriceRowCnt", r.targetPriceRowCnt);
        m.put("maxRequestedDiscountRt", r.maxRequestedDiscountRt);
        m.put("overLimitStyleCnt", r.overLimitStyleCnt);
        m.put("requestDefaultDiscountLimitRt", r.requestDefaultDiscountLimitRt);
        m.put("approvalBasis", r.approvalBasisJson == null ? null : JSON.readTree(r.approvalBasisJson));
        m.put("approvalDecidedByAdminUserId", r.approvalDecidedByAdminUserId);
        m.put("approvedByAdminNm", r.approvalDecidedByAdminUserId == null ? null : mapper.findAdminName(r.approvalDecidedByAdminUserId));
        m.put("approvalDecidedAt", r.approvalDecidedAt);
        m.put("approvalComment", r.approvalCommentCn);
        m.put("revokedAt", r.revokedAt);
        m.put("revokedByAdminUserId", r.revokedByAdminUserId);
        m.put("withdrawnByAdminNm", r.revokedByAdminUserId == null ? null : mapper.findAdminName(r.revokedByAdminUserId));
        m.put("withdrawalReasonCd", r.priceRevocationReasonCd);
        m.put("withdrawalReasonCn", r.priceRevocationReasonCn);
        m.put("rows", mapper.findRequestHists(r.priceChangeRequestId));
        m.put("endChanges", mapper.findRequestEndChanges(r.priceChangeRequestId));
        Map<String, Object> up = mapper.findUploadFile(r.priceChangeRequestNo);
        m.put("uploadFile", up != null && up.get("url") != null);   // 엑셀로 만든 요청이면 원본 파일이 있음 (관리자 21 IM-785 A, 백엔드 IM-779 A)
        return m;
    }

    // ================================================================ 도우미

    /** 잠근 스타일과 그 가격 행 */
    record Locked(StylePriceLock st, List<PriceRow> rows, List<Long> colorIds, List<Long> skuIds, DiscountLimit lim) {}

    private Locked lock(long styleId) {
        locks.lockStyleSkus(styleId);
        StylePriceLock st = locks.lockStyle(styleId);
        if (st == null) throw invalid("스타일이 없습니다: " + styleId);
        return new Locked(st, locks.lockStyleRows(styleId), locks.findStyleColorIds(styleId), locks.findSkuIds(styleId), batch.limitOf(st));
    }

    /** 요청이 건드리는 스타일을 ID 순으로 잠근다 (반영·기한 경과 배치와 같은 순서: SKU → 스타일 → 가격 행, 그다음 요청 행) */
    private Map<Long, Locked> lockRequest(long requestId) {
        Map<Long, Locked> m = new LinkedHashMap<>();
        for (long s : mapper.findRequestStyleIds(requestId)) m.put(s, lock(s));
        return m;
    }

    private PendingApproval pending(PriceRequestRow req, long adminId, LocalDateTime now) {
        PendingApproval p = locks.lockPendingApproval(req.priceChangeRequestId);
        if (p == null) throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "결재 대기 요청이 아닙니다 (이미 결재·철회·기한 경과).");
        if (Objects.equals(p.requestedByAdminUserId, adminId))
            throw new BusinessException(ErrorCode.PRICE_SELF_APPROVAL, "요청자는 자기 요청을 결재할 수 없습니다 (PC-48 재확인 A).");
        if (p.dueAt() != null && !p.dueAt().isAfter(now))
            throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "결재 기한이 지났습니다 (" + p.dueAt() + "). 결재 기한 경과 배치가 정리합니다.");
        return p;
    }

    private PriceRequestRow request(String requestNo) {
        PriceRequestRow r = requestNo == null ? null : mapper.findRequestByNo(requestNo);
        if (r == null || !"REQUESTED".equals(r.priceChangeRequestStatusCd))
            throw new BusinessException(ErrorCode.PRICE_REQUEST_NOT_FOUND, "가격 변경 요청이 없습니다: " + requestNo);
        return r;
    }

    /** 요청 번호 PCR-yyyyMMdd-NNN: 그날 최대 + 1, UK 충돌이면 3번까지 다시 (IM-151 A) */
    private void insertWithNumber(PriceRequestRow req, LocalDateTime now) {
        String prefix = "PCR-" + now.format(DAY) + "-";
        for (int attempt = 1; ; attempt++) {
            String max = mapper.maxRequestNo(prefix);
            int seq = max == null ? 1 : Integer.parseInt(max.substring(prefix.length())) + 1;
            if (seq > 999) throw new IllegalStateException("하루 요청 번호 999개를 넘었습니다.");
            req.priceChangeRequestNo = prefix + String.format("%03d", seq);
            try {
                mapper.insertRequest(req);
                return;
            } catch (DuplicateKeyException e) {
                if (attempt >= 3) throw e;
            }
        }
    }

    /** 이 요청의 행을 요청 완료·결재 대기처럼 살아 있게 보고, 그 행 목록을 돌려준다 (작성 중 행은 시간선에서 빠지므로) */
    private static List<PriceRow> asPending(List<PriceRow> rows, long requestId) {
        List<PriceRow> own = new ArrayList<>();
        for (PriceRow r : rows)
            if (Objects.equals(r.priceChangeRequestId, requestId)) {
                if ("DRAFT".equals(r.requestStatusCd)) {
                    r.requestStatusCd = "REQUESTED";
                    r.approvalStatusCd = "PENDING";
                }
                own.add(r);
            }
        return own;
    }

    /** 스타일 전체 특가의 반영 전 복귀 행: 같은 요청의 적용 시작 = 특가 종료 행과, 그 특가를 연장한 다른 요청의 복귀 행 (PC-291 A) */
    private static List<PriceRow> restoresOf(List<PriceRow> rows, PriceRow r) {
        if (!r.isSale() || r.styleColorId != null || "RESTORE".equals(r.priceChangeReasonCd)) return List.of();
        return rows.stream().filter(x -> x.waiting() && "RESTORE".equals(x.priceChangeReasonCd) && x.styleColorId == null
                && (Objects.equals(x.extendedSalePriceHistId, r.priceHistId)
                || (Objects.equals(x.priceChangeRequestId, r.priceChangeRequestId) && x.extendedSalePriceHistId == null
                    && r.applyEndAt != null && r.applyEndAt.equals(x.applyStartAt)))).toList();
    }

    /**
     * 스타일 전체 특가 시작 직전에 적용되던 스타일 판매가 (처음 종료 정하기의 복귀 금액, 구현 IM-325 A).
     * 반영된 특가는 직전 행을 끝냈으므로(ENDED_AT) 끝난 행도 포함하고, 철회된 행과 컬러 행은 뺀다 (반영 해석).
     * 직전 행이 기간 특가면 그 특가의 복귀 행을 돌려준다. 새 가격이 특가를 끝내며 대체로 철회한 복귀 행도 본다 (STB-80):
     * 특가 가격으로 돌아가면 끝난 특가가 종료 없이 다시 살아난다
     */
    private static PriceRow previousStyleSale(List<PriceRow> rows, PriceRow target) {
        LocalDateTime start = PriceTimeline.eff(target);
        return rows.stream().filter(x -> x.isSale() && x.styleColorId == null && x.revokedAt == null && x.priceHistId.longValue() != target.priceHistId
                        && PriceTimeline.eff(x).isBefore(start))
                .max(Comparator.comparing(PriceTimeline::eff).thenComparing(x -> x.priceHistId))
                .map(x -> afterSpecial(rows, x)).orElse(null);
    }

    /** 기간 특가 x가 끝나면 돌아갈 행. 특가 안에 특가가 있었으면 바깥 특가의 복귀 행까지 거슬러 간다 */
    private static PriceRow afterSpecial(List<PriceRow> rows, PriceRow x) {
        PriceRow at = x;
        for (int i = 0; i < rows.size() && at.applyEndAt != null; i++) {
            PriceRow special = at;
            PriceRow back = rows.stream().filter(b -> special.applyEndAt.equals(b.applyStartAt) && PriceTimeline.saleOf(rows, b) == special)
                    .max(Comparator.comparing(b -> b.priceHistId)).orElse(null);
            if (back == null) return at;
            PriceRow base = rows.stream().filter(b -> b.priceHistId.equals(back.previousPriceHistId) && b.applyEndAt != null).findFirst().orElse(null);
            if (base == null) return back;
            at = base;
        }
        return at;
    }

    /** 정가 행 철회로 판매가가 남은 정가보다 높아지면 거부 (PC-287 A). 함께 철회하는 판매가 행은 빠진다 */
    private void checkListWithdraw(Map<Long, Locked> locked, Set<Long> ids, LocalDateTime now) {
        List<Map<String, Object>> bad = new ArrayList<>();
        for (Locked lk : locked.values()) {
            if (lk.rows.stream().noneMatch(r -> ids.contains(r.priceHistId) && r.isList())) continue;
            Set<Long> before = new HashSet<>();
            new PriceTimeline(lk.rows, lk.colorIds, lk.st.listPriceAmt, now).saleAboveList().forEach(r -> before.add(r.priceHistId));
            List<PriceRow> rest = lk.rows.stream().filter(r -> !ids.contains(r.priceHistId)).toList();
            for (PriceRow s : new PriceTimeline(rest, lk.colorIds, lk.st.listPriceAmt, now).saleAboveList())
                if (!before.contains(s.priceHistId))
                    bad.add(Map.of("styleId", lk.st.styleId, "priceHistId", s.priceHistId, "salePriceAmt", s.salePriceAmt));
        }
        if (!bad.isEmpty())
            throw new BusinessException(ErrorCode.PRICE_LIST_WITHDRAW_BLOCKED, "정가 행을 철회하면 판매가가 남은 정가보다 높아집니다. 그 판매가 행을 먼저 또는 함께 철회하세요.",
                    Map.of("salePriceRows", bad));
    }

    private long withdrawBy(long id, long adminId, String reason, String cn, LocalDateTime now, PriceAudit audit) {
        if (mapper.withdrawRowBy(id, adminId, reason, blankToNull(cn), null, now, audit) != 1)
            throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "가격 행 " + id + "이 이미 반영·철회됐습니다.");
        return id;
    }

    private void caches(StylePriceLock st, LocalDateTime now) {
        batch.writeCaches(st, locks.lockStyleRows(st.styleId), now);
    }

    /** special: 기준 한도를 넘어 결재가 필요한 특별 할인 (할인한도-5 수정 B). 응답과 결재 근거에서는 전부터 있던 이름 "한도 초과"로 남긴다 */
    private static StyleBasis basis(Locked lk, Pair p, boolean special) {
        DiscountLimit l = lk.lim;
        return new StyleBasis(lk.st.styleId, exact(p), p.sale().priceHistId, p.list() == null ? null : p.list().priceHistId, l.at(p.at()),
                l.styleOwn(p.at()) ? "STYLE_OVERRIDE" : "COMPANY_DEFAULT", special, l.basisAt(p.at()));
    }

    /** 한도로 판정할 쌍: 요청 행이 만드는 쌍과 스타일 전체 연장 구간. 복귀 행은 이미 나가던 가격으로 돌아가는 것이라 뺀다 */
    private static List<Pair> requestPairs(PriceTimeline tl, List<PriceRow> rows, List<PriceRow> own) {
        List<Pair> out = tl.pairs(own.stream().filter(r -> !"RESTORE".equals(r.priceChangeReasonCd)).toList());
        for (PriceRow r : own) {
            if (!r.waiting() || r.extendedSalePriceHistId == null) continue;
            PriceRow t = find(rows, r.extendedSalePriceHistId), old = find(rows, r.replacedRestorePriceHistId);
            if (t != null && old != null && r.applyStartAt.isAfter(old.applyStartAt)) out.addAll(tl.pairsOver(t, old.applyStartAt, r.applyStartAt));
        }
        return out;
    }

    private Map<String, Object> overLimit(Locked lk, Pair p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("styleId", lk.st.styleId);
        m.put("styleNo", mapper.findStyleNo(lk.st.styleId));
        m.put("discountRt", exact(p));
        m.put("limitRt", lk.lim.at(p.at()));
        m.put("at", p.at());
        return m;
    }

    /** 한도를 넘는 할인은 누구도 요청하거나 승인할 수 없다 (할인한도-6 A) */
    private static void requireWithinLimit(List<Map<String, Object>> blocked) {
        if (!blocked.isEmpty())
            throw new BusinessException(ErrorCode.PRICE_DISCOUNT_LIMIT_EXCEEDED, blocked.stream().map(b -> b.get("styleNo") + ": 할인율 " + b.get("discountRt") + "%, 한도 " + b.get("limitRt") + "%")
                    .collect(java.util.stream.Collectors.joining(", ", "할인 한도를 넘습니다. 한도를 먼저 올리세요. ", "")), Map.of("styles", blocked));
    }

    /** 결재 근거 원소: 기존 테스트 데이터와 같은 한글 키 (PC-275 A) */
    private static Map<String, Object> basisElement(StyleBasis b) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("스타일 ID", b.styleId());
        e.put("최대 할인율", b.maxDiscountRt());
        e.put("판매가 행 ID", b.salePriceHistId());
        e.put("근거 정가 행 ID", b.listPriceHistId());
        e.put("적용 한도", b.limitRt());
        e.put("한도 출처", b.limitSource());
        e.put("기준 한도", b.basisLimitRt());
        e.put("한도 초과", b.overLimit() ? "Y" : "N");
        return e;
    }

    /** 표시용 할인율 소수 둘째 자리 (반올림). 비교에는 쓰지 않는다 (PC-280 A) */
    private static BigDecimal exact(Pair p) {
        BigDecimal l = p.listAmt();
        BigDecimal s = p.sale().salePriceAmt;
        if (s.compareTo(l) >= 0) return BigDecimal.ZERO.setScale(2);
        return l.subtract(s).multiply(HUNDRED).divide(l, 2, RoundingMode.HALF_UP);
    }

    private static PriceRow find(List<PriceRow> rows, Long id) {
        if (id == null) return null;
        return rows.stream().filter(r -> r.priceHistId.longValue() == id).findFirst().orElse(null);
    }

    /** 반영된 스타일 전체 특가 연장의 새 복귀 행: 특가가 살아 있고 그 종료를 이 복귀 행의 요청이 바꿨다 */
    private static boolean extensionApplied(List<PriceRow> rows, PriceRow r) {
        if (r.extendedSalePriceHistId == null) return false;
        PriceRow t = find(rows, r.extendedSalePriceHistId);
        return t != null && t.revokedAt == null && t.endedAt == null && Objects.equals(t.applyEndChangeRequestId, r.priceChangeRequestId);
    }

    private static PriceRow byId(List<PriceRow> rows, long id) {
        return rows.stream().filter(r -> r.priceHistId == id).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.PRICE_REQUEST_NOT_FOUND, "가격 이력 행이 없습니다: " + id));
    }

    private static PriceHistInsert hist(long requestId, Line l) {
        PriceHistInsert h = new PriceHistInsert();
        h.priceChangeRequestId = requestId;
        h.styleId = l.styleId();
        h.styleColorId = l.styleColorId();
        h.skuId = l.skuId();
        h.priceRowTypeCd = l.priceRowTypeCd();
        switch (l.priceRowTypeCd()) {
            case "LIST_PRICE" -> h.listPriceAmt = l.amount();
            case "SALE_PRICE" -> h.salePriceAmt = l.amount();
            default -> h.extraPriceAmt = l.amount();
        }
        h.applyStartAt = l.applyStartAt();
        h.applyEndAt = l.applyEndAt();
        h.priceChangeReasonCd = l.priceChangeReasonCd();
        return h;
    }

    static final Set<String> END_REASONS = Set.of("CAMPAIGN_PLAN", "STOCK_CLEARANCE", "STOCK_SHORTAGE", "CORRECTION", "OTHER");

    private static void validateInput(String title, String desc, List<Line> lines, List<EndChange> ends, LocalDateTime now) {
        if (title == null || title.isBlank() || title.strip().length() > 67) throw invalid("제목은 1~67자입니다.");
        if (desc != null && desc.length() > 667) throw invalid("설명은 667자 이내입니다.");
        if (lines.isEmpty() && ends.isEmpty()) throw invalid("가격 행과 종료 변경이 모두 없습니다.");
        if (lines.size() + ends.size() > MAX_LINES) throw invalid("가격 행과 종료 변경은 합쳐 " + MAX_LINES + "개까지입니다.");
        Set<Long> targets = new HashSet<>();
        for (EndChange e : ends) {
            if (e.priceHistId() == null || e.newApplyEndAt() == null) throw invalid("종료 변경에는 대상 가격 이력 ID와 새 종료 일시가 필요합니다.");
            if (!targets.add(e.priceHistId())) throw invalid("같은 가격 행의 종료 변경이 두 번 있습니다: " + e.priceHistId());
            if (e.reasonCd() == null || !END_REASONS.contains(e.reasonCd())) throw invalid("종료 변경 사유가 잘못됐습니다: " + e.reasonCd());
            if (List.of("CORRECTION", "OTHER").contains(e.reasonCd()) && (e.reasonCn() == null || e.reasonCn().isBlank()))
                throw invalid("입력 오류 정정·기타 사유는 상세가 필수입니다 (PC-188 A).");
            if (e.reasonCn() != null && e.reasonCn().length() > 334) throw invalid("종료 변경 상세 사유는 334자 이내입니다.");
        }
        Set<String> keys = new HashSet<>();
        for (Line l : lines) {
            String m = lineProblem(l, now);
            if (m != null) throw invalid(m);
            if (!keys.add(l.styleId() + "|" + l.styleColorId() + "|" + l.skuId() + "|" + l.priceRowTypeCd() + "|" + l.applyStartAt()))
                throw invalid("같은 대상·종류·적용 시작의 가격 행이 두 번 있습니다 (PC-53 A).");
        }
    }


    /** 가격 행 한 줄의 값 검사. 틀리면 문구, 맞으면 null. 화면 요청과 엑셀 업로드(구현 IM-775 A)가 같이 쓴다 */
    static String lineProblem(Line l, LocalDateTime now) {
        String t = l.priceRowTypeCd();
        if (t == null || !List.of("LIST_PRICE", "SALE_PRICE", "SKU_EXTRA_PRICE").contains(t)) return "행 종류가 잘못됐습니다: " + t;
        if (l.styleId() == null) return "스타일 ID가 없습니다.";
        if (l.amount() == null || l.amount().scale() > 0 && l.amount().stripTrailingZeros().scale() > 0) return "금액이 없거나 원 단위가 아닙니다.";
        boolean extra = "SKU_EXTRA_PRICE".equals(t);
        if (extra ? l.amount().signum() < 0 : l.amount().signum() <= 0) return "금액은 " + (extra ? "0원 이상" : "0원보다 커야") + " 합니다.";
        if (l.amount().remainder(BigDecimal.TEN).signum() != 0) return "가격은 10원 단위입니다 (PC-39 A): " + l.amount();
        if (l.applyStartAt() == null || !l.applyStartAt().isAfter(now))
            return "적용 시작은 요청 시각 뒤여야 합니다 (IM-153 A): " + l.applyStartAt();
        if (l.applyEndAt() != null && (!"SALE_PRICE".equals(t) || !l.applyEndAt().isAfter(l.applyStartAt())))
            return "적용 종료는 판매가 행에만, 적용 시작보다 뒤로 둡니다.";
        if ("LIST_PRICE".equals(t) && (l.styleColorId() != null || l.skuId() != null)) return "정가 행은 스타일 단위입니다.";
        if ("SALE_PRICE".equals(t) && l.skuId() != null) return "판매가 행에는 SKU를 두지 않습니다.";
        if (extra && (l.skuId() == null || l.styleColorId() != null)) return "추가 금액 행은 SKU 단위입니다.";
        String r = l.priceChangeReasonCd();
        if (r == null || !REQUEST_REASONS.contains(r)) return "가격 변경 사유가 잘못됐습니다: " + r;
        if ("MARKDOWN".equals(r) && !"SALE_PRICE".equals(t)) return "마크다운은 판매가 행에만 씁니다.";
        if ("EXTRA_PRICE_CHANGE".equals(r) != extra && !"INITIAL".equals(r)) return "추가 금액 변경 사유는 추가 금액 행에만 씁니다.";
        return null;
    }

    private static void validateTarget(Line l, Locked lk) {
        if (l.styleColorId() != null && !lk.colorIds.contains(l.styleColorId()))
            throw invalid("컬러 " + l.styleColorId() + "는 스타일 " + l.styleId() + "의 컬러가 아닙니다.");
        if (l.skuId() != null && !lk.skuIds.contains(l.skuId()))
            throw invalid("SKU " + l.skuId() + "는 스타일 " + l.styleId() + "의 SKU가 아닙니다.");
    }

    private static void checkReason(String reasonCd, String reasonCn) {
        if (reasonCd == null || !MD_WITHDRAW_REASONS.contains(reasonCd)) throw invalid("철회 사유가 잘못됐습니다: " + reasonCd);
        if ("OTHER".equals(reasonCd) && (reasonCn == null || reasonCn.isBlank())) throw invalid("기타 사유는 상세가 필수입니다.");
        if (reasonCn != null && reasonCn.length() > 334) throw invalid("철회 상세는 334자 이내입니다.");
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.PRICE_REQUEST_INVALID, m);
    }
}
