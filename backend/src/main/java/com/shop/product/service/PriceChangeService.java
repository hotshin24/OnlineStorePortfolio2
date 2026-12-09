package com.shop.product.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.product.ProductProperties;
import com.shop.product.domain.PendingApproval;
import com.shop.product.domain.PriceAudit;
import com.shop.product.domain.PriceHistInsert;
import com.shop.product.domain.PriceRequestRow;
import com.shop.product.domain.PriceRow;
import com.shop.product.domain.StylePriceLock;
import com.shop.product.mapper.PriceBatchMapper;
import com.shop.product.mapper.PriceChangeMapper;
import com.shop.product.service.PriceTimeline.Pair;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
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
 *       SKU 추가 금액. 종료 변경(연장·앞당기기)과 엑셀 업로드는 이번 범위 밖 (IM-147 A).</li>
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
    private final ProductProperties props;
    private final Clock clock;

    public PriceChangeService(PriceChangeMapper mapper, PriceBatchMapper locks, PriceBatchService batch, ProductProperties props, Clock clock) {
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

    /** overlapChoices: 스타일 ID → EXCLUDE(이 스타일을 요청에서 뺌) 또는 WITHDRAW_EXISTING(겹치는 기존 예약 철회) (PC-58 A, IM-152 A) */
    public record CreateInput(String title, String desc, List<Line> lines, Map<Long, String> overlapChoices) {}

    public record StyleBasis(long styleId, BigDecimal maxDiscountRt, Long salePriceHistId, Long listPriceHistId, int limitRt,
                             String limitSource, boolean overLimit) {}

    public record Created(String requestNo, String approvalStatusCd, boolean approvalRequired, int targetStyleCnt, int targetPriceRowCnt,
                          int maxRequestedDiscountRt, int overLimitStyleCnt, List<StyleBasis> styles, List<Long> priceHistIds,
                          List<Long> supersededPriceHistIds) {}

    public record Decided(String requestNo, String approvalStatusCd, List<Long> withdrawnPriceHistIds) {}

    public record Withdrawn(String requestNo, List<Long> withdrawnPriceHistIds) {}

    // ================================================================ 요청 생성 (요청 완료)

    /** 대상 스타일의 브랜드 (컨트롤러의 브랜드 범위 검사용) */
    public List<Long> brandsOfStyles(Collection<Long> styleIds) {
        List<Long> ids = styleIds.stream().filter(Objects::nonNull).distinct().toList();
        return ids.isEmpty() ? List.of() : mapper.findStyleBrandIds(ids);
    }

    public List<Long> brandsOfRequest(String requestNo) {
        return brandsOfStyles(mapper.findRequestStyleIds(request(requestNo).priceChangeRequestId));
    }

    public List<Long> brandsOfHist(long priceHistId) {
        Long s = mapper.findHistStyleId(priceHistId);
        if (s == null) throw new BusinessException(ErrorCode.PRICE_REQUEST_NOT_FOUND, "가격 이력 행이 없습니다.");
        return brandsOfStyles(List.of(s));
    }

    @Transactional
    public Created create(long adminId, CreateInput in) {
        LocalDateTime now = LocalDateTime.now(clock);
        validateInput(in, now);
        TreeSet<Long> styleIds = new TreeSet<>();
        in.lines().forEach(l -> styleIds.add(l.styleId()));
        Map<Long, String> choices = in.overlapChoices() == null ? Map.of() : in.overlapChoices();
        for (Map.Entry<Long, String> e : choices.entrySet())
            if (!List.of("EXCLUDE", "WITHDRAW_EXISTING").contains(e.getValue()) || !styleIds.contains(e.getKey()))
                throw invalid("겹침 처리 선택은 요청 안 스타일의 EXCLUDE 또는 WITHDRAW_EXISTING입니다: " + e.getKey());

        // ① 잠금 (스타일 ID 순으로 SKU → 스타일 → 가격 행)
        Map<Long, Locked> locked = new LinkedHashMap<>();
        for (long s : styleIds) locked.put(s, lock(s));
        for (Line l : in.lines()) validateTarget(l, locked.get(l.styleId()));

        // ② 겹침: 선택이 없는 스타일이 기존 예약과 겹치면 409 (IM-152 A)
        List<Map<String, Object>> conflicts = new ArrayList<>();
        Map<Long, List<PriceRow[]>> overlapByStyle = new HashMap<>();   // [기존 행]마다 겹친 입력 줄 번호는 아래에서 다시 찾음
        for (long s : styleIds) {
            for (Line l : in.lines()) {
                if (l.styleId() != s || !"SALE_PRICE".equals(l.priceRowTypeCd())) continue;
                for (PriceRow x : locked.get(s).rows) {
                    if (!x.isSale() || x.appliedAt != null || "RESTORE".equals(x.priceChangeReasonCd) || !PriceTimeline.live(x)) continue;
                    if (!PriceTimeline.sameScope(x, l.styleColorId()) || !PriceTimeline.overlaps(x, l.applyStartAt(), l.applyEndAt())) continue;
                    overlapByStyle.computeIfAbsent(s, k -> new ArrayList<>()).add(new PriceRow[]{x});
                    if (!choices.containsKey(s)) {
                        Map<String, Object> c = new LinkedHashMap<>();
                        c.put("styleId", s);
                        c.put("styleColorId", l.styleColorId());
                        c.put("requestedApplyStartAt", l.applyStartAt());
                        c.put("requestedApplyEndAt", l.applyEndAt());
                        c.put("existingPriceHistId", x.priceHistId);
                        c.put("existingPriceChangeRequestId", x.priceChangeRequestId);
                        c.put("existingSalePriceAmt", x.salePriceAmt);
                        c.put("existingApplyStartAt", x.applyStartAt);
                        c.put("existingApplyEndAt", x.applyEndAt);
                        conflicts.add(c);
                    }
                }
            }
        }
        if (!conflicts.isEmpty())
            throw new BusinessException(ErrorCode.PRICE_SCHEDULE_OVERLAP, "기존 가격 예약과 기간이 겹칩니다. 스타일마다 제외 또는 기존 예약 철회를 골라 다시 요청하세요.",
                    Map.of("overlaps", conflicts));
        List<Line> lines = in.lines().stream().filter(l -> !"EXCLUDE".equals(choices.get(l.styleId()))).toList();
        if (lines.isEmpty()) throw invalid("모든 스타일을 제외해 요청할 가격 행이 없습니다.");
        styleIds.removeIf(s -> "EXCLUDE".equals(choices.get(s)));

        // ③ 요청 행 (작성 중)
        PriceRequestRow req = new PriceRequestRow();
        req.priceChangeTitleNm = in.title().strip();
        req.priceChangeDesc = in.desc() == null || in.desc().isBlank() ? null : in.desc().strip();
        req.requestedByAdminId = adminId;
        req.requestDefaultMaxDiscountRt = props.maxDiscountRateDefault();
        insertWithNumber(req, now);

        // ④ 가격 행과 복귀 행, 기존 예약 대체
        PriceAudit audit = new PriceAudit();
        List<Long> histIds = new ArrayList<>();
        List<Long> superseded = new ArrayList<>();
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
            PriceTimeline before = new PriceTimeline(lk.rows.stream().filter(r -> !replace.containsKey(r.priceHistId)).toList(), lk.colorIds, lk.st.listPriceAmt, now);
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
                PriceHistInsert h = new PriceHistInsert();
                h.priceChangeRequestId = req.priceChangeRequestId;
                h.styleId = s;
                h.priceRowTypeCd = "SALE_PRICE";
                h.salePriceAmt = back.salePriceAmt;
                h.applyStartAt = l.applyEndAt();
                h.priceChangeReasonCd = "RESTORE";
                h.previousPriceHistId = back.priceHistId;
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
        }

        // ⑤ 다시 읽어 판매가 ≤ 정가와 할인율 판정
        int rowCnt = 0, overCnt = 0;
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
            rowCnt += own.size();
            PriceTimeline tl = new PriceTimeline(rows, lk.colorIds, lk.st.listPriceAmt, now);
            for (PriceRow b : tl.saleAboveList())
                if (!beforeIds.contains(b.priceHistId))
                    throw invalid("판매가가 정가보다 높아집니다: 스타일 " + s + " 판매가 행 " + b.priceHistId + " " + b.salePriceAmt + "원 (PC-5 A, PC-268 A)");
            Pair p = tl.maxPair(own);
            if (p == null) continue;
            StyleBasis sb = basis(lk.st, p, req.requestDefaultMaxDiscountRt);
            bases.add(sb);
            basisJson.add(basisElement(sb));
            if (sb.overLimit()) overCnt++;
            if (overall == null || p.deeper(overall)) overall = p;
        }
        req.requestedAt = now;
        req.targetStyleCnt = styleIds.size();
        req.targetPriceRowCnt = rowCnt;
        req.maxRequestedDiscountRt = overall == null ? 0 : exact(overall).setScale(0, RoundingMode.CEILING).intValue();
        req.overLimitStyleCnt = overCnt;
        req.approvalBasisJson = basisJson.isEmpty() ? null : JSON.writeValueAsString(basisJson);
        req.approvalRequiredYn = overCnt > 0 ? "Y" : "N";
        req.priceChangeApprovalStatusCd = overCnt > 0 ? "PENDING" : "NOT_REQUIRED";
        if (mapper.completeRequest(req, audit) != 1) throw new IllegalStateException("가격 변경 요청 " + req.priceChangeRequestId + " 완료 실패");

        // ⑥ 캐시 (다음 예약가)
        for (long s : styleIds) caches(locked.get(s).st, now);
        return new Created(req.priceChangeRequestNo, req.priceChangeApprovalStatusCd, overCnt > 0, req.targetStyleCnt, rowCnt,
                req.maxRequestedDiscountRt, overCnt, bases, histIds, superseded);
    }

    // ================================================================ 결재

    @Transactional
    public Decided approve(long adminId, String requestNo, String comment) {
        LocalDateTime now = LocalDateTime.now(clock);
        PriceRequestRow req = request(requestNo);
        Map<Long, Locked> locked = lockRequest(req.priceChangeRequestId);
        PendingApproval p = pending(req, adminId, now);
        // 승인 재검사: 스타일별 결재 근거의 근거 행 금액과 지금 계산을 나눗셈 없이 비교 (PC-275 A, PC-280 A, PC-282 A, IM-155 A)
        Map<Long, JsonNode> basis = new HashMap<>();
        if (req.approvalBasisJson != null)
            for (JsonNode e : JSON.readTree(req.approvalBasisJson)) basis.put(e.path("스타일 ID").asLong(), e);
        List<Map<String, Object>> changed = new ArrayList<>();
        for (Locked lk : locked.values()) {
            List<PriceRow> own = asPending(lk.rows, req.priceChangeRequestId);
            PriceTimeline tl = new PriceTimeline(lk.rows, lk.colorIds, lk.st.listPriceAmt, now);
            Pair cur = tl.maxPair(own);
            if (cur == null) continue;
            StyleBasis nb = basis(lk.st, cur, req.requestDefaultMaxDiscountRt);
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
        for (Locked lk : locked.values()) caches(lk.st, now);
        return new Decided(req.priceChangeRequestNo, "APPROVED", List.of());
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
        return new Decided(req.priceChangeRequestNo, "REJECTED", out);
    }

    // ================================================================ 철회

    @Transactional
    public Withdrawn withdrawRequest(long adminId, String requestNo, String reasonCd, String reasonCn) {
        checkReason(reasonCd, reasonCn);
        LocalDateTime now = LocalDateTime.now(clock);
        PriceRequestRow req = request(requestNo);
        Map<Long, Locked> locked = lockRequest(req.priceChangeRequestId);
        PriceRequestRow cur = mapper.findRequestById(req.priceChangeRequestId);
        if (cur.withdrawnAt != null || !List.of("NOT_REQUIRED", "APPROVED", "PENDING").contains(cur.priceChangeApprovalStatusCd))
            throw new BusinessException(ErrorCode.PRICE_REQUEST_STATE_CONFLICT, "이미 철회·반려·기한 경과한 요청입니다.");
        Map<Long, PriceRow> set = new LinkedHashMap<>();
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
            boolean specialAlive = lk.rows.stream().anyMatch(x -> x.isSale() && x.styleColorId == null && x.withdrawnAt == null && x.endedAt == null
                    && (Objects.equals(x.priceHistId, r.extendedSalePriceHistId)
                    || (Objects.equals(x.priceChangeRequestId, r.priceChangeRequestId) && r.applyStartAt.equals(x.applyEndAt))));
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

    // ================================================================ 조회

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(String status, String approval, LocalDateTime from, LocalDateTime to, Integer limit) {
        int n = limit == null ? 50 : Math.min(Math.max(limit, 1), 200);
        return mapper.findRequests(status, approval, from, to, n);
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
        m.put("requestedByAdminId", r.requestedByAdminId);
        m.put("requestedAt", r.requestedAt);
        m.put("targetStyleCnt", r.targetStyleCnt);
        m.put("targetPriceRowCnt", r.targetPriceRowCnt);
        m.put("maxRequestedDiscountRt", r.maxRequestedDiscountRt);
        m.put("overLimitStyleCnt", r.overLimitStyleCnt);
        m.put("requestDefaultMaxDiscountRt", r.requestDefaultMaxDiscountRt);
        m.put("approvalBasis", r.approvalBasisJson == null ? null : JSON.readTree(r.approvalBasisJson));
        m.put("approvedByAdminId", r.approvedByAdminId);
        m.put("approvalDecidedAt", r.approvalDecidedAt);
        m.put("approvalComment", r.approvalCommentCn);
        m.put("withdrawnAt", r.withdrawnAt);
        m.put("withdrawnByAdminId", r.withdrawnByAdminId);
        m.put("withdrawalReasonCd", r.priceWithdrawalReasonCd);
        m.put("withdrawalReasonCn", r.priceWithdrawalReasonCn);
        m.put("rows", mapper.findRequestHists(r.priceChangeRequestId));
        return m;
    }

    // ================================================================ 도우미

    /** 잠근 스타일과 그 가격 행 */
    record Locked(StylePriceLock st, List<PriceRow> rows, List<Long> colorIds, List<Long> skuIds) {}

    private Locked lock(long styleId) {
        locks.lockStyleSkus(styleId);
        StylePriceLock st = locks.lockStyle(styleId);
        if (st == null) throw invalid("스타일이 없습니다: " + styleId);
        return new Locked(st, locks.lockStyleRows(styleId), locks.findStyleColorIds(styleId), locks.findSkuIds(styleId));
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
        if (Objects.equals(p.requestedByAdminId, adminId))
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

    private StyleBasis basis(StylePriceLock st, Pair p, Integer requestDefault) {
        int limit = st.maxDiscountRt != null ? st.maxDiscountRt : requestDefault != null ? requestDefault : props.maxDiscountRateDefault();
        String source = st.maxDiscountRt != null ? "STYLE_OVERRIDE" : "COMPANY_DEFAULT";
        boolean over = PriceBatchService.overLimit(p.sale().salePriceAmt, p.listAmt(), limit);
        return new StyleBasis(st.styleId, exact(p), p.sale().priceHistId, p.list() == null ? null : p.list().priceHistId, limit, source, over);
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

    private static void validateInput(CreateInput in, LocalDateTime now) {
        if (in.title() == null || in.title().isBlank() || in.title().strip().length() > 67) throw invalid("제목은 1~67자입니다.");
        if (in.desc() != null && in.desc().length() > 667) throw invalid("설명은 667자 이내입니다.");
        if (in.lines() == null || in.lines().isEmpty()) throw invalid("가격 행이 없습니다.");
        if (in.lines().size() > MAX_LINES) throw invalid("가격 행은 " + MAX_LINES + "개까지입니다.");
        Set<String> keys = new HashSet<>();
        for (Line l : in.lines()) {
            String t = l.priceRowTypeCd();
            if (t == null || !List.of("LIST_PRICE", "SALE_PRICE", "SKU_EXTRA_PRICE").contains(t)) throw invalid("행 종류가 잘못됐습니다: " + t);
            if (l.styleId() == null) throw invalid("스타일 ID가 없습니다.");
            if (l.amount() == null || l.amount().scale() > 0 && l.amount().stripTrailingZeros().scale() > 0) throw invalid("금액이 없거나 원 단위가 아닙니다.");
            boolean extra = "SKU_EXTRA_PRICE".equals(t);
            if (extra ? l.amount().signum() < 0 : l.amount().signum() <= 0) throw invalid("금액은 " + (extra ? "0원 이상" : "0원보다 커야") + " 합니다.");
            if (l.amount().remainder(BigDecimal.TEN).signum() != 0) throw invalid("가격은 10원 단위입니다 (PC-39 A): " + l.amount());
            if (l.applyStartAt() == null || !l.applyStartAt().isAfter(now))
                throw invalid("적용 시작은 요청 시각 뒤여야 합니다 (IM-153 A): " + l.applyStartAt());
            if (l.applyEndAt() != null && (!"SALE_PRICE".equals(t) || !l.applyEndAt().isAfter(l.applyStartAt())))
                throw invalid("적용 종료는 판매가 행에만, 적용 시작보다 뒤로 둡니다.");
            if ("LIST_PRICE".equals(t) && (l.styleColorId() != null || l.skuId() != null)) throw invalid("정가 행은 스타일 단위입니다.");
            if ("SALE_PRICE".equals(t) && l.skuId() != null) throw invalid("판매가 행에는 SKU를 두지 않습니다.");
            if (extra && (l.skuId() == null || l.styleColorId() != null)) throw invalid("추가 금액 행은 SKU 단위입니다.");
            String r = l.priceChangeReasonCd();
            if (r == null || !REQUEST_REASONS.contains(r)) throw invalid("가격 변경 사유가 잘못됐습니다: " + r);
            if ("MARKDOWN".equals(r) && !"SALE_PRICE".equals(t)) throw invalid("마크다운은 판매가 행에만 씁니다.");
            if ("EXTRA_PRICE_CHANGE".equals(r) != extra && !"INITIAL".equals(r)) throw invalid("추가 금액 변경 사유는 추가 금액 행에만 씁니다.");
            if (!keys.add(l.styleId() + "|" + l.styleColorId() + "|" + l.skuId() + "|" + t + "|" + l.applyStartAt()))
                throw invalid("같은 대상·종류·적용 시작의 가격 행이 두 번 있습니다 (PC-53 A).");
        }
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
