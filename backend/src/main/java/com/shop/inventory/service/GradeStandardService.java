package com.shop.inventory.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.IdRow;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inventory.domain.GradeDefaultChange;
import com.shop.inventory.domain.GradeStandardRow;
import com.shop.inventory.mapper.GradeStandardMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 재고 등급 기준 (재고 IC-309 A~IC-315 A, 구현 IM-632 A~IM-637 A). 1차에는 "등급 없음" 버전만 만들고 A·B·C는 조회만 한다 (IM-632 A).
 * <ul>
 *   <li>발행: 승인 관리자가 요청 관리자를 지정해 한 번에 저장 (IC-451 A, IM-633 A). 직전 버전은 새 시작일 전날로 끝낸다. 시작 전 버전은 하나만 둔다.</li>
 *   <li>시작일이 오늘이면 같은 트랜잭션에서, 미래면 일 배치 INV_GRADE_STANDARD_APPLY(매일 00:05)가 수동 지정 N인 현재고에 기본값을 넣는다 (IC-315 A, IC-463 A, IM-634 A).</li>
 *   <li>시작 전 버전은 취소할 수 있다: 사용 안 함으로 남기고 직전 버전의 종료일을 비운다 (IM-635 A).</li>
 * </ul>
 * 잠금 순서: 등급 없음 기준 행 → 현재고 ID 순. 새 현재고 행을 만드는 쪽(StockRowService)은 기준 행을 공유 잠금으로 읽어 옛 기본값으로 만든 행이 적용에서 빠지지 않는다.
 */
@Service
public class GradeStandardService {

    public static final String JOB = "INV_GRADE_STANDARD_APPLY";
    static final int SOLD_OUT_LIMIT = 100;
    static final int MAX_QTY = 100_000;
    /** 등급 없음에 쓰는 개정 사유 (IC-450 A). 등급 구간·산정 방식 변경은 A·B·C 사유, 최초 등록은 시드 */
    public static final Set<String> REASONS = Set.of("DEFAULT_QTY_CHANGE", "CORRECTION", "OTHER");

    /** previousId: 화면에서 본 지금 버전. 그사이 다른 버전이 생겼으면 막는다 */
    public record Input(LocalDate applyStartDt, int safetyQty, Integer reorderQty, int storageSafetyQty, Integer storageReorderQty,
                        String reasonCd, String reasonCn, LocalDate reviewDueDt, Long previousId) {}

    private final GradeStandardMapper mapper;
    private final BatchRunner runner;
    private final Clock clock;
    private final TransactionTemplate tx;

    public GradeStandardService(GradeStandardMapper mapper, BatchRunner runner, Clock clock, PlatformTransactionManager tm) {
        this.mapper = mapper;
        this.runner = runner;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);   // 잠금을 얻은 뒤 최신 커밋을 본다
    }

    public List<Map<String, Object>> list(String grade, boolean reviewOverdue) {
        if (grade != null && !Set.of("A", "B", "C", "NONE").contains(grade)) throw invalid("등급은 A, B, C, NONE 중 하나입니다.");
        return mapper.findAll(grade, today(), reviewOverdue);
    }

    public Map<String, Object> detail(long id) {
        Map<String, Object> r = mapper.findOne(id, today());
        if (r == null) throw new BusinessException(ErrorCode.GRADE_STANDARD_NOT_FOUND, "재고 등급 기준을 찾을 수 없습니다.");
        return r;
    }

    /** 지금 현재고에 넣으면 바뀔 행 수, 새로 품절될 SKU와 품절이 풀릴 SKU (IM-637 A). 저장할 때는 그때의 재고로 다시 계산된다 */
    public Map<String, Object> preview(int safetyQty, Integer reorderQty, int storageSafetyQty, Integer storageReorderQty) {
        checkQty(safetyQty, reorderQty, storageSafetyQty, storageReorderQty);
        LocalDateTime now = now();
        GradeDefaultChange f = new GradeDefaultChange(List.of(), safetyQty, reorderQty, now), s = new GradeDefaultChange(List.of(), storageSafetyQty, storageReorderQty, now);
        Map<String, Object> out = new LinkedHashMap<>(mapper.previewCounts(f, s));
        out.put("newSoldOutSkus", mapper.previewSoldOut(f, s, SOLD_OUT_LIMIT));
        return out;
    }

    /** 새 "등급 없음" 버전. 호출자가 승인 관리자이고 생성 행위자는 요청 관리자 */
    public Map<String, Object> register(long approver, long requester, Input in) {
        if (approver == requester) throw new BusinessException(ErrorCode.STOCK_SELF_APPROVAL, "요청 관리자와 승인 관리자가 같을 수 없습니다.");
        String reasonCn = checkInput(in);
        Long id = tx.execute(st -> {
            LocalDate today = today();
            if (in.applyStartDt().isBefore(today)) throw invalid("적용 시작일은 오늘 이후여야 합니다.");   // 잠금을 기다리다 자정을 넘긴 경우까지
            List<GradeStandardRow> all = mapper.lockNone();
            if (all.stream().anyMatch(r -> "Y".equals(r.useYn) && r.applyStartDt.isAfter(today)))
                throw new BusinessException(ErrorCode.GRADE_STANDARD_CONFLICT, "아직 시작하지 않은 버전이 있습니다. 먼저 취소하거나 시작한 뒤에 등록하세요.");
            GradeStandardRow cur = current(all, today);
            if (!cur.gradeStandardId.equals(in.previousId()))
                throw new BusinessException(ErrorCode.GRADE_STANDARD_CONFLICT, "지금 버전이 화면에서 본 것과 다릅니다. 다시 확인하세요.");
            if (all.stream().anyMatch(r -> r.applyStartDt.equals(in.applyStartDt())))
                throw new BusinessException(ErrorCode.GRADE_STANDARD_CONFLICT, "같은 시작일의 버전이 이미 있습니다(취소한 버전 포함). 다른 날짜를 고르세요.");
            GradeStandardRow n = new GradeStandardRow();
            n.gradeNm = cur.gradeNm;
            n.sortSn = cur.sortSn;
            n.noOutboundReviewDayCnt = cur.noOutboundReviewDayCnt;
            n.applyStartDt = in.applyStartDt();
            n.safetyQty = in.safetyQty();
            n.reorderQty = in.reorderQty();
            n.storageSafetyQty = in.storageSafetyQty();
            n.storageReorderQty = in.storageReorderQty();
            n.previousId = cur.gradeStandardId;
            n.reasonCd = in.reasonCd();
            n.reasonCn = reasonCn;
            n.reviewDueDt = in.reviewDueDt();
            n.approvedByAdminUserId = approver;
            n.approvedAt = now();
            mapper.updateEnd(cur.gradeStandardId, n.applyStartDt.minusDays(1), new IdRow(cur.gradeStandardId));
            ActorContext.callAs(Actor.admin(requester), () -> mapper.insertNone(n));
            if (n.applyStartDt.equals(today)) apply(n);
            return n.gradeStandardId;
        });
        return detail(id);
    }

    /** 시작 전 버전 취소 */
    public Map<String, Object> cancel(long id) {
        tx.executeWithoutResult(st -> {
            LocalDate today = today();
            List<GradeStandardRow> all = mapper.lockNone();
            GradeStandardRow r = all.stream().filter(x -> x.gradeStandardId == id).findFirst()
                    .orElseThrow(() -> new BusinessException(ErrorCode.GRADE_STANDARD_NOT_FOUND, "취소할 등급 없음 기준을 찾을 수 없습니다."));
            if (!"Y".equals(r.useYn)) throw new BusinessException(ErrorCode.GRADE_STANDARD_CONFLICT, "이미 취소한 버전입니다.");
            if (!r.applyStartDt.isAfter(today)) throw new BusinessException(ErrorCode.GRADE_STANDARD_CONFLICT, "이미 시작한 버전은 취소할 수 없습니다. 새 버전을 등록하세요.");
            mapper.cancel(id, new IdRow(id));
            mapper.updateEnd(r.previousId, null, new IdRow(r.previousId));
        });
        return detail(id);
    }

    /** 오늘 유효한 버전이 아직 적용되지 않았으면 적용한다. 빠진 날이 있어도 다음 실행이 잡고, 다시 돌아도 두 번 적용하지 않는다 (IC-463 A) */
    @Scheduled(cron = "${shop.batch.schedule.inv-grade-standard-apply:0 5 0 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow applyDue() {
        return runner.run(JOB, ctx -> ctx.each(List.of("NONE"), k -> "GRADE:" + k, k -> {
            Map<String, Object> done = tx.execute(st -> {
                GradeStandardRow cur = current(mapper.lockNone(), today());
                return cur.defaultsAppliedAt != null ? null : Map.<String, Object>of("gradeStandardId", cur.gradeStandardId, "stockCnt", apply(cur));
            });
            if (done == null) return Outcome.SKIPPED;
            ctx.note("applied", done);
            return Outcome.SUCCESS;
        }));
    }

    private int apply(GradeStandardRow r) {
        mapper.lockNoneStocks();
        LocalDateTime now = now();
        int cnt = applyTo("Y", r.safetyQty, r.reorderQty, now) + applyTo("N", r.storageSafetyQty, r.storageReorderQty, now);
        mapper.markApplied(r.gradeStandardId, now(), cnt, new IdRow(r.gradeStandardId));
        return cnt;
    }

    /** 고객 출고를 하는 창고(출고 센터)와 하지 않는 창고(보관 센터)의 기본값이 다르다 (IC-459 A) */
    private int applyTo(String customerShipmentYn, int safetyQty, Integer reorderQty, LocalDateTime now) {
        List<Long> warehouses = mapper.findWarehouseIds(customerShipmentYn);
        return warehouses.isEmpty() ? 0 : mapper.applyDefaults(new GradeDefaultChange(warehouses, safetyQty, reorderQty, now));
    }

    private static GradeStandardRow current(List<GradeStandardRow> all, LocalDate today) {
        return all.stream().filter(r -> "Y".equals(r.useYn) && !r.applyStartDt.isAfter(today) && (r.applyEndDt == null || !r.applyEndDt.isBefore(today))).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.STOCK_GRADE_STANDARD_MISSING, "오늘 유효한 '등급 없음' 재고 기준이 없습니다."));
    }

    private static String checkInput(Input in) {
        checkQty(in.safetyQty(), in.reorderQty(), in.storageSafetyQty(), in.storageReorderQty());
        if (in.applyStartDt() == null || in.previousId() == null) throw invalid("적용 시작일과 지금 버전이 필요합니다.");
        if (in.reasonCd() == null || !REASONS.contains(in.reasonCd())) throw invalid("개정 사유는 기본 수량 조정, 입력 오류 정정, 기타 중 하나입니다.");
        String cn = in.reasonCn() == null || in.reasonCn().isBlank() ? null : in.reasonCn().trim();
        if (cn == null && !"DEFAULT_QTY_CHANGE".equals(in.reasonCd())) throw invalid("입력 오류 정정과 기타는 상세 사유가 필요합니다.");
        if (cn != null && cn.length() > 334) throw invalid("상세 사유는 334자까지입니다.");
        if (in.reviewDueDt() != null && in.reviewDueDt().isBefore(in.applyStartDt())) throw invalid("재검토 예정일은 적용 시작일 이후여야 합니다.");
        return cn;
    }

    private static void checkQty(Integer... v) {
        for (Integer q : v) if (q != null && (q < 0 || q > MAX_QTY)) throw invalid("수량은 0부터 " + MAX_QTY + "까지입니다.");
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.GRADE_STANDARD_INVALID, message);
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
