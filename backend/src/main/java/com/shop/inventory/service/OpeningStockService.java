package com.shop.inventory.service;

import com.shop.common.actor.ActorContext;
import com.shop.common.actor.ActorType;
import com.shop.common.excel.ExcelForm;
import com.shop.common.excel.ExcelForm.Line;
import com.shop.common.excel.ExcelForm.RowError;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.AdjustStockRow;
import com.shop.inventory.domain.LedgerRow;
import com.shop.inventory.domain.OpeningStockRow;
import com.shop.inventory.mapper.StockMapper;
import com.shop.inventory.mapper.StockSetupMapper;
import com.shop.inventory.mapper.StocktakeMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 기초 재고 입력과 정정 (재고 IC-79 A·IC-82 A·IC-83 A·1차-8 A, 구현 IM-619 A·IM-622 A·IM-623 A).
 * <ul>
 *   <li>원장이 한 건도 없는 현재고에 한 번만: 사유 OPENING_STOCK, 키 OPENING:{현재고 ID}. 정상·불량만 받고 처리 칸·입고 예정은 비운다. 승인 없음.</li>
 *   <li>정상·불량이 모두 0이면 원장 없이 현재고 행만 둔다. 이전 시스템 일시(마지막 입고·출고, 판매 개시, 품절)는 엑셀로만 받는다.</li>
 *   <li>한 번에 여러 줄은 한 트랜잭션. 한 줄이라도 틀리면 모두 거부하고 틀린 줄을 전부 알려 준다.</li>
 *   <li>정정은 되돌리는 행(REVERSAL:)과 올바른 행(REPOST:)을 함께 넣고 한 번만 된다. 그 뒤 차이는 실사 조정으로 맞춘다.</li>
 * </ul>
 * 원장 유무는 현재고를 ID 순으로 잠근 뒤 다시 읽는다 (READ COMMITTED).
 */
@Service
public class OpeningStockService {

    public static final int EXCEL_MAX = 5_000;
    public static final int QTY_MAX = 100_000;
    public static final List<String> HEADERS = List.of("창고 코드", "SKU 번호", "정상 수량", "불량 수량", "업무 일자", "사유 설명",
            "마지막 생산 입고 일시", "마지막 출고 일시", "판매 개시 일시", "품절 시작 일시");

    /** 화면 입력 1줄 */
    public record Item(long skuId, int normalQty, int defectiveQty) {}

    /** 확인 화면과 저장 결과 1줄 */
    public record Row(int rowNo, long warehouseId, String warehouseNm, long skuId, String skuNo, String styleNm, String colorNm, String sizeCd,
                      int normalQty, int defectiveQty, LocalDate businessDt) {}

    /** 검사만 한 결과. 틀린 줄이 있으면 저장할 수 없다 */
    public record Check(int totalCnt, int ledgerCnt, long normalSum, long defectiveSum, List<RowError> errors, List<Row> rows) {}

    public record Saved(int savedCnt, int zeroCnt, List<Long> stockLedgerIds) {}

    public record Corrected(long stockId, long reversalLedgerId, Long repostLedgerId, int normalQty, int defectiveQty) {}

    private static final class Entry {
        int rowNo;
        Long warehouseId, skuId;
        String warehouseNm;
        Map<String, Object> sku;
        Integer normal, defective;
        LocalDate businessDt;
        String note;
        LocalDateTime lastInbound, lastOutbound, firstSellable, soldOut;

        Row view() {
            return new Row(rowNo, warehouseId, warehouseNm, skuId, s("skuNo"), s("styleNm"), s("colorNm"), s("sizeCd"), normal, defective, businessDt);
        }

        private String s(String k) { return (String) sku.get(k); }
    }

    private record Parsed(int total, List<Entry> ok, List<RowError> errors) {}

    private final StockSetupMapper mapper;
    private final StockMapper stocks;
    private final StocktakeMapper adjust;
    private final StockRowService stockRows;
    private final Clock clock;

    public OpeningStockService(StockSetupMapper mapper, StockMapper stocks, StocktakeMapper adjust, StockRowService stockRows, Clock clock) {
        this.mapper = mapper;
        this.stocks = stocks;
        this.adjust = adjust;
        this.stockRows = stockRows;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 입력

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Saved register(long warehouseId, List<Item> items, LocalDate businessDt, String note) {
        requireAdmin();
        if (items == null || items.isEmpty() || items.size() > 200) throw invalid("SKU는 1~200개입니다.");
        Map<String, Object> wh = warehouses("warehouseId").get(warehouseId);
        if (wh == null || !"Y".equals(wh.get("useYn"))) throw invalid("사용 중인 창고가 아닙니다: " + warehouseId);
        Map<Long, Map<String, Object>> skus = new HashMap<>();
        for (Map<String, Object> s : mapper.findSkusById(items.stream().map(Item::skuId).toList())) skus.put(id(s.get("skuId")), s);
        List<Entry> ok = new ArrayList<>();
        List<RowError> errors = new ArrayList<>();
        int n = 0;
        for (Item i : items) {
            Entry e = new Entry();
            e.rowNo = ++n;
            e.warehouseId = warehouseId;
            e.warehouseNm = (String) wh.get("warehouseNm");
            e.skuId = i.skuId();
            e.sku = skus.get(i.skuId());
            e.normal = i.normalQty();
            e.defective = i.defectiveQty();
            e.businessDt = businessDt;
            e.note = blank(note);
            if (e.sku == null) errors.add(new RowError(n, "없는 SKU입니다: " + i.skuId()));
            else ok.add(e);
        }
        common(ok, errors);
        if (!errors.isEmpty())
            throw new BusinessException(ErrorCode.OPENING_STOCK_INVALID, "틀린 줄이 있어 아무것도 저장하지 않았습니다: " + errors.get(0).message(), Map.of("errors", errors));
        return save(ok);
    }

    @Transactional(readOnly = true)
    public Check checkExcel(byte[] file, List<Long> scopes) {
        requireAdmin();
        Parsed p = parse(file, scopes);
        return new Check(p.total, (int) p.ok.stream().filter(e -> e.normal + e.defective > 0).count(), p.ok.stream().mapToLong(e -> e.normal).sum(),
                p.ok.stream().mapToLong(e -> e.defective).sum(), p.errors, p.ok.stream().map(Entry::view).toList());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Saved saveExcel(byte[] file, List<Long> scopes) {
        requireAdmin();
        Parsed p = parse(file, scopes);
        ExcelForm.rejectIfAny(p.errors);
        return save(p.ok);
    }

    private Parsed parse(byte[] file, List<Long> scopes) {
        List<Line> lines = ExcelForm.read(file, HEADERS, EXCEL_MAX);
        Map<Object, Map<String, Object>> whs = warehouses("warehouseCd");
        Map<String, Map<String, Object>> skus = new HashMap<>();
        Set<String> nos = new HashSet<>();
        for (Line l : lines) if (l.get(1) != null) nos.add(l.get(1));
        if (!nos.isEmpty()) for (Map<String, Object> s : mapper.findSkusByNo(nos)) skus.put((String) s.get("skuNo"), s);
        List<Entry> ok = new ArrayList<>();
        List<RowError> errors = new ArrayList<>();
        for (Line l : lines) {
            try {
                Entry e = new Entry();
                e.rowNo = l.rowNo();
                Map<String, Object> wh = whs.get(l.get(0));
                if (wh == null) throw new IllegalArgumentException("없는 창고 코드입니다: " + l.get(0));
                if (!"Y".equals(wh.get("useYn"))) throw new IllegalArgumentException("사용 중지한 창고입니다: " + l.get(0));
                e.warehouseId = id(wh.get("warehouseId"));
                e.warehouseNm = (String) wh.get("warehouseNm");
                if (!scopes.contains(-1L) && !scopes.contains(e.warehouseId)) throw new IllegalArgumentException("담당 창고가 아닙니다: " + l.get(0));
                e.sku = l.get(1) == null ? null : skus.get(l.get(1));
                if (e.sku == null) throw new IllegalArgumentException("없는 SKU 번호입니다: " + l.get(1));
                e.skuId = id(e.sku.get("skuId"));
                e.normal = qty(l.get(2), HEADERS.get(2));
                e.defective = qty(l.get(3), HEADERS.get(3));
                LocalDateTime dt = time(l.get(4), HEADERS.get(4));
                e.businessDt = dt == null ? null : dt.toLocalDate();
                e.note = l.get(5);
                e.lastInbound = time(l.get(6), HEADERS.get(6));
                e.lastOutbound = time(l.get(7), HEADERS.get(7));
                e.firstSellable = time(l.get(8), HEADERS.get(8));
                e.soldOut = time(l.get(9), HEADERS.get(9));
                ok.add(e);
            } catch (IllegalArgumentException x) {
                errors.add(new RowError(l.rowNo(), x.getMessage()));
            }
        }
        common(ok, errors);
        errors.sort(Comparator.comparingInt(RowError::rowNo));
        return new Parsed(lines.size(), ok, errors);
    }

    /** 화면·엑셀 공통 검사. 틀린 줄은 ok에서 빼고 errors에 더한다 */
    private void common(List<Entry> ok, List<RowError> errors) {
        LocalDateTime now = now();
        Map<String, Map<String, Object>> used = new HashMap<>();
        if (!ok.isEmpty())
            for (Map<String, Object> u : mapper.findUsedStocks(ok.stream().map(e -> e.skuId).distinct().toList()))
                used.put(id(u.get("skuId")) + ":" + id(u.get("warehouseId")), u);
        Map<String, Integer> seen = new HashMap<>();
        for (Iterator<Entry> it = ok.iterator(); it.hasNext(); ) {
            Entry e = it.next();
            String m = null, key = e.skuId + ":" + e.warehouseId;
            Integer before = seen.putIfAbsent(key, e.rowNo);
            Map<String, Object> u = used.get(key);
            if (before != null) m = before + "번째 줄과 같은 창고·SKU입니다.";
            else if (u != null) m = "Y".equals(u.get("ledgerYn")) ? "이미 재고가 입력된 SKU입니다. 실사 조정이나 창고 이동을 쓰세요: " + e.sku.get("skuNo")
                    : "원장 없이 수량만 있는 현재고입니다. 재고 대사로 먼저 확인하세요: " + e.sku.get("skuNo");
            else if (e.normal < 0 || e.defective < 0 || e.normal > QTY_MAX || e.defective > QTY_MAX) m = "수량은 0~" + QTY_MAX + "입니다.";
            else if (e.businessDt == null || e.businessDt.isAfter(now.toLocalDate())) m = "업무 일자는 오늘까지의 날짜로 꼭 넣어야 합니다.";
            else if (e.note != null && e.note.length() > 334) m = "사유 설명은 334자까지입니다.";
            else if (after(e.lastInbound, now) || after(e.lastOutbound, now) || after(e.firstSellable, now) || after(e.soldOut, now)) m = "이전 일시는 지금보다 늦을 수 없습니다.";
            else if (e.soldOut != null && (e.firstSellable == null || e.soldOut.isBefore(e.firstSellable))) m = "품절 시작 일시는 판매 개시 일시와 함께, 그보다 늦어야 합니다.";
            if (m != null) {
                errors.add(new RowError(e.rowNo, m));
                it.remove();
            }
        }
    }

    private Saved save(List<Entry> entries) {
        LocalDateTime now = now();
        TreeMap<Long, Entry> byStock = new TreeMap<>();
        entries.sort(Comparator.<Entry>comparingLong(e -> e.skuId).thenComparingLong(e -> e.warehouseId));
        for (Entry e : entries) {
            Long stockId = stockRows.ensure(e.skuId, e.warehouseId);
            if (stockId == null) throw invalid("현재고 행을 만들 수 없습니다. 창고가 중지되었는지 확인하세요: " + e.sku.get("skuNo"));
            byStock.put(stockId, e);
        }
        stocks.lockStocks(byStock.keySet());
        List<Map<String, Object>> used = mapper.findUsedStocks(entries.stream().map(e -> e.skuId).distinct().toList());   // 잠근 뒤 다시 읽음 (IC-82 A)
        for (Map<String, Object> u : used)
            if (byStock.containsKey(id(u.get("stockId"))))
                throw new BusinessException(ErrorCode.OPENING_STOCK_EXISTS, "그 사이 재고가 입력되었습니다: " + byStock.get(id(u.get("stockId"))).sku.get("skuNo"));
        List<Long> ledgers = new ArrayList<>();
        int zero = 0;
        for (Map.Entry<Long, Entry> x : byStock.entrySet()) {
            Entry e = x.getValue();
            boolean none = e.normal + e.defective == 0;
            if (none) zero++;
            if (none && e.lastInbound == null && e.lastOutbound == null && e.firstSellable == null) continue;
            OpeningStockRow o = new OpeningStockRow();
            o.stockId = x.getKey();
            o.normalQty = e.normal;
            o.defectiveQty = e.defective;
            o.lastProductionInboundAt = e.lastInbound;
            o.lastOutboundAt = e.lastOutbound;
            o.firstGeneralOrderableAt = e.firstSellable;
            o.soldOutAt = e.soldOut;
            o.now = now;
            mapper.applyOpening(o);
            if (!none) ledgers.add(ledger(x.getKey(), "OPENING:" + x.getKey(), e.businessDt, e.normal, e.defective, null, null, e.note));
        }
        return new Saved(ledgers.size(), zero, ledgers);
    }

    // ---------------------------------------------------------------- 정정

    /** 이 원장의 창고 (담당 범위 검사용). 기초 재고 원장이 아니면 404 */
    @Transactional(readOnly = true)
    public long warehouseOf(long ledgerId) {
        return id(opening(ledgerId).get("warehouseId"));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Corrected correct(long ledgerId, int normalQty, int defectiveQty, String reason) {
        requireAdmin();
        String note = blank(reason);
        if (note == null || note.length() > 334) throw invalid("정정 이유는 1~334자입니다.");
        if (normalQty < 0 || defectiveQty < 0 || normalQty > QTY_MAX || defectiveQty > QTY_MAX) throw invalid("수량은 0~" + QTY_MAX + "입니다.");
        Map<String, Object> l = opening(ledgerId);
        if (l.get("reversedId") != null || l.get("repostedFromId") != null)
            throw new BusinessException(ErrorCode.OPENING_STOCK_CORRECTED, "정정으로 생긴 행은 다시 정정하지 않습니다. 실사 조정을 쓰세요.");
        long stockId = id(l.get("stockId"));
        int n0 = num(l.get("normalQty")), d0 = num(l.get("defectiveQty"));
        if (n0 == normalQty && d0 == defectiveQty) throw invalid("지금 값과 같습니다.");
        AdjustStockRow s = adjust.lockStock(stockId);
        if (mapper.isReversed(ledgerId)) throw new BusinessException(ErrorCode.OPENING_STOCK_CORRECTED, "이미 정정한 기초 재고입니다. 실사 조정을 쓰세요.");
        s.normalDelta = normalQty - n0;
        s.defectiveDelta = defectiveQty - d0;
        if (s.normalQty + s.normalDelta < s.reservedQty + s.allocatedQty || s.defectiveQty + s.defectiveDelta < 0)
            throw new BusinessException(ErrorCode.STOCK_NOT_ENOUGH, "정정하면 재고가 모자랍니다. 지금 정상 " + s.normalQty + "(예약·할당 "
                    + (s.reservedQty + s.allocatedQty) + "), 불량 " + s.defectiveQty + "입니다.");
        s.now = now();
        adjust.adjustStock(s);
        LocalDate today = s.now.toLocalDate();
        long rev = ledger(stockId, "REVERSAL:" + ledgerId, today, -n0, -d0, ledgerId, null, note);
        Long rep = normalQty + defectiveQty == 0 ? null : ledger(stockId, "REPOST:" + ledgerId, today, normalQty, defectiveQty, null, ledgerId, note);
        return new Corrected(stockId, rev, rep, normalQty, defectiveQty);
    }

    // ---------------------------------------------------------------- 도우미

    private Map<String, Object> opening(long ledgerId) {
        Map<String, Object> l = mapper.findOpeningLedger(ledgerId);
        if (l == null) throw new BusinessException(ErrorCode.OPENING_STOCK_NOT_FOUND, "기초 재고 원장이 아닙니다: " + ledgerId);
        return l;
    }

    private long ledger(long stockId, String key, LocalDate dt, int n, int d, Long reversed, Long reposted, String note) {
        LedgerRow r = new LedgerRow();
        r.stockId = stockId;
        r.stockLedgerReasonCd = "OPENING_STOCK";
        r.ledgerKeyVal = key;
        r.businessDt = dt;
        r.normalDeltaQty = n;
        r.defectiveDeltaQty = d;
        r.reversedStockLedgerId = reversed;
        r.repostedFromStockLedgerId = reposted;
        r.reasonNoteCn = note;
        stocks.insertLedger(r);
        return r.stockLedgerId;
    }

    private Map<Object, Map<String, Object>> warehouses(String key) {
        Map<Object, Map<String, Object>> out = new HashMap<>();
        for (Map<String, Object> w : mapper.findWarehouses()) out.put(w.get(key), w);
        return out;
    }

    private static Integer qty(String v, String name) {
        if (v == null) return 0;
        try {
            return Integer.parseInt(v.replace(",", ""));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + "은(는) 정수입니다: " + v);
        }
    }

    private static LocalDateTime time(String v, String name) {
        if (v == null) return null;
        try {
            if (v.length() == 10) return LocalDate.parse(v).atStartOfDay();
            return LocalDateTime.parse(v.replace(' ', 'T'));
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(name + "은(는) 2026-12-17 또는 2026-12-17 09:00 형식입니다: " + v);
        }
    }

    private static boolean after(LocalDateTime t, LocalDateTime now) { return t != null && t.isAfter(now); }

    private static String blank(String v) { return v == null || v.isBlank() ? null : v.trim(); }

    private static long id(Object v) { return ((Number) v).longValue(); }

    private static int num(Object v) { return ((Number) v).intValue(); }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static void requireAdmin() {
        if (ActorContext.current().type() != ActorType.ADMIN) throw new BusinessException(ErrorCode.ADMIN_ACTOR_REQUIRED, "기초 재고는 관리자만 넣을 수 있습니다.");
    }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.OPENING_STOCK_INVALID, m); }
}
