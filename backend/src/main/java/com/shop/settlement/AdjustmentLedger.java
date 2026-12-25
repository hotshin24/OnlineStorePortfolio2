package com.shop.settlement;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.settlement.AdjustmentRows.Ledger;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 손실·조정 원장에 줄을 넣는 단 하나의 길. 부르는 쪽 트랜잭션 안에서만 돈다. 줄은 고치거나 지우지 않고, 틀리면 반대 금액의 정정 줄을 넣는다 (WC-405 A).
 * 넣는 달이 열려 있는지 여기서 한 번 더 본다. 공유로 잠그므로 커밋할 때까지 그 달을 가마감할 수 없다 (WC-48 A).
 */
@Component
public class AdjustmentLedger {

    private final AdjustmentMapper mapper;
    private final JournalPolicy policy = JournalPolicy.load(JournalPolicy.CURRENT);

    /** 기준에서 재무 담당에게 맡긴 두 유형만 선택한 상대 계정을 받는다. */
    String counter(String type, String account, String selected) {
        JournalPolicy.Pair pair = policy.pair("ADJUSTMENT", type);
        if (pair == null || !JournalPolicy.ROW.equals(pair.debit()))
            throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "회계 기준에 조정 계정의 짝이 없습니다: " + type);
        String code = JournalPolicy.ROW_COUNTER.equals(pair.credit()) ? selected : pair.credit();
        if (code == null || code.equals(account) || mapper.findAccounts().stream().noneMatch(a -> code.equals(a.accountCd)))
            throw new BusinessException(ErrorCode.SETTLEMENT_INVALID, "전기 계정과 다른 상대 계정을 확인하세요.");
        return code;
    }

    public AdjustmentLedger(AdjustmentMapper mapper) { this.mapper = mapper; }

    /** 지금 줄을 넣을 달 (202612). 없으면 409 */
    @Transactional(propagation = Propagation.MANDATORY)
    public String openMonth() {
        String ym = mapper.lockOpenMonth();
        if (ym == null) throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "열려 있는 정산 달이 없습니다.");
        return ym;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void requireOpen(String ym) {
        if (mapper.lockMonthIfOpen(ym) == null)
            throw new BusinessException(ErrorCode.SETTLEMENT_STATE, ym.substring(0, 4) + "-" + ym.substring(4) + "은 이제 열려 있지 않습니다. 요청을 거두고 열린 달로 다시 올리세요.");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public long post(Ledger l) {
        requireOpen(l.adjustmentYm);
        if ("Y".equals(l.correctionYn)) {
            Ledger original = l.originalAdjustmentLedgerId == null ? null : mapper.findLedger(l.originalAdjustmentLedgerId);
            if (original == null || !"N".equals(original.correctionYn))
                throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "정정할 원장 줄이 없습니다.");
            l.accountCd = original.accountCd;
            l.counterAccountCd = original.counterAccountCd;
        } else {
            l.counterAccountCd = counter(l.adjustmentTypeCd, l.accountCd, l.counterAccountCd);
        }
        try {
            mapper.insertLedger(l);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.SETTLEMENT_STATE, "같은 일이 이미 손실·조정 원장에 있습니다.");
        }
        return l.adjustmentLedgerId;
    }
}
