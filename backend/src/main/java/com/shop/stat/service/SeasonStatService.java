package com.shop.stat.service;

import com.shop.admin.service.AdminAuthorization;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.stat.mapper.SeasonStatMapper;
import com.shop.stat.mapper.StatMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 시즌마다 목표 금액과 실적 (사용자 12-25 밤 확정, docs/관리자대시보드_고도화_2026-12-25.md 9·10장).
 * <ul>
 *   <li>실적 = 할인 전 판매 금액 − 취소 − 반품. 그 시즌의 상품이 지금까지 판 것 전부이고 시즌의 날짜로 자르지 않는다.</li>
 *   <li>목표가 할인 전인지 뒤인지 정해지지 않았다. 그래서 달성률과 차이는 계산하지도 주지도 않는다 (targetBasis = UNDECIDED).</li>
 *   <li>반품은 V42를 올린 뒤에 집계한 날부터 들어 있다. 빠진 날이 있으면 그 마지막 날을 returnsMissingToDt로 알린다.</li>
 *   <li>판매 집계가 한 줄도 없는 시즌은 금액 넷이 모두 null이다. 0원은 자료가 있고 그 합이 0이라는 뜻이다.</li>
 *   <li>목표는 상품 마스터를 볼 권한도 있어야 보인다. 없으면 null이고 targetVisible = false (목표가 정해지지 않은 null과 구별).</li>
 * </ul>
 */
@Service
public class SeasonStatService {

    static final int LIMIT_MAX = 12;

    private final SeasonStatMapper seasons;
    private final StatMapper stats;
    private final AdminAuthorization authz;
    private final Clock clock;

    public SeasonStatService(SeasonStatMapper seasons, StatMapper stats, AdminAuthorization authz, Clock clock) {
        this.seasons = seasons;
        this.stats = stats;
        this.authz = authz;
        this.clock = clock;
    }

    /** 최근 시즌부터 limit개 */
    @Transactional
    public Map<String, Object> seasons(long adminUserId, int limit) {
        if (limit < 1 || limit > LIMIT_MAX) throw new BusinessException(ErrorCode.STAT_PERIOD_INVALID, "시즌 수는 1~" + LIMIT_MAX + "입니다.");
        boolean target = authz.permissions(adminUserId).contains("PRD_MASTER:READ");
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS), returnsSince = seasons.findReturnsSince();
        LocalDate today = now.toLocalDate();
        // 통계 화면과 같은 규칙: 오늘은 계산하고, 어제를 아직 집계하지 못했으면 어제도 계산한다 (StatService.liveFrom)
        LocalDate liveFrom = stats.aggregated(StatService.JOB_PRD, today.minusDays(1)) ? today : today.minusDays(1);
        List<Map<String, Object>> rows = seasons.findSeasons(limit);
        Map<Object, Map<String, Object>> stored = new HashMap<>(), live = new HashMap<>();
        if (!rows.isEmpty()) {
            List<Long> ids = rows.stream().map(r -> ((Number) r.get("seasonId")).longValue()).toList();
            seasons.sumStored(ids, liveFrom.minusDays(1), returnsSince).forEach(r -> stored.put(r.get("seasonId"), r));
            stats.prepareProductCalc(liveFrom, today, now);
            seasons.sumLive(ids, returnsSince != null).forEach(r -> live.put(r.get("seasonId"), r));
        }
        for (Map<String, Object> r : rows) {
            Map<String, Object> a = stored.getOrDefault(r.get("seasonId"), Map.of()), b = live.getOrDefault(r.get("seasonId"), Map.of());
            Object goal = r.remove("targetAmt");
            r.put("seasonStartDt", date(r.get("seasonStartDt")));
            r.put("seasonEndDt", date(r.get("seasonEndDt")));
            r.put("targetAmt", target && goal != null ? num(goal) : null);
            boolean data = !a.isEmpty() || !b.isEmpty();
            long order = num(a.get("orderAmt")) + num(b.get("orderAmt")), canceled = num(a.get("canceledAmt")) + num(b.get("canceledAmt")), returned = num(a.get("returnedAmt")) + num(b.get("returnedAmt"));
            r.put("orderAmt", data ? order : null);
            r.put("canceledAmt", data ? canceled : null);
            r.put("returnedAmt", data ? returned : null);
            r.put("actualAmt", data ? order - canceled - returned : null);
            LocalDate first = date(a.get("firstSalesDt")), last = date(b.get("lastSalesDt")), missing = date(b.get("returnsMissingToDt"));
            r.put("firstSalesDt", first != null ? first : date(b.get("firstSalesDt")));
            r.put("lastSalesDt", last != null ? last : date(a.get("lastSalesDt")));
            r.put("returnsMissingToDt", missing != null ? missing : date(a.get("returnsMissingToDt")));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("readAt", now);
        m.put("recordedFromDt", seasons.findFirstRecordedDate());
        m.put("recordedToDt", today);
        m.put("actualBasis", "BEFORE_DISCOUNT_LESS_CANCEL_RETURN");
        m.put("targetBasis", "UNDECIDED");
        m.put("targetVisible", target);
        m.put("seasons", rows);
        return m;
    }

    private static long num(Object v) { return v == null ? 0 : v instanceof java.math.BigDecimal d ? d.longValueExact() : ((Number) v).longValue(); }

    private static LocalDate date(Object v) { return v instanceof java.sql.Date d ? d.toLocalDate() : (LocalDate) v; }
}
