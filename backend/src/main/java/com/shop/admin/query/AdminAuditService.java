package com.shop.admin.query;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

import com.shop.admin.query.PiiAccessLogger.Subject;
import com.shop.admin.service.ActionLogWriter;
import com.shop.common.time.BusinessCalendar;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;

/**
 * 감사 기록 조회 (구현 IM-522 A~IM-529 A, 관리자 시스템 화면 ①②).
 * <ul>
 *   <li>범위: 접속 기록 목록·상세·회원별 열람 이력·점검 요약·점검 완료, 작업 로그 목록·상세, 데이터 변경 로그 목록·상세, 서로 연결 보기.
 *       회원 1명의 이력에는 그 회원이 든 다운로드가 들어가고, 다운로드 1건의 대상 회원 목록도 본다 (IM-690 A).</li>
 *   <li>이 화면 조회도 접속 기록: 목록 BULK_VIEW, 상세 VIEW, 사유는 SYSTEM_OPERATION 고정 (SY-33 A, IM-523 A, 컨트롤러).</li>
 *   <li>변경 로그 값은 상세에서만. 상세의 정보주체는 회원 계열 테이블이면 그 회원 (IM-524 A).</li>
 *   <li>기간: 기본 1개월, 최대 3개월. 정보주체·대상 행·작업 로그 ID를 지정하면 3년 (IM-525 A). 쪽 번호 + 총건수 (IM-526 A).</li>
 *   <li>업무 시간 밖: 개인정보 처리 유형 6개의 성공 행, 토·일(영업일 계산)이거나 08:00~20:00 밖 (IM-527 A).</li>
 *   <li>연속 로그인 실패: 같은 아이디의 로그인·2차 인증 실패가 최종 로그인 성공(MFA_SUCCESS) 없이 3회 이상 이어진 구간 1개 = 1건 (IM-528 A).</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class AdminAuditService {

    static final Set<String> ACCESS_TYPES = Set.of("VIEW", "UNMASK", "UPDATE", "DOWNLOAD", "DELETE", "BULK_VIEW", "LOGIN_SUCCESS", "LOGIN_FAILURE",
            "LOGOUT", "MFA_SUCCESS", "MFA_FAILURE");
    static final Set<String> SUBJECT_TYPES = Set.of("MEMBER", "GUEST_ORDER", "ADMIN_SELF", "AFFILIATE", "SUPPLIER", "NONE");
    static final Set<String> RESULTS = Set.of("SUCCESS", "FAILED");
    static final Set<String> CHANNELS = Set.of("SCREEN", "BATCH", "API");
    static final Pattern NAME = Pattern.compile("[A-Z][A-Z0-9_]{1,63}");
    /** 회원 ID가 곧 행 ID인 회원 테이블 (공유 PK) */
    static final Set<String> MEMBER_PK_TABLES = Set.of("MBR_MEMBER", "MBR_MEMBER_DETAIL", "MBR_MEMBER_ELIGIBILITY", "MBR_MEMBER_SETTING");

    public record Period(LocalDate from, LocalDate to) {
        LocalDateTime fromAt() {
            return from.atStartOfDay();
        }

        LocalDateTime toAt() {
            return to.plusDays(1).atStartOfDay();
        }
    }

    public record Paging(Integer page, Integer size) {}

    public record Page(int page, int size, long totalCnt, LocalDate from, LocalDate to, List<Map<String, Object>> items, String condition) {}

    /** 접속 기록 조건 (화면 ①) */
    public static final class AccessFilter {
        public LocalDateTime from, to;
        public List<String> accessTypes;
        public Long adminUserId;
        public String subjectTypeCd, subjectRefVal, resultCd;
        /** 정보주체가 회원 1명이면 그 회원이 든 다운로드까지 찾는다 (IM-690 A) */
        public Long subjectMemberId;
    }

    public static final class ActionFilter {
        public LocalDateTime from, to;
        public Long adminUserId, targetId;
        public String actionTypeCd, screenFunctionCd, targetTableNm, resultCd;
    }

    public static final class ChangeFilter {
        public LocalDateTime from, to;
        public String targetTableNm, changedColumn, changeChannelCd;
        public Long targetId, adminActionLogId;
    }

    /** 회원별 열람 이력이 붙은 접속 기록 목록 (정보주체를 지정했을 때 typeCounts, 화면 ⑤) */
    public record AccessPage(Page page, Map<String, Long> typeCounts) {}

    public record Detail(Map<String, Object> row, Subject subject) {}

    /** 점검 요약 (화면 ④) */
    public record Review(LocalDate from, LocalDate to, long piiAccessCnt, long downloadCnt, long bulkDownloadCnt, long otherReasonCnt, long loginFailureCnt,
                         long noPermissionCnt, long offHoursCnt, List<Map<String, Object>> offHours, long loginFailureStreakCnt,
                         List<Map<String, Object>> loginFailureStreaks, Map<String, Object> basis, Map<String, Object> lastReview,
                         LocalDate nextReviewDueDt) {}

    /** 점검 완료 결과 (IM-529 A) */
    public record ReviewCompleted(long adminActionLogId, java.time.LocalDateTime completedAt, Review review, LocalDate nextReviewDueDt) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AdminAuditMapper mapper;
    private final AuditPolicy props;
    private final ActionLogWriter actionLog;
    private final Clock clock;

    private final BusinessCalendar calendar;

    public AdminAuditService(AdminAuditMapper mapper, AuditPolicy props, ActionLogWriter actionLog, Clock clock, BusinessCalendar calendar) {
        this.calendar = calendar;
        this.mapper = mapper;
        this.props = props;
        this.actionLog = actionLog;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 접속 기록 (화면 ①②③⑤)

    /** 감사 화면 고를 값 (구현 IM-733 A) */
    public record Options(List<Map<String, Object>> admins) {}

    public Options options() {
        return new Options(mapper.findAuditAdmins());
    }

    public AccessPage accessLogs(LocalDate from, LocalDate to, List<String> accessTypes, Long adminUserId, String subjectTypeCd, String subjectRefVal,
                                 String resultCd, Paging p) {
        AccessFilter f = new AccessFilter();
        f.accessTypes = accessTypes == null || accessTypes.isEmpty() ? null : List.copyOf(accessTypes);
        if (f.accessTypes != null) for (String t : f.accessTypes) check(ACCESS_TYPES.contains(t), "업무 유형 " + t + "은(는) " + ACCESS_TYPES + " 중 하나여야 합니다.");
        f.adminUserId = adminUserId;
        f.subjectTypeCd = blankToNull(subjectTypeCd);
        f.subjectRefVal = blankToNull(subjectRefVal);
        f.resultCd = blankToNull(resultCd);
        if (f.subjectTypeCd != null) check(SUBJECT_TYPES.contains(f.subjectTypeCd), "정보주체 유형은 " + SUBJECT_TYPES + " 중 하나여야 합니다.");
        check(f.subjectRefVal == null || f.subjectTypeCd != null, "정보주체 참조 값은 정보주체 유형과 함께 주세요.");
        check(f.subjectRefVal == null || f.subjectRefVal.length() <= 50, "정보주체 참조 값은 50자까지입니다.");
        if (f.resultCd != null) check(RESULTS.contains(f.resultCd), "결과는 SUCCESS, FAILED 중 하나여야 합니다.");
        boolean one = f.subjectTypeCd != null && f.subjectRefVal != null;
        if (one && f.subjectTypeCd.equals("MEMBER") && f.subjectRefVal.matches("[0-9]{1,18}")) f.subjectMemberId = Long.valueOf(f.subjectRefVal);
        Period per = period(from, to, one);
        f.from = per.fromAt();
        f.to = per.toAt();
        int[] ps = paging(p);
        long total = mapper.countAccess(f);
        List<Map<String, Object>> items = mapper.findAccess(f, ps[1], (long) (ps[0] - 1) * ps[1]);
        Map<String, Long> counts = null;
        if (one) {
            counts = new LinkedHashMap<>();
            for (Map<String, Object> r : mapper.countAccessByType(f)) counts.put((String) r.get("accessTypeCd"), ((Number) r.get("cnt")).longValue());
        }
        String cond = cond("기간", per.from() + "~" + per.to(), "업무 유형", f.accessTypes, "관리자", adminUserId, "정보주체", f.subjectTypeCd,
                "참조 값", f.subjectRefVal, "결과", f.resultCd, "쪽", ps[0] + "/" + ps[1]);
        return new AccessPage(new Page(ps[0], ps[1], total, per.from(), per.to(), items, cond), counts);
    }

    /** 다운로드 1건의 대상 회원 (SY-10 A, IM-690 A). 이름·연락처는 없다 */
    public Page accessSubjects(long id, Paging p) {
        Map<String, Object> r = mapper.findAccessDetail(id);
        if (r == null || !"DOWNLOAD".equals(r.get("accessTypeCd"))) throw new BusinessException(ErrorCode.AUDIT_LOG_NOT_FOUND, "없는 다운로드 기록입니다: " + id);
        int[] ps = paging(p);
        long total = r.get("subjectCnt") == null ? 0 : ((Number) r.get("subjectCnt")).longValue();
        LocalDate d = toDateTime(r.get("accessedAt")).toLocalDate();
        return new Page(ps[0], ps[1], total, d, d, mapper.findAccessSubjects(id, ps[1], (long) (ps[0] - 1) * ps[1]),
                cond("다운로드 기록", id, "대상 회원 쪽", ps[0] + "/" + ps[1]));
    }

    /** 상세: IP·브라우저·조건 원문. 상세를 연 기록의 정보주체는 그 행의 처리 관리자 본인(관리자 접속 정보, 반영 해석) */
    public Detail accessLog(long id) {
        Map<String, Object> r = mapper.findAccessDetail(id);
        if (r == null) throw new BusinessException(ErrorCode.AUDIT_LOG_NOT_FOUND, "없는 접속 기록입니다: " + id);
        Object admin = r.get("adminUserId");
        return new Detail(r, admin == null ? Subject.NONE : Subject.admin(((Number) admin).longValue()));
    }

    // ------------------------------------------------------------------ 점검 요약 (화면 ④, IM-527 A·IM-528 A)

    public Review review(LocalDate from, LocalDate to) {
        Period per = period(from, to, false);
        LocalDateTime f = per.fromAt(), t = per.toAt();
        Map<String, Object> c = mapper.reviewCounts(f, t, props.bulkDownloadCnt());
        List<Map<String, Object>> off = new ArrayList<>();
        long offCnt = 0;
        for (Map<String, Object> r : mapper.findPiiAccessForReview(f, t)) {
            if (!offHours(toDateTime(r.get("accessedAt")))) continue;
            offCnt++;
            if (off.size() < props.summaryListLimit()) off.add(r);
        }
        List<Map<String, Object>> streaks = streaks(mapper.findLoginEvents(f, t));
        Map<String, Object> basis = new LinkedHashMap<>();
        basis.put("workStartTime", props.workStartTime().toString());
        basis.put("workEndTime", props.workEndTime().toString());
        basis.put("nonBusinessDayRule", "영업일 달력 SYS_BUSINESS_CALENDAR의 비영업일 (주말·공휴일 포함)");
        basis.put("bulkDownloadCnt", props.bulkDownloadCnt());
        basis.put("loginFailureCnt", props.loginFailureCnt());
        basis.put("reviewCycleMonths", props.reviewCycleMonths());
        basis.put("listLimit", props.summaryListLimit());
        Map<String, Object> last = lastReview();
        LocalDate due = last == null ? LocalDate.now(clock) : toDateTime(last.get("loggedAt")).toLocalDate().plusMonths(props.reviewCycleMonths());
        return new Review(per.from(), per.to(), n(c, "piiAccessCnt"), n(c, "downloadCnt"), n(c, "bulkDownloadCnt"), n(c, "otherReasonCnt"),
                n(c, "loginFailureCnt"), n(c, "noPermissionCnt"), offCnt, off, streaks.size(),
                streaks.size() > props.summaryListLimit() ? streaks.subList(0, props.summaryListLimit()) : streaks, basis, last, due);
    }

    public Map<String, Object> lastReview() {
        return mapper.findLastReview(LocalDateTime.now(clock).minusYears(props.targetMaxYears()));
    }

    boolean offHours(LocalDateTime at) {
        if (!calendar.isBusinessDay(at.toLocalDate())) return true;   // 법정 영업일 (IM-544 A)
        LocalTime tm = at.toLocalTime();
        return tm.isBefore(props.workStartTime()) || !tm.isBefore(props.workEndTime());
    }

    /** 같은 아이디의 실패(로그인·2차 인증)가 MFA_SUCCESS 없이 기준 횟수 이상 이어진 구간 (IM-528 A). 행은 아이디·시각 순 */
    List<Map<String, Object>> streaks(List<Map<String, Object>> events) {
        List<Map<String, Object>> out = new ArrayList<>();
        String id = null;
        List<Map<String, Object>> run = new ArrayList<>();
        for (Map<String, Object> e : events) {
            String login = (String) e.get("loginId");
            if (!Objects.equals(login, id)) {
                close(id, run, out);
                id = login;
            }
            String type = (String) e.get("accessTypeCd");
            if (type.equals("LOGIN_FAILURE") || type.equals("MFA_FAILURE")) run.add(e);
            else if (type.equals("MFA_SUCCESS")) close(id, run, out);
        }
        close(id, run, out);
        out.sort((a, b) -> toDateTime(b.get("lastFailedAt")).compareTo(toDateTime(a.get("lastFailedAt"))));
        return out;
    }

    private void close(String id, List<Map<String, Object>> run, List<Map<String, Object>> out) {
        if (run.size() >= props.loginFailureCnt()) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("loginId", id);
            s.put("adminUserId", run.stream().map(x -> x.get("adminUserId")).filter(Objects::nonNull).findFirst().orElse(null));
            s.put("failureCnt", run.size());
            s.put("firstFailedAt", run.get(0).get("accessedAt"));
            s.put("lastFailedAt", run.get(run.size() - 1).get("accessedAt"));
            s.put("accessIps", run.stream().map(x -> x.get("accessIp")).filter(Objects::nonNull).distinct().toList());
            out.add(s);
        }
        run.clear();
    }

    /**
     * 점검 완료: 관리자 작업 로그 PII_ACCESS_REVIEW 1행, 대상 없음 (SY-34 A). 본문은 기간과 조치 내용(1~500자)만 받고 건수는 서버가 다시 센다.
     * 같은 기간을 다시 완료해도 행이 하나 더 생긴다(재점검·추가 조치). 다음 점검 예정일 = 이번 완료 + 점검 주기 (구현 IM-529 A).
     */
    public ReviewCompleted completeReview(long adminUserId, LocalDate from, LocalDate to, String actionCn, String ip) {
        check(from != null && to != null, "점검 기간(from, to)을 주세요.");
        String act = blankToNull(actionCn);
        check(act != null && act.length() <= 500, "조치 내용은 1~500자입니다.");
        Review r = review(from, to);
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("periodFrom", r.from().toString());
        ref.put("periodTo", r.to().toString());
        ref.put("piiAccessCnt", r.piiAccessCnt());
        ref.put("downloadCnt", r.downloadCnt());
        ref.put("bulkDownloadCnt", r.bulkDownloadCnt());
        ref.put("otherReasonCnt", r.otherReasonCnt());
        ref.put("loginFailureCnt", r.loginFailureCnt());
        ref.put("loginFailureStreakCnt", r.loginFailureStreakCnt());
        ref.put("offHoursCnt", r.offHoursCnt());
        ref.put("noPermissionCnt", r.noPermissionCnt());
        ref.put("basis", r.basis());
        ref.put("actionCn", act);
        LocalDateTime now = LocalDateTime.now(clock);
        long id = actionLog.writeWithReason(adminUserId, "PII_ACCESS_REVIEW", "SYS_PII_ACCESS_LOG", ip, JSON.writeValueAsString(ref), summaryText(r), now);
        return new ReviewCompleted(id, now, r, now.toLocalDate().plusMonths(props.reviewCycleMonths()));
    }

    /** 점검 완료에 남길 요약 문장 (작업 로그 사유 상세, SY-34 A) */
    public static String summaryText(Review r) {
        return r.from() + "~" + r.to() + " 점검: 개인정보 처리 " + r.piiAccessCnt() + "건, 다운로드 " + r.downloadCnt() + "건(다량 " + r.bulkDownloadCnt()
                + "건), 사유 기타 " + r.otherReasonCnt() + "건, 로그인 실패 " + r.loginFailureCnt() + "건(연속 " + r.loginFailureStreakCnt()
                + "건), 업무 시간 밖 " + r.offHoursCnt() + "건, 권한 거부 " + r.noPermissionCnt() + "건";
    }

    // ------------------------------------------------------------------ 작업 로그 (화면 ⑦⑨)

    public Page actionLogs(LocalDate from, LocalDate to, Long adminUserId, String actionTypeCd, String screenFunctionCd, String targetTableNm,
                           Long targetId, String resultCd, Paging p) {
        ActionFilter f = new ActionFilter();
        f.adminUserId = adminUserId;
        f.actionTypeCd = name(actionTypeCd, "작업 유형");
        f.screenFunctionCd = name(screenFunctionCd, "화면 기능");
        f.targetTableNm = name(targetTableNm, "대상 테이블");
        f.targetId = targetId;
        f.resultCd = blankToNull(resultCd);
        if (f.resultCd != null) check(RESULTS.contains(f.resultCd), "결과는 SUCCESS, FAILED 중 하나여야 합니다.");
        check(targetId == null || f.targetTableNm != null, "대상 ID는 대상 테이블과 함께 주세요.");
        Period per = period(from, to, f.targetTableNm != null && targetId != null);
        f.from = per.fromAt();
        f.to = per.toAt();
        int[] ps = paging(p);
        long total = mapper.countAction(f);
        List<Map<String, Object>> items = mapper.findAction(f, ps[1], (long) (ps[0] - 1) * ps[1]);
        String cond = cond("기간", per.from() + "~" + per.to(), "관리자", adminUserId, "작업 유형", f.actionTypeCd, "화면", f.screenFunctionCd,
                "대상", f.targetTableNm == null ? null : f.targetTableNm + (targetId == null ? "" : ":" + targetId), "결과", f.resultCd, "쪽", ps[0] + "/" + ps[1]);
        return new Page(ps[0], ps[1], total, per.from(), per.to(), items, cond);
    }

    /** 작업 로그 상세 + 이 작업으로 바뀐 값의 변경 로그 목록(값 없이, 화면 ⑨). 정보주체는 작업한 관리자 본인 (반영 해석) */
    public Detail actionLog(long id) {
        Map<String, Object> r = mapper.findActionDetail(id);
        if (r == null) throw new BusinessException(ErrorCode.AUDIT_LOG_NOT_FOUND, "없는 작업 로그입니다: " + id);
        LocalDateTime at = toDateTime(r.get("loggedAt"));
        ChangeFilter f = new ChangeFilter();
        f.adminActionLogId = id;
        f.from = at.minusDays(1);
        f.to = at.plusDays(1);
        Map<String, Object> out = new LinkedHashMap<>(r);
        out.put("dataChanges", mapper.findChange(f, 1000, 0));
        return new Detail(out, Subject.admin(((Number) r.get("adminUserId")).longValue()));
    }

    // ------------------------------------------------------------------ 데이터 변경 로그 (화면 ⑧⑨)

    public Page dataChanges(LocalDate from, LocalDate to, String targetTableNm, Long targetId, String changedColumn, Long adminActionLogId,
                            String changeChannelCd, Paging p) {
        ChangeFilter f = new ChangeFilter();
        f.targetTableNm = name(targetTableNm, "대상 테이블");
        f.targetId = targetId;
        f.changedColumn = name(changedColumn, "바뀐 컬럼");
        f.adminActionLogId = adminActionLogId;
        f.changeChannelCd = blankToNull(changeChannelCd);
        if (f.changeChannelCd != null) check(CHANNELS.contains(f.changeChannelCd), "변경 경로는 " + CHANNELS + " 중 하나여야 합니다.");
        check(targetId == null || f.targetTableNm != null, "대상 ID는 대상 테이블과 함께 주세요.");
        Period per = period(from, to, (f.targetTableNm != null && targetId != null) || adminActionLogId != null);
        f.from = per.fromAt();
        f.to = per.toAt();
        int[] ps = paging(p);
        long total = mapper.countChange(f);
        List<Map<String, Object>> items = mapper.findChange(f, ps[1], (long) (ps[0] - 1) * ps[1]);
        String cond = cond("기간", per.from() + "~" + per.to(), "대상", f.targetTableNm == null ? null : f.targetTableNm + (targetId == null ? "" : ":" + targetId),
                "바뀐 컬럼", f.changedColumn, "작업 로그", adminActionLogId, "경로", f.changeChannelCd, "쪽", ps[0] + "/" + ps[1]);
        return new Page(ps[0], ps[1], total, per.from(), per.to(), items, cond);
    }

    /** 변경 로그 상세(값 포함) + 관련 작업 로그(관리자·사유). 정보주체는 회원 계열 테이블이면 그 회원, 아니면 없음 (IM-524 A) */
    public Detail dataChange(long id) {
        Map<String, Object> r = mapper.findChangeDetail(id);
        if (r == null) throw new BusinessException(ErrorCode.AUDIT_LOG_NOT_FOUND, "없는 데이터 변경 로그입니다: " + id);
        Map<String, Object> out = new LinkedHashMap<>(r);
        Object act = r.get("adminActionLogId");
        out.put("adminAction", act == null ? null : mapper.findActionDetail(((Number) act).longValue()));
        return new Detail(out, subjectOf((String) r.get("targetTableNm"), ((Number) r.get("targetRowId")).longValue()));
    }

    Subject subjectOf(String table, long targetId) {
        if (table == null || !table.startsWith("MBR_")) return Subject.NONE;
        if (MEMBER_PK_TABLES.contains(table)) return Subject.member(targetId);
        if (table.equals("MBR_LOGIN_ACCOUNT")) return Subject.member(mapper.findLoginAccountMember(targetId));
        return Subject.NONE;
    }

    // ------------------------------------------------------------------ 도우미

    /** 기간: 비우면 최근 기본 개월. 한 사람·한 행을 지정하면 보관 기간까지 (IM-525 A) */
    Period period(LocalDate from, LocalDate to, boolean one) {
        LocalDate today = LocalDate.now(clock);
        LocalDate t = to == null ? today : to;
        LocalDate f = from == null ? t.minusMonths(props.defaultMonths()).plusDays(1) : from;
        if (f.isAfter(t)) throw new BusinessException(ErrorCode.AUDIT_PERIOD_INVALID, "시작일이 종료일보다 늦습니다.");
        LocalDate limit = one ? f.plusYears(props.targetMaxYears()) : f.plusMonths(props.maxMonths());
        if (t.plusDays(1).isAfter(limit))
            throw new BusinessException(ErrorCode.AUDIT_PERIOD_INVALID, one ? "한 대상의 기록은 " + props.targetMaxYears() + "년까지 한 번에 볼 수 있습니다."
                    : "기간은 " + props.maxMonths() + "개월까지입니다. 정보주체나 대상 행을 지정하면 " + props.targetMaxYears() + "년까지 볼 수 있습니다.");
        return new Period(f, t);
    }

    int[] paging(Paging p) {
        int page = p == null || p.page() == null ? 1 : p.page();
        int size = p == null || p.size() == null ? props.pageDefaultSize() : p.size();
        if (page < 1 || size < 1 || size > props.pageMaxSize())
            throw new BusinessException(ErrorCode.AUDIT_INPUT_INVALID, "쪽 번호는 1부터, 쪽 크기는 1~" + props.pageMaxSize() + "입니다.");
        return new int[] {page, size};
    }

    private static String name(String v, String label) {
        String s = blankToNull(v);
        if (s != null) check(NAME.matcher(s).matches(), label + "은(는) 영문 대문자·숫자·밑줄 64자까지입니다.");
        return s;
    }

    private static void check(boolean ok, String msg) {
        if (!ok) throw new BusinessException(ErrorCode.AUDIT_INPUT_INVALID, msg);
    }

    static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static String cond(Object... kv) {
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < kv.length; i += 2) if (kv[i + 1] != null) parts.add(kv[i] + "=" + kv[i + 1]);
        return String.join(", ", parts);
    }

    private static long n(Map<String, Object> m, String k) {
        Object v = m == null ? null : m.get(k);
        return v == null ? 0 : ((Number) v).longValue();
    }

    static LocalDateTime toDateTime(Object v) {
        if (v instanceof LocalDateTime d) return d;
        if (v instanceof java.sql.Timestamp ts) return ts.toLocalDateTime();
        if (v instanceof String s) return LocalDateTime.parse(s.replace(' ', 'T'));
        throw new IllegalStateException("일시 값이 아님: " + v);
    }
}
