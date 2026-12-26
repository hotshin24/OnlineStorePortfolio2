package com.shop.settlement;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.settlement.BalanceMapper.Closing;
import com.shop.settlement.BalanceMapper.Move;
import com.shop.settlement.BalanceMapper.Row;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 월 잔액 (WC-40 A). 가마감할 때 만든다. 월초는 앞 달의 월말이고, 첫 달만 승인된 처음 값이다 */
@Service
public class BalanceService {

    static final Map<String, String> TYPES = Map.of("DEPOSIT", "예치금", "POINT_CONFIRMED", "확정 적립금", "POINT_EXPECTED", "예정 적립금", "UNRECOGNIZED_FREIGHT", "미인식 운임");

    /**
     * 늦게 보인 앞 달의 줄을 이 달의 조정 칸에 넣는 종류 (월 잔액 표의 조정 금액 칸). 고객 업무는 가마감을 기다리지 않으므로 생길 수 있다.
     * 예치금은 전기 자료에도 넣어야 하는데 그 방법이 정해지지 않았고, 운임은 가마감한 달에 넣지 않는 것이 규칙이라 둘은 멈춘다.
     */
    static final Set<String> LATE_ADJUSTED = Set.of("POINT_CONFIRMED", "POINT_EXPECTED");

    private final BalanceMapper mapper;
    private final Clock clock;

    public BalanceService(BalanceMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    /** 부르는 쪽이 모든 정산 달을 잠그고, 이 달과 뒤의 달이 미마감인지 본 뒤에. @param firstMonth 정산을 연 첫 달인가 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void prepare(YearMonth month, long closingId, boolean firstMonth) {
        String ym = ItemCostService.ym(month), previous = ItemCostService.ym(month.minusMonths(1));
        LocalDate first = month.atDay(1);
        Map<String, Long> opening = amounts(firstMonth ? mapper.findOpenings(first) : mapper.findClosings(previous));
        // 이 달 1일 앞의 원장을 지금 모두 더한 값
        Map<String, Long> ledger = mapper.findMoves(ym, null, first).stream().collect(Collectors.groupingBy(m -> m.typeCd, Collectors.summingLong(m -> m.amt)));
        Map<String, Long> late = new HashMap<>();
        if (firstMonth) {   // 처음 값은 사람이 적은 것이라, 여는 날 0시 전에 적힌 원장을 모두 더한 값과 같은지 본다
            List<String> wrong = new ArrayList<>();
            TYPES.forEach((t, nm) -> {
                Long a = opening.get(t);   // 0원이어도 승인한 줄이 있어야 한다
                long b = ledger.getOrDefault(t, 0L);
                if (a == null) wrong.add(nm + " 처음 값이 없음, 원장 " + String.format("%,d", b) + "원");
                else if (a != b) wrong.add(String.format("%s 처음 값 %,d원, 원장 %,d원, 차이 %,d원", nm, a, b, a - b));
            });
            if (!wrong.isEmpty()) throw state("정산을 연 때의 잔액이 원장과 다릅니다: " + String.join(" / ", wrong));
        } else {
            if (opening.size() != TYPES.size()) throw state("앞 달의 잔액이 없습니다: " + previous);
            List<String> stopped = new ArrayList<>();
            TYPES.forEach((t, nm) -> {   // 앞 달을 가마감한 뒤에 앞 달 날짜로 보인 줄
                long d = ledger.getOrDefault(t, 0L) - opening.get(t);
                if (d == 0) return;
                if (LATE_ADJUSTED.contains(t)) late.put(t, d);
                else stopped.add(String.format("%s %,d원", nm, d));
            });
            if (!stopped.isEmpty()) throw state("앞 달을 가마감한 뒤에 들어온 줄이 있습니다: " + String.join(" / ", stopped) + ". 앞 달을 다시 열어 넣으세요.");
        }
        List<Move> moves = mapper.findMoves(ym, first, first.plusMonths(1));
        Map<String, Long> rows = amounts(mapper.countRows(ym, first, first.plusMonths(1)));
        mapper.deleteFrom(ym);
        for (String type : TYPES.keySet()) {
            Row r = new Row();
            r.balanceYm = ym;
            r.balanceTypeCd = type;
            r.previousBalanceYm = firstMonth ? null : previous;
            r.settlementClosingId = closingId;
            r.openingBalanceAmt = opening.getOrDefault(type, 0L);
            for (Move m : moves) if (type.equals(m.typeCd)) {
                switch (m.reasonCd) {   // 줄어드는 까닭의 칸은 +로 적는다
                    case "EARNED" -> r.earnedAmt = m.amt;
                    case "RESTORED" -> r.restoredAmt = m.amt;
                    case "USED" -> r.usedAmt = -m.amt;
                    case "WITHDRAWN" -> r.withdrawnAmt = -m.amt;
                    case "REVOKED" -> r.revokedAmt = -m.amt;
                    case "EXPIRED" -> r.expiredAmt = -m.amt;
                    case "ADJUSTED" -> r.adjustedAmt = m.amt;
                    default -> throw new IllegalStateException("모르는 까닭: " + m.reasonCd);
                }
                r.ledgerTotalAmt += m.amt;
            }
            long d = late.getOrDefault(type, 0L);
            r.adjustedAmt += d;
            r.ledgerTotalAmt += d;
            r.ledgerRowCnt = rows.getOrDefault(type, 0L).intValue();
            r.closingBalanceAmt = r.openingBalanceAmt + r.ledgerTotalAmt;
            r.calculatedAt = LocalDateTime.now(clock);
            mapper.insert(r);
        }
    }

    private static Map<String, Long> amounts(List<Closing> rows) { return rows.stream().collect(Collectors.toMap(c -> c.typeCd, c -> c.amt)); }

    private static BusinessException state(String m) { return new BusinessException(ErrorCode.SETTLEMENT_STATE, m); }
}
