package com.shop.batch;

import com.shop.batch.BatchRunner.BatchContext;
import com.shop.common.persistence.DbErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 돈과 재고의 합계 검증 (STB-52)과, 주문 상품을 모두 보는 주문 규칙 3개 (STB-30 C). 큰 표를 번호 구간으로 나눠 읽되, 규칙 하나는 한 순간의 자료로 본다.
 * <ul>
 *   <li>규칙마다 읽기 전용 REPEATABLE READ 트랜잭션 하나. 첫 문장이 기준 시각과 번호의 끝, 전체 행 수를 읽고 모든 구간이 그 순간의 값을 본다.
 *       앱의 기본 READ COMMITTED로 묶으면 구간마다 시점이 달라진다.</li>
 *   <li>구간의 끝은 늘 미만이다. 본 행 수가 전체와 다르거나, 못 읽은 구간이 있거나, 견줄 상대가 하나도 없거나, 시간을 넘기거나, 멈추면 통과가 아니라 미검증이다. 그때까지 찾은 위반은 남긴다.</li>
 *   <li>문장 하나가 시간 한도로 멈춰도 접속이 그대로면 같은 순간의 자료가 남아 다음 구간을 잇는다. 접속이 바뀌었으면 멈춘다.</li>
 *   <li>멈춘 검증은 이어 붙이지 않고 다음 실행이 처음부터 다시 본다. 이어 붙이면 앞뒤가 다른 순간의 자료이고, 결과는 실행마다 따로라 위반 수가 두 번 세어지지 않는다. 어디까지 봤는지는 readTo에 남긴다.</li>
 *   <li>진행 일시는 다른 접속으로 바로 커밋한다. 이 트랜잭션은 읽기 전용이다.</li>
 * </ul>
 */
@Component
public class SumChecks {

    /** @param table 번호와 행 수를 세는 표. null이면 나누지 않고 행 수도 세지 않는다 @param width 한 구간의 번호 폭 (STOCK_LEDGER_SUM은 실제 현재고 행 수) */
    public record Rule(String code, String table, String idCol, long width) {}

    /** 폭은 제안값. 대용량 DB에서 재어 정한다 */
    public static final List<Rule> INVENTORY = List.of(new Rule("STOCK_LEDGER_SUM", "INV_STOCK", "STOCK_ID", 1_000));
    public static final List<Rule> PAYMENT = List.of(new Rule("PAYMENT_CANCELED_SUM", "PAY_PAYMENT", "PAYMENT_ID", 100_000), new Rule("REFUND_PENDING_SUM", "PAY_PAYMENT", "PAYMENT_ID", 100_000),
            new Rule("REFUND_REQUEST_DONE_SUM", "PAY_REFUND_REQUEST", "REFUND_REQUEST_ID", Long.MAX_VALUE), new Rule("SHORTAGE_THREE_WAY", null, null, Long.MAX_VALUE),
            new Rule("DEPOSIT_BALANCE_SUM", "MBR_MEMBER", "MEMBER_ID", 100_000), new Rule("DEPOSIT_RESTORE_SUM", "PAY_DEPOSIT_LEDGER", "DEPOSIT_LEDGER_ID", 10_000));
    public static final List<Rule> ORDER = List.of(new Rule("RETURN_THREE_WAY", "PRD_SKU", "SKU_ID", 500),
            new Rule("ITEM_PRICE_OWNERSHIP", "ORD_ORDER_ITEM", "ORDER_ITEM_ID", 100_000), new Rule("ORDERED_BEFORE_DISPLAY", "ORD_ORDER_ITEM", "ORDER_ITEM_ID", 100_000),
            new Rule("STATUS_HIST_CHAIN", "ORD_ORDER_ITEM", "ORDER_ITEM_ID", 50_000));
    /** 옛 반품 가운데 신청과 대조하지 못한 것을 세는 구간 */
    private static final Rule NOT_COMPARED = new Rule("RETURN_NOT_COMPARED", "ORD_ORDER_ITEM_DETAIL", "ORDER_ITEM_ID", 200_000);

    /** 구간 하나에서 읽는 위반 번호의 상한. 닿으면 수가 정확하지 않다 */
    static final int SLICE_MAX = 1_000;
    /** 최근 것만 보는 규칙의 기간 */
    static final int SINCE_DAYS = 8;
    private static final Logger log = LoggerFactory.getLogger(SumChecks.class);

    /** 첫 문장이 읽은 것 */
    public static class Head {
        public LocalDateTime baseAt;
        public long connectionId;
        public Long minId;
        public Long maxId;
        public long total;
    }

    private final SumCheckMapper mapper;
    private final PlatformTransactionManager tm;
    private final BatchPolicy policy;
    /** 시험이 구간 사이에 끼어드는 자리 */
    Runnable betweenSlices = () -> {};

    public SumChecks(SumCheckMapper mapper, PlatformTransactionManager tm, BatchPolicy policy) {
        this.mapper = mapper;
        this.tm = tm;
        this.policy = policy;
    }

    private static final class Read {
        long violations, seen, notCompared, compared;
        int slices;
        long slowestNanos;
        Long readTo;
        boolean atLeast;
        final List<String> failed = new ArrayList<>();
        String stopped;
    }

    private interface Slice {
        void read(long from, long to);
    }

    /** 규칙 하나를 보고 결과를 item에 적는다. 돌려주는 값은 찾은 위반 수 */
    long check(BatchContext ctx, Rule rule, Map<String, Object> item) {
        TransactionTemplate snapshot = new TransactionTemplate(tm);
        snapshot.setReadOnly(true);
        snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        snapshot.setTimeout((int) policy.checkRuleLimit().toSeconds());
        List<String> rows = new ArrayList<>();
        Read r = new Read();
        long[] total = {-1};
        long started = System.nanoTime();
        try {
            snapshot.executeWithoutResult(s -> {
                Head h = rule.table() == null ? null : mapper.head(rule.table(), rule.idCol());
                LocalDateTime since = ctx.now().minusDays(SINCE_DAYS);
                if (h != null) {
                    item.put("baseAt", h.baseAt.toString());
                    total[0] = h.total;
                }
                slices(ctx, rule, h, r, (from, to) -> {
                    List<String> found = mapper.find(rule.code(), from, to, since, SLICE_MAX);
                    long seen = h == null ? 0 : mapper.seen(rule.table(), rule.idCol(), from, to);
                    r.seen += seen;
                    r.violations += found.size();
                    r.atLeast |= found.size() == SLICE_MAX;
                    found.stream().limit(Math.max(0, DailyChecks.SAMPLE_MAX - rows.size())).forEach(rows::add);
                });
                if (rule.code().equals("RETURN_THREE_WAY") && r.stopped == null) {
                    slices(ctx, NOT_COMPARED, mapper.head(NOT_COMPARED.table(), NOT_COMPARED.idCol()), r, (from, to) -> {
                        r.notCompared += mapper.returnsNotCompared(from, to);
                        r.compared += mapper.returnsCompared(from, to);
                    });
                    item.put("compared", r.compared);
                    item.put("notCompared", r.notCompared);
                }
            });
        } catch (RuntimeException e) {   // 시간 초과, 끊긴 접속
            log.warn("합계 검증 {} 멈춤", rule.code(), DbErrors.forLog(e));
            r.stopped = e.getClass().getSimpleName();
        }
        boolean nothingCompared = r.compared == 0 && r.notCompared > 0;   // 반품이 있는데 신청과 하나도 견주지 못했으면 통과라고 하지 않는다 (5번 D37)
        boolean complete = !nothingCompared && r.stopped == null && r.failed.isEmpty() && (total[0] < 0 || r.seen == total[0]);
        item.put("violations", r.violations);
        if (r.atLeast) item.put("violationsAtLeast", true);
        if (!rows.isEmpty()) item.put("rows", rows);
        item.put("slices", r.slices);
        item.put("tookMs", (System.nanoTime() - started) / 1_000_000);
        item.put("slowestSliceMs", r.slowestNanos / 1_000_000);
        if (!complete && r.readTo != null) item.put("readTo", r.readTo);
        if (!r.failed.isEmpty()) item.put("failedSlices", r.failed);
        if (total[0] >= 0) {
            item.put("rowsSeen", r.seen);
            item.put("rowsTotal", total[0]);
        }
        if (r.stopped != null) item.put("error", r.stopped);
        item.put("status", !complete ? DailyChecks.UNVERIFIED : r.violations > 0 ? DailyChecks.VIOLATED : DailyChecks.PASSED);
        return r.violations;
    }

    private void slices(BatchContext ctx, Rule rule, Head h, Read r, Slice work) {
        if (h != null && h.minId == null) return;   // 빈 표
        long min = h == null ? 0 : h.minId, end = h == null ? 1 : h.maxId + 1;
        for (long from = min; from < end; ) {
            r.stopped = ctx.stopReason();
            if (r.stopped != null) return;
            long to = end - from <= rule.width() ? end : from + rule.width();
            long started = System.nanoTime();
            try {
                if (rule.code().equals("STOCK_LEDGER_SUM")) {
                    Long last = mapper.stockSliceLast(from, h.maxId, rule.width());
                    if (last == null || last < from || last > h.maxId) {
                        r.stopped = "재고 구간 경계를 읽지 못함";
                        return;
                    }
                    to = last + 1;
                }
                work.read(from, to);
                r.slices++;
                if (r.failed.isEmpty() && !rule.code().equals(NOT_COMPARED.code())) r.readTo = to - 1;   // 빠진 구간 없이 본 끝
            } catch (DataAccessException e) {
                log.warn("합계 검증 {} 구간 {}~{} 실패", rule.code(), from, to - 1, DbErrors.forLog(e));
                r.failed.add(rule.code().equals(NOT_COMPARED.code()) ? NOT_COMPARED.code() + ":" + from + "~" + (to - 1) : from + "~" + (to - 1));
                if (h == null || !sameConnection(h.connectionId)) {
                    r.stopped = e.getClass().getSimpleName();
                    return;
                }
            }
            r.slowestNanos = Math.max(r.slowestNanos, System.nanoTime() - started);
            ctx.progress();
            betweenSlices.run();
            from = to;
        }
    }

    /** 접속이 바뀌었으면 처음 순간의 자료가 아니다 */
    private boolean sameConnection(long id) {
        try {
            return mapper.connectionId() == id;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
