package com.shop.settlement;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.settlement.JournalBook.Amount;
import com.shop.settlement.JournalMapper.Row;
import org.springframework.beans.factory.annotation.Value;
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
import java.util.stream.Collectors;

/** 한 달의 전기 자료 (WC-458 A). 가마감할 때 만들고 그 뒤에는 고치지 않는다. 원천과 계정 정책만으로 언제든 다시 만들 수 있다 (WC-473 A) */
@Service
public class JournalService {

    /** 회계 시스템의 계정 번호를 아직 모를 때 적는 값. 이런 줄이 있는 달은 회계로 넘기지 못한다 */
    static final String NO_ACCOUNT = "미정";

    private final JournalMapper mapper;
    private final Clock clock;

    private final boolean temporaryAllowed;

    /** @param temporaryAllowed 회계 검토 전 정책으로 전기 자료를 만들어도 되는 곳인가. 시험 환경에서만 켠다 (WC-473 A) */
    public JournalService(JournalMapper mapper, Clock clock, @Value("${shop.settlement.temporary-policy-enabled:false}") boolean temporaryAllowed) {
        this.temporaryAllowed = temporaryAllowed;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** 원천에서 다시 센다. 저장하지 않는다 */
    @Transactional(readOnly = true)
    public JournalBook compute(YearMonth month, String policyVersion) {
        String ym = ItemCostService.ym(month);
        LocalDate first = month.atDay(1), next = first.plusMonths(1);
        List<Amount> all = new ArrayList<>(mapper.findRevenue(ym));
        all.addAll(mapper.findOtherOut(ym, first, next));
        all.addAll(mapper.findFreight(ym));
        all.addAll(mapper.findPgFees(first, next));
        all.addAll(mapper.findCustomerPayments(first, next));
        all.addAll(mapper.findDeposits(first, next));
        all.addAll(mapper.findPgPayouts(first, next));
        all.addAll(mapper.findPurchases(first, next));
        all.addAll(mapper.findSupplierPayments(first, next));
        all.addAll(mapper.findAdjustments(ym));
        return JournalBook.of(JournalPolicy.load(policyVersion), all);
    }

    /** 부르는 쪽이 그 달을 잠근 뒤에. 짝이 정해지지 않은 금액이 하나라도 있으면 만들지 않고 멈춘다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public JournalBook build(YearMonth month, long closingId) {
        if (!temporaryAllowed && !JournalPolicy.reviewed(JournalPolicy.CURRENT)) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "계정 기준이 회계 검토 전이라 이 서버에서는 전기 자료를 만들 수 없습니다.");
        List<String> changed = JournalPolicy.load(JournalPolicy.CURRENT).differentFrom(mapper.findSettings().stream().filter(s -> s.val != null).collect(Collectors.toMap(s -> s.codeCd, s -> s.val)));
        if (!changed.isEmpty()) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "정책값이 회계 기준 " + JournalPolicy.CURRENT + "와 다릅니다: " + String.join(", ", changed));
        JournalBook b = compute(month, JournalPolicy.CURRENT);
        if (!b.problems().isEmpty()) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "계정이 정해지지 않은 금액이 있습니다: " + String.join(", ", b.problems()));
        if (b.difference() != 0) throw new IllegalStateException("차변과 대변이 다름: " + b.difference());
        mapper.deleteMonth(closingId);
        Map<String, String> numbers = new HashMap<>();
        LocalDateTime now = LocalDateTime.now(clock);
        for (JournalBook.Line l : b.lines()) {
            Row r = new Row();
            r.settlementClosingId = closingId;
            r.journalLineSn = b.lines().indexOf(l) + 1;
            r.l = l;
            r.externalAccountNo = numbers.computeIfAbsent(l.accountCd(), a -> {
                String no = mapper.findExternalAccountNo(a);
                return no == null || no.isBlank() ? NO_ACCOUNT : no;
            });
            r.calculatedAt = now;
            mapper.insert(r);
        }
        return b;
    }
}
