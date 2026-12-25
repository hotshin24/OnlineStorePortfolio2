package com.shop.payment.deposit;

import com.shop.payment.deposit.DepositLedgerMapper.HistoryLine;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 고객의 예치금 잔액과 내역. 회원은 토큰의 회원 ID로만 찾는다. 차감 내역, 관리자, 조정 사유는 주지 않는다 */
@RestController
@RequestMapping("/api/members/me/deposits")
public class MeDepositController {

    static final int MAX_SIZE = 50;

    private final DepositLedgerService deposits;
    private final DepositLedgerMapper mapper;

    public MeDepositController(DepositLedgerService deposits, DepositLedgerMapper mapper) {
        this.deposits = deposits;
        this.mapper = mapper;
    }

    /** payoutableAmt: 그 가운데 계좌로 출금할 수 있는 금액(현금성). hasHistory: 내역이 한 줄이라도 있음. 잔액이 0원이어도 메뉴를 보이려고 준다 */
    public record Balance(long balanceAmt, long payoutableAmt, boolean hasHistory) {}

    /** nextCursor가 null이면 더 없다. 다음 쪽은 그대로 cursor에 넣는다 */
    public record History(List<HistoryLine> items, Long nextCursor) {}

    @GetMapping
    public Balance balance(@AuthenticationPrincipal Jwt jwt) {
        long id = memberId(jwt);
        return new Balance(deposits.balance(id), deposits.payoutable(id), !mapper.findHistory(id, null, 1).isEmpty());
    }

    @GetMapping("/history")
    public History history(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) Long cursor, @RequestParam(defaultValue = "10") int size) {
        int n = Math.clamp(size, 1, MAX_SIZE);
        List<HistoryLine> rows = mapper.findHistory(memberId(jwt), cursor, n + 1);
        List<HistoryLine> page = rows.size() > n ? rows.subList(0, n) : rows;
        return new History(page, rows.size() > n ? page.getLast().depositLedgerId() : null);
    }

    private static long memberId(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }
}
