package com.shop.claim.service;

import com.shop.claim.mapper.ClaimMapper;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 관리자 반품 목록 (관리자 35, 구현 IM-958 A). 반품 신청 상품 1개 = 1행.
 * 상태는 상품 기준: 도착 대기(신청 승인 + 아직 덜 받음) · 완료(신청 수량을 다 받음) · 철회 · 미도착으로 닫음(STB-103).
 * 신청하고 7일이 지나도 도착하지 않으면 late. 기간은 신청 일자이고, 상태가 완료이면 완료 일자(이번 달 완료 건수와 목록이 같게).
 */
@Service
public class ReturnListService {
    static final int LATE_DAYS = 7;
    static final int MAX_SIZE = 100;
    private static final Set<String> STATUS = Set.of("WAITING", "COMPLETED", "WITHDRAWN", "NOT_ARRIVED");

    /** scopes: 담당 창고 ID. null이면 전부 */
    public record Search(String status, String reason, String fault, LocalDate from, LocalDate to, String orderNo, String claimNo, boolean late,
                         boolean oldestFirst, List<Long> scopes) {}
    public record Filter(String status, String reason, String fault, LocalDateTime from, LocalDateTime to, String orderNo, String claimNo,
                         LocalDateTime lateBefore, boolean oldestFirst, List<Long> scopes, int size, long offset) {}
    public record Summary(long waitingCnt, long lateCnt, long monthCompletedCnt) {}
    public record Page(int page, int size, long totalCnt, LocalDate baseDt, int lateDays, Summary summary, List<Map<String, Object>> items) {}

    private final ClaimMapper mapper;
    private final Clock clock;

    public ReturnListService(ClaimMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Page list(Search s, Integer page, Integer size) {
        if (s.status() != null && !STATUS.contains(s.status())) throw new BusinessException(ErrorCode.INVALID_REQUEST, "상태 값이 올바르지 않습니다.");
        if (s.from() != null && s.to() != null && s.from().isAfter(s.to())) throw new BusinessException(ErrorCode.INVALID_REQUEST, "시작일이 종료일보다 늦습니다.");
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.min(MAX_SIZE, Math.max(1, size));
        LocalDate today = LocalDate.now(clock);
        Filter f = new Filter(s.late() ? "WAITING" : s.status(), s.reason(), s.fault(), s.from() == null ? null : s.from().atStartOfDay(),
                s.to() == null ? null : s.to().plusDays(1).atStartOfDay(), s.orderNo(), s.claimNo(), s.late() ? lateBefore(today) : null,
                s.oldestFirst(), s.scopes(), n, (long) (p - 1) * n);
        boolean none = s.scopes() != null && s.scopes().isEmpty();
        Summary sum = none ? new Summary(0, 0, 0) : new Summary(waiting(s.scopes(), null), waiting(s.scopes(), lateBefore(today)),
                mapper.countReturns(new Filter("COMPLETED", null, null, today.withDayOfMonth(1).atStartOfDay(), today.plusDays(1).atStartOfDay(), null, null, null, false, s.scopes(), 1, 0)));
        return new Page(p, n, none ? 0 : mapper.countReturns(f), today, LATE_DAYS, sum, none ? List.of() : mapper.listReturns(f));
    }

    /** 도착 대기 건수 (관리자 홈 할 일 칸) */
    @Transactional(readOnly = true)
    public long waitingCount(List<Long> scopes) {
        return scopes != null && scopes.isEmpty() ? 0 : waiting(scopes, null);
    }

    /** 대시보드 지연 건수. 개인정보가 포함된 목록 행을 읽지 않는다. */
    @Transactional(readOnly = true)
    public long lateCount(List<Long> scopes) {
        return scopes != null && scopes.isEmpty() ? 0 : waiting(scopes, lateBefore(LocalDate.now(clock)));
    }

    private long waiting(List<Long> scopes, LocalDateTime lateBefore) {
        return mapper.countReturns(new Filter("WAITING", null, null, null, null, null, null, lateBefore, false, scopes, 1, 0));
    }

    /** 신청 일자가 오늘보다 7일을 넘게 앞이면 늦음 */
    private static LocalDateTime lateBefore(LocalDate today) {
        return today.minusDays(LATE_DAYS).atStartOfDay();
    }
}
