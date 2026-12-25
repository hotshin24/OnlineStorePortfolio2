package com.shop.payment.point;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.payment.point.PointLedgerMapper.HistoryLine;
import com.shop.payment.point.PointLedgerMapper.Upcoming;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/** 고객의 적립금 잔액과 내역. 회원은 토큰의 회원 ID로만 찾는다. 차감 내역, 관리자, 지급 사유는 주지 않는다 (21번 화면) */
@RestController
@RequestMapping("/api/members/me/points")
public class MePointController {

    static final int MAX_SIZE = 50, EXPIRING_DAYS = 30;
    private static final Set<String> GROUPS = Set.of("EARNED", "USED", "EXPIRED");

    private final PointLedgerService points;
    private final PointLedgerMapper mapper;
    private final Clock clock;

    public MePointController(PointLedgerService points, PointLedgerMapper mapper, Clock clock) {
        this.points = points;
        this.mapper = mapper;
        this.clock = clock;
    }

    /**
     * @param balanceAmt     지금 쓸 수 있는 금액
     * @param scheduledAmt   구매를 확정하면 들어올 금액. 잔액에 들어 있지 않다
     * @param expiringAmt    오늘부터 30일 안에 끝나는 금액 (잔액에 들어 있음). 0이면 firstExpiresDt는 null
     * @param hasHistory     내역이 한 줄이라도 있음
     */
    public record Balance(long balanceAmt, long scheduledAmt, long expiringAmt, LocalDate firstExpiresDt, boolean hasHistory) {}

    /** nextCursor가 null이면 더 없다. 다음 쪽은 그대로 cursor에 넣는다 */
    public record History(List<HistoryLine> items, Long nextCursor) {}

    @GetMapping
    public Balance balance(@AuthenticationPrincipal Jwt jwt) {
        long id = memberId(jwt);
        LocalDate today = LocalDate.now(clock);
        Upcoming u = mapper.findUpcoming(id, today, today.plusDays(EXPIRING_DAYS));
        return new Balance(points.balance(id), u.scheduledAmt(), u.expiringAmt(), u.firstExpiresDt(), !mapper.findHistory(id, null, null, 1).isEmpty());
    }

    /** group: 비우면 모두, EARNED(들어온 것과 거둬 간 것) | USED(쓴 것과 돌려받은 것) | EXPIRED */
    @GetMapping("/history")
    public History history(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String group, @RequestParam(required = false) Long cursor, @RequestParam(defaultValue = "10") int size) {
        if (group != null && !GROUPS.contains(group)) throw new BusinessException(ErrorCode.INVALID_REQUEST, "group은 EARNED, USED, EXPIRED 가운데 하나입니다.");
        int n = Math.clamp(size, 1, MAX_SIZE);
        List<HistoryLine> rows = mapper.findHistory(memberId(jwt), group, cursor, n + 1);
        List<HistoryLine> page = rows.size() > n ? rows.subList(0, n) : rows;
        return new History(page, rows.size() > n ? page.getLast().pointLedgerId() : null);
    }

    private static long memberId(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }
}
