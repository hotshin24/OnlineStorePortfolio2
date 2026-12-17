package com.shop.member.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.history.DataChangeLog;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.domain.MemberGradeRows.Change;
import com.shop.member.domain.MemberGradeRows.Current;
import com.shop.member.domain.MemberGradeRows.Grade;
import com.shop.member.domain.MemberGradeRows.Hist;
import com.shop.member.mapper.MemberGradeMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 회원 수동 등급 (회원 결정 35-4, C-36·C-38·C-165 B·C-302 A·C-303 A, 구현 IM-670 A~IM-676 A).
 * <ul>
 *   <li>지정: 정상 회원만, 원래 등급보다 높은 등급만(IM-673 A), 만료일은 내일부터 1년 뒤까지(IM-674 A), 사유 필수.
 *       이미 수동 등급이면 등급·만료일·사유를 덮어쓴다(IM-675 A).</li>
 *   <li>끝내기: 바로 원래 등급으로(IM-675 A). 만료: 만료일 다음 날 00:10 일 배치가 같은 방법으로(IM-672 A).</li>
 *   <li>원래 등급은 등급 변경 이력에서 찾는다(IM-671 A). 그 등급의 오늘 버전을 쓴다.</li>
 *   <li>회원 행을 먼저 잠근다. 주문 생성도 같은 행을 잠그므로 주문은 지정 전이나 뒤 등급 하나로만 계산된다.</li>
 *   <li>화면에서 본 등급 적용 일시와 만료일이 다르면 409. 회원 행 수정 일시는 로그인마다 바뀌어 쓰지 않는다.</li>
 * </ul>
 */
@Service
public class MemberGradeService {

    public static final String JOB = "MBR_MANUAL_GRADE_EXPIRY";
    static final int REASON_MAX = 140;   // 이력 메모(167자)에 만료일을 붙일 자리를 남긴다
    static final int MAX_YEARS = 1;

    /** 화면에서 본 값 */
    public record Seen(LocalDateTime gradeAppliedAt, LocalDate manualGradeEndDt) {}

    public record Result(long memberId, String memberNo, String previousGradeCd, String gradeCd, LocalDateTime gradeAppliedAt, String manualGradeYn,
                         LocalDate manualGradeEndDt, String manualGradeReasonDesc, String baseGradeCd) {}

    private final MemberGradeMapper mapper;
    private final DataChangeLog changes;
    private final BatchRunner runner;
    private final TransactionTemplate tx;
    private final Clock clock;

    public MemberGradeService(MemberGradeMapper mapper, DataChangeLog changes, BatchRunner runner, PlatformTransactionManager tm, Clock clock) {
        this.mapper = mapper;
        this.changes = changes;
        this.runner = runner;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    /** 고를 수 있는 등급과 혜택 (오늘 적용 중인 버전) */
    public List<Grade> grades() {
        return mapper.findActiveGrades(LocalDate.now(clock));
    }

    /** 등급 상태 (관리자 12 수동 등급 쪽, IM-680 C). 원래 등급 코드를 붙인다. 이름·연락처 없음 */
    public record State(String memberNo, String memberStatusCd, String gradeCd, LocalDateTime gradeAppliedAt, String manualGradeYn,
                        LocalDate manualGradeEndDt, String manualGradeReasonDesc, String baseGradeCd) {}

    public State state(String memberNo) {
        Current m = mapper.findByNo(memberNo == null ? "" : memberNo.strip().toUpperCase());
        if (m == null) throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND, "회원을 찾을 수 없습니다.");
        return state(m);
    }

    public List<State> manualMembers() {
        return mapper.findManual().stream().map(this::state).toList();
    }

    private State state(Current m) {
        return new State(m.memberNo, m.memberStatusCd, m.gradeCd, m.gradeAppliedAt, m.manualGradeYn, m.manualGradeEndDt, m.manualGradeReasonDesc,
                baseGradeCd(m.memberId, m.manualGradeYn, m.gradeId));
    }

    /** 수동 지정 전 등급 코드. 수동 등급이 아니면 지금 등급 */
    public String baseGradeCd(long memberId, String manualGradeYn, long gradeId) {
        Long id = "Y".equals(manualGradeYn) ? mapper.findBaseGradeId(memberId) : Long.valueOf(gradeId);
        return id == null ? null : mapper.findGrade(id).gradeCd;
    }

    public Result assign(String memberNo, String gradeCd, LocalDate endDt, String reason, Seen seen) {
        String why = reason(reason);
        return tx.execute(s -> {
            LocalDateTime now = now();
            LocalDate today = now.toLocalDate();
            if (endDt == null || !endDt.isAfter(today) || endDt.isAfter(today.plusYears(MAX_YEARS)))
                throw new BusinessException(ErrorCode.MEMBER_GRADE_INVALID, "만료일은 내일부터 " + MAX_YEARS + "년 뒤까지입니다.");
            Current m = found(mapper.lockByNo(memberNo));
            if (!"ACTIVE".equals(m.memberStatusCd)) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "정상 회원만 수동 등급을 지정할 수 있습니다.");
            seen(m, seen);
            Grade to = grades().stream().filter(g -> g.gradeCd.equals(gradeCd)).findFirst()
                    .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_GRADE_INVALID, "오늘 쓰는 등급이 아닙니다: " + gradeCd));
            Grade base = base(m, today);
            if (to.gradeOrderSn <= base.gradeOrderSn)
                throw new BusinessException(ErrorCode.MEMBER_GRADE_INVALID, "원래 등급(" + base.gradeNm + ")보다 높은 등급만 지정할 수 있습니다.");
            if (to.gradeId == m.gradeId && endDt.equals(m.manualGradeEndDt) && why.equals(m.manualGradeReasonDesc))
                throw new BusinessException(ErrorCode.MEMBER_GRADE_INVALID, "바뀐 값이 없습니다.");
            apply(m, to, "Y", endDt, why, "MANUAL", why + " (만료 " + endDt + ")", now);
            record(m, "Y", endDt, why, now);
            return result(m, to, "Y", endDt, why, base, now);
        });
    }

    public Result end(String memberNo, String reason, Seen seen) {
        String why = reason(reason);
        return tx.execute(s -> {
            LocalDateTime now = now();
            Current m = found(mapper.lockByNo(memberNo));
            seen(m, seen);
            if (!"Y".equals(m.manualGradeYn)) throw new BusinessException(ErrorCode.MEMBER_GRADE_CHANGED, "수동 등급이 아닌 회원입니다.");
            Grade base = base(m, now.toLocalDate());
            apply(m, base, "N", null, null, "MANUAL_EXPIRED", "조기 종료: " + why, now);
            record(m, "N", null, null, now);
            return result(m, base, "N", null, null, base, now);
        });
    }

    /** 만료일이 지난 수동 등급을 되돌린다. 회원 1명 = 트랜잭션 1개, 잠근 뒤 다시 확인해 방금 연장한 회원은 건너뛴다 (IM-672 A) */
    @Scheduled(cron = "${shop.batch.schedule.mbr-manual-grade-expiry:0 10 0 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow expire() {
        return runner.run(JOB, ctx -> {
            LocalDate today = ctx.now().toLocalDate();
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findExpired(today, after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "MEMBER:" + id, id -> tx.execute(s -> {
                    LocalDateTime now = ctx.now();
                    Current m = mapper.lockById(id);
                    if (m == null || !"Y".equals(m.manualGradeYn) || !m.manualGradeEndDt.isBefore(today) || "WITHDRAWN".equals(m.memberStatusCd)) return Outcome.SKIPPED;
                    apply(m, base(m, today), "N", null, null, "MANUAL_EXPIRED", "만료일 " + m.manualGradeEndDt + " 지남", now);
                    ctx.count("expired");
                    return Outcome.SUCCESS;
                }));
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
        });
    }

    // ---------------------------------------------------------------- 도우미

    /** 원래 등급: 수동 등급이면 이력에서, 아니면 지금 등급. 같은 등급의 오늘 버전이 있으면 그 버전 */
    private Grade base(Current m, LocalDate today) {
        Long id = "Y".equals(m.manualGradeYn) ? mapper.findBaseGradeId(m.memberId) : Long.valueOf(m.gradeId);
        if (id == null) throw new IllegalStateException("수동 지정 전 등급을 이력에서 찾지 못함: 회원 " + m.memberId);
        Grade now = mapper.findCurrentVersion(id, today);
        return now != null ? now : mapper.findGrade(id);
    }

    private void apply(Current m, Grade to, String yn, LocalDate endDt, String reason, String histReason, String memo, LocalDateTime now) {
        Change c = new Change();
        c.memberId = m.memberId;
        c.gradeId = to.gradeId;
        c.gradeAppliedAt = appliedAt(m, to, now);
        c.manualGradeYn = yn;
        c.manualGradeEndDt = endDt;
        c.manualGradeReasonDesc = reason;
        mapper.updateGrade(c);
        mapper.insertHist(Hist.of(m.memberId, m.gradeId, to.gradeId, histReason, now, memo));
    }

    /** 등급이 그대로면(기간 연장) 적용 일시도 그대로 */
    private static LocalDateTime appliedAt(Current m, Grade to, LocalDateTime now) {
        return to.gradeCd.equals(m.gradeCd) ? m.gradeAppliedAt : now;
    }

    /** 관리자가 바꾼 수동 등급 3칸의 데이터 변경 로그 (회원 C-257 B). 배치가 되돌린 것은 등급 변경 이력에만 남긴다 */
    private void record(Current m, String yn, LocalDate endDt, String reason, LocalDateTime now) {
        Map<String, Object[]> ch = new LinkedHashMap<>();
        put(ch, "MANUAL_GRADE_YN", m.manualGradeYn, yn);
        put(ch, "MANUAL_GRADE_END_DT", m.manualGradeEndDt == null ? null : m.manualGradeEndDt.toString(), endDt == null ? null : endDt.toString());
        put(ch, "MANUAL_GRADE_REASON_DESC", m.manualGradeReasonDesc, reason);
        if (!ch.isEmpty()) changes.record("MBR_MEMBER", m.memberId, ch, "SCREEN", null, null, now);
    }

    private static void put(Map<String, Object[]> ch, String col, Object a, Object b) {
        if (!Objects.equals(a, b)) ch.put(col, new Object[]{a, b});
    }

    private static Result result(Current m, Grade to, String yn, LocalDate endDt, String reason, Grade base, LocalDateTime now) {
        return new Result(m.memberId, m.memberNo, m.gradeCd, to.gradeCd, appliedAt(m, to, now), yn, endDt, reason, base.gradeCd);
    }

    private static Current found(Current m) {
        if (m == null) throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND, "회원을 찾을 수 없습니다.");
        return m;
    }

    private static void seen(Current m, Seen seen) {
        if (seen == null || !m.gradeAppliedAt.equals(seen.gradeAppliedAt()) || !Objects.equals(m.manualGradeEndDt, seen.manualGradeEndDt()))
            throw new BusinessException(ErrorCode.MEMBER_GRADE_CHANGED, "회원 등급이 먼저 바뀌었습니다. 다시 읽은 뒤 고쳐 주세요.");
    }

    private static String reason(String reason) {
        String r = reason == null ? "" : reason.strip();
        if (r.isEmpty() || r.length() > REASON_MAX) throw new BusinessException(ErrorCode.MEMBER_GRADE_INVALID, "사유를 1~" + REASON_MAX + "자로 적어 주세요.");
        return r;
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
