package com.shop.inventory.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.LedgerRow;
import com.shop.inventory.domain.StockChange;
import com.shop.inventory.mapper.StockMapper;
import com.shop.product.service.SetComponentService;
import com.shop.product.service.SetComponentService.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;

/**
 * 세트 풀기·되묶기와 정정 (구현 결정 IM-277 A~IM-280 A, 재고 IC-373 A~IC-378 C, IC-502 A~IC-505 A, 재고 정책명세 "세트 풀기·되묶기").
 * <ul>
 *   <li>한 요청 = 세트 SKU 하나 × 창고 하나 × 세트 수량. 요청 키는 머리글 Idempotency-Key(UUID), 원장 키 {사유}:{요청 키}:{현재고 ID} (IC-103 A, IC-374 A).
 *       같은 키·같은 내용이면 처음 결과를, 다른 내용이면 409 (IM-278 A).</li>
 *   <li>잠금 순서 (IC-503 A): 세트 SKU 행 → 구성 행 → 검사 → 현재고 ID 순 → 원장 → 구성 행 누적·사용 일시. 월 마감 행 잠금·가마감 검사는 월 마감 테이블(2차)이 생기면 더한다.</li>
 *   <li>출고 쪽 행은 판매 가능 수량(정상 − 예약 − 할당) 이내 조건부 UPDATE, 0행이면 409 STOCK_NOT_ENOUGH. 되묶기는 구성 행마다 되묶기 누적 + 이번 ≤ 풀기 누적 (IC-375 A, IC-505 A, IM-279 A).</li>
 *   <li>그 창고에 세트·구성 SKU 현재고 행이 없으면 409. 이 처리는 현재고 행을 만들지 않는다 (IM-279 A).</li>
 *   <li>정정은 요청 키 단위: 모든 원장 행에 정정 행 REVERSAL:{원장 ID}, 새 수량이 0이 아니면 재기록 행 REPOST:{원장 ID}. 현재고에는 순차이만, 구성 행 누적에 차이를 반영하고 사용 일시·잠금은 그대로 (IC-504 A, IM-280 A).</li>
 * </ul>
 * 권한·창고 범위는 컨트롤러가 검사한다 (IM-281 A).
 */
@Service
public class SetConversionService {

    static final Pattern UUID_RE = Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    public enum Kind {
        BREAKDOWN("SET_BREAKDOWN_OUT", "SET_BREAKDOWN_IN"), ASSEMBLY("SET_ASSEMBLY_OUT", "SET_ASSEMBLY_IN");
        final String outReason, inReason;
        Kind(String out, String in) { this.outReason = out; this.inReason = in; }
    }

    public record StockQty(long stockId, long skuId, int normalQty) {}

    public record Result(String requestKey, String kindCd, long setSkuId, long warehouseId, int setQty, List<Long> ledgerIds, List<StockQty> stocks, boolean replayed) {}

    public record Corrected(String requestKey, int beforeSetQty, int afterSetQty, List<Long> reversalLedgerIds, List<Long> repostLedgerIds, List<StockQty> stocks) {}

    private final StockMapper mapper;
    private final SetComponentService sets;
    private final Clock clock;

    public SetConversionService(StockMapper mapper, SetComponentService sets, Clock clock) {
        this.mapper = mapper;
        this.sets = sets;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)   // 세트 SKU 잠금 뒤 읽기가 앞 트랜잭션 결과를 보게 (같은 키 재요청)
    public Result convert(Kind kind, long setSkuId, long warehouseId, int setQty, String requestKey) {
        requireAdmin();
        String key = requireKey(requestKey);
        if (setQty < 1 || setQty > 10_000) throw invalid("세트 수량은 1~10000입니다.");
        List<Component> comps = sets.lockForConversion(setSkuId, true);

        List<Map<String, Object>> done = mapper.findSetLedgers(key);
        if (!done.isEmpty()) return replay(kind, setSkuId, warehouseId, setQty, key, done);

        Long setStock = mapper.findStockId(setSkuId, warehouseId);
        if (setStock == null) throw new BusinessException(ErrorCode.SET_STOCK_ROW_MISSING, "이 창고에 세트 SKU 현재고 행이 없습니다: SKU " + setSkuId);
        Map<Long, Long> compStock = new LinkedHashMap<>();
        for (Component c : comps) {
            Long s = mapper.findStockId(c.componentSkuId(), warehouseId);
            if (s == null) throw new BusinessException(ErrorCode.SET_STOCK_ROW_MISSING, "이 창고에 구성 SKU 현재고 행이 없습니다: SKU " + c.componentSkuId());
            compStock.put(c.componentSkuId(), s);
        }
        if (kind == Kind.ASSEMBLY)
            for (Component c : comps)
                if (c.repackTotalQty() + setQty * c.componentQty() > c.breakdownTotalQty())
                    throw new BusinessException(ErrorCode.SET_ASSEMBLY_LIMIT, "풀어 둔 짝보다 많이 묶을 수 없습니다: 구성 SKU " + c.componentSkuId() + " 풀기 누적 "
                            + c.breakdownTotalQty() + ", 되묶기 누적 " + c.repackTotalQty() + ", 이번 " + setQty * c.componentQty(),
                            Map.of("componentSkuId", c.componentSkuId(), "maxSetQty", (c.breakdownTotalQty() - c.repackTotalQty()) / c.componentQty()));

        // 현재고 증감: 세트는 풀기 −, 되묶기 +. 구성은 반대 × 구성 수량
        int sign = kind == Kind.BREAKDOWN ? -1 : 1;
        Map<Long, Integer> delta = new TreeMap<>();
        delta.put(setStock, sign * setQty);
        for (Component c : comps) delta.merge(compStock.get(c.componentSkuId()), -sign * setQty * c.componentQty(), Integer::sum);
        LocalDateTime now = LocalDateTime.now(clock);
        mapper.lockStocks(delta.keySet());
        for (Map.Entry<Long, Integer> e : delta.entrySet()) change(e.getKey(), e.getValue(), now);

        List<Long> ledgerIds = new ArrayList<>();
        ledgerIds.add(ledger(setStock, kind == Kind.BREAKDOWN ? kind.outReason : kind.inReason, key, sign * setQty, now, null, null, null, null));
        for (Component c : comps) {
            long sid = compStock.get(c.componentSkuId());
            ledgerIds.add(ledger(sid, kind == Kind.BREAKDOWN ? kind.inReason : kind.outReason, key, -sign * setQty * c.componentQty(), now, null, null, null, null));
            int qty = setQty * c.componentQty();
            sets.recordUse(setSkuId, c.componentSkuId(), kind == Kind.BREAKDOWN ? qty : 0, kind == Kind.ASSEMBLY ? qty : 0, true, now);
        }
        return new Result(key, kind.name(), setSkuId, warehouseId, setQty, ledgerIds, quantities(delta.keySet()), false);
    }

    /** 요청 키 단위 정정 (IM-280 A). newSetQty 0이면 취소 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Corrected correct(String requestKey, int newSetQty, String reason) {
        requireAdmin();
        String key = requireKey(requestKey);
        String note = reason == null ? null : reason.trim();
        if (note == null || note.isEmpty() || note.length() > 334) throw invalid("정정 사유는 1~334자입니다.");
        if (newSetQty < 0 || newSetQty > 10_000) throw invalid("새 세트 수량은 0~10000입니다.");
        List<Map<String, Object>> rows0 = mapper.findSetLedgers(key);
        if (rows0.isEmpty()) throw new BusinessException(ErrorCode.SET_CONVERSION_NOT_FOUND, "이 요청 키의 풀기·되묶기가 없습니다: " + key);
        long setSkuId = setRow(rows0).skuId;
        List<Component> comps = sets.lockForConversion(setSkuId, false);
        List<Map<String, Object>> rows = mapper.findSetLedgers(key);   // 잠금 뒤 다시 읽음
        if (rows.stream().anyMatch(r -> truthy(r.get("REVERSED"))))
            throw new BusinessException(ErrorCode.SET_CONVERSION_CORRECTED, "이미 정정한 요청입니다: " + key);
        SetRow set = setRow(rows);
        int oldQty = Math.abs(set.delta);
        if (newSetQty == oldQty) throw invalid("새 세트 수량이 지금과 같습니다: " + oldQty);
        boolean breakdown = set.reason.startsWith("SET_BREAKDOWN");

        LocalDateTime now = LocalDateTime.now(clock);
        Map<Long, Integer> net = new TreeMap<>();
        for (Map<String, Object> r : rows) {
            int d = num(r.get("NORMAL_DELTA_QTY"));
            net.merge(id(r.get("STOCK_ID")), d / oldQty * newSetQty - d, Integer::sum);
        }
        mapper.lockStocks(net.keySet());
        for (Map.Entry<Long, Integer> e : net.entrySet()) if (e.getValue() != 0) change(e.getKey(), e.getValue(), now);

        List<Long> rev = new ArrayList<>(), rep = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            long lid = id(r.get("STOCK_LEDGER_ID")), sid = id(r.get("STOCK_ID"));
            String reason0 = (String) r.get("STOCK_LEDGER_REASON_CD");
            int d = num(r.get("NORMAL_DELTA_QTY"));
            rev.add(ledger(sid, reason0, null, -d, now, "REVERSAL:" + lid, lid, null, note));
            if (newSetQty > 0) rep.add(ledger(sid, reason0, null, d / oldQty * newSetQty, now, "REPOST:" + lid, null, lid, note));
        }
        for (Component c : comps) {
            int diff = (newSetQty - oldQty) * c.componentQty();
            int b = breakdown ? c.breakdownTotalQty() + diff : c.breakdownTotalQty(), p = breakdown ? c.repackTotalQty() : c.repackTotalQty() + diff;
            if (b < 0 || p < 0) throw new BusinessException(ErrorCode.SET_ASSEMBLY_LIMIT, "정정하면 구성 행 누적 수량이 0보다 작아집니다: 구성 SKU " + c.componentSkuId());
            if (p > b)   // 되묶기 누적 ≤ 풀기 누적을 정정 뒤에도 지킴 (IC-505 A, 반영 해석)
                throw new BusinessException(ErrorCode.SET_ASSEMBLY_LIMIT, "정정하면 되묶기 누적이 풀기 누적보다 커집니다: 구성 SKU " + c.componentSkuId() + " 풀기 누적 " + b + ", 되묶기 누적 " + p);
            sets.recordUse(setSkuId, c.componentSkuId(), breakdown ? diff : 0, breakdown ? 0 : diff, false, now);
        }
        return new Corrected(key, oldQty, newSetQty, rev, rep, quantities(net.keySet()));
    }

    /** 정정 대상 요청의 창고 (권한 범위 검사용, 없으면 null) */
    public Long warehouseOf(String requestKey) {
        String key = requireKey(requestKey);
        List<Map<String, Object>> rows = mapper.findSetLedgers(key);
        return rows.isEmpty() ? null : id(rows.get(0).get("WAREHOUSE_ID"));
    }

    // ================================================================ 도우미

    private Result replay(Kind kind, long setSkuId, long warehouseId, int setQty, String key, List<Map<String, Object>> done) {
        SetRow set = setRow(done);
        Long setStock = mapper.findStockId(setSkuId, warehouseId);
        String expect = kind == Kind.BREAKDOWN ? kind.outReason : kind.inReason;
        if (!set.reason.equals(expect) || set.skuId != setSkuId || !Objects.equals(setStock, set.stockId) || Math.abs(set.delta) != setQty)
            throw new BusinessException(ErrorCode.SET_REQUEST_KEY_REUSED, "같은 요청 키로 다른 풀기·되묶기를 했습니다: " + key);
        Set<Long> stocks = new TreeSet<>();
        List<Long> ids = new ArrayList<>();
        for (Map<String, Object> r : done) {
            ids.add(id(r.get("STOCK_LEDGER_ID")));
            stocks.add(id(r.get("STOCK_ID")));
        }
        return new Result(key, kind.name(), setSkuId, warehouseId, setQty, ids, quantities(stocks), true);
    }

    private record SetRow(long stockId, long skuId, String reason, int delta) {}

    /** 세트 행 = 사유가 풀기 출고 또는 되묶기 입고인 행 */
    private static SetRow setRow(List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) {
            String reason = (String) r.get("STOCK_LEDGER_REASON_CD");
            if ("SET_BREAKDOWN_OUT".equals(reason) || "SET_ASSEMBLY_IN".equals(reason))
                return new SetRow(id(r.get("STOCK_ID")), id(r.get("SKU_ID")), reason, num(r.get("NORMAL_DELTA_QTY")));
        }
        throw new IllegalStateException("세트 행이 없는 요청: " + rows);
    }

    private void change(long stockId, int normalDelta, LocalDateTime now) {
        StockChange c = new StockChange(stockId, 0, 0, null, now);
        c.normalDelta = normalDelta;
        if (mapper.changeNormalSellable(c) != 1)
            throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "판매 가능 수량이 모자랍니다: 현재고 " + stockId + ", 필요 " + (-normalDelta), Map.of("stockId", stockId));
    }

    private long ledger(long stockId, String reason, String requestKey, int delta, LocalDateTime now, String keyOverride, Long reversed, Long reposted, String note) {
        LedgerRow r = new LedgerRow();
        r.stockId = stockId;
        r.stockLedgerReasonCd = reason;
        r.ledgerKeyVal = keyOverride != null ? keyOverride : reason + ":" + requestKey + ":" + stockId;
        r.businessDt = now.toLocalDate();
        r.normalDeltaQty = delta;
        r.reversedStockLedgerId = reversed;
        r.repostedFromStockLedgerId = reposted;
        r.reasonNoteCn = note;
        mapper.insertLedger(r);
        return r.stockLedgerId;
    }

    private List<StockQty> quantities(Collection<Long> stockIds) {
        return mapper.findNormalQty(stockIds).stream()
                .map(m -> new StockQty(id(m.get("STOCK_ID")), id(m.get("SKU_ID")), num(m.get("NORMAL_QTY")))).toList();
    }

    private static String requireKey(String key) {
        if (key == null || !UUID_RE.matcher(key).matches())
            throw new BusinessException(ErrorCode.SET_REQUEST_KEY_REQUIRED, "요청 키 머리글 Idempotency-Key에 UUID가 필요합니다.");
        return key.toLowerCase(Locale.ROOT);
    }

    private static boolean truthy(Object v) {
        return v instanceof Number n ? n.intValue() != 0 : Boolean.TRUE.equals(v);
    }

    private static long id(Object v) {
        return ((Number) v).longValue();
    }

    private static int num(Object v) {
        return ((Number) v).intValue();
    }

    private static void requireAdmin() {
        if (ActorContext.current().type() != ActorType.ADMIN)
            throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "세트 풀기·되묶기는 관리자만 할 수 있습니다.");
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.SET_CONVERSION_INVALID, m);
    }
}
