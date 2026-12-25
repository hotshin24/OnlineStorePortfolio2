package com.shop.settlement;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 회계 검토 뒤에 확정할 규칙 (WC-459 B). 계산하는 코드는 값을 직접 쓰지 않고 여기서만 읽는다.
 * 넣은 원장 줄은 다시 계산하지 않으므로, 바꾸면 그 뒤에 넣는 줄부터 달라진다.
 */
@Component
public class SettlementRules {

    private final RoundingMode vatRounding, pgFeeRounding;
    private final boolean returnOnRefund;

    /** 지금 쓰는 기준 파일의 값으로 */
    @Autowired
    public SettlementRules() { this(JournalPolicy.load(JournalPolicy.CURRENT)); }

    private SettlementRules(JournalPolicy p) {
        this(p.yes("VAT_ROUND_HALF_UP_YN") ? RoundingMode.HALF_UP : RoundingMode.DOWN, p.yes("PG_FEE_ROUND_HALF_UP_YN") ? RoundingMode.HALF_UP : RoundingMode.DOWN, p.yes("RETURN_REVENUE_ON_REFUND_YN"));
        if (p.yes("PG_FEE_ON_PAYOUT_MONTH_YN")) throw new IllegalStateException("입금된 달의 수수료는 아직 셈하지 못함");
    }

    /**
     * @param vatRounding    부가세의 원 미만. DOWN 버림(지금 주문의 PG 부가세와 같음), HALF_UP 반올림
     * @param pgFeeRounding  계약으로 계산한 PG 수수료의 원 미만 [확인 필요: PG 계약]
     * @param returnOnRefund 반품의 매출을 빼는 날. false 환불을 확정한 날, true 환불이 끝난 날 (WC-467 A, 미확정)
     */
    SettlementRules(RoundingMode vatRounding, RoundingMode pgFeeRounding, boolean returnOnRefund) {
        this.returnOnRefund = returnOnRefund;
        this.vatRounding = known(vatRounding);
        this.pgFeeRounding = known(pgFeeRounding);
    }

    private static RoundingMode known(RoundingMode m) {
        if (m != RoundingMode.DOWN && m != RoundingMode.HALF_UP) throw new IllegalArgumentException("끝수는 DOWN이나 HALF_UP: " + m);
        return m;
    }

    /**
     * 계약대로면 나와야 하는 PG 수수료 (부가세 제외). 취소는 비율 수수료만 돌려받고 건당 수수료는 돌려받지 않는 것으로 본다 [확인 필요: PG 계약]
     *
     * @param ratePercent 수수료율 + 무이자 분담률, 퍼센트
     */
    public long pgFee(long transactionAmt, BigDecimal ratePercent, long fixedFeeAmt) {
        long fee = BigDecimal.valueOf(Math.abs(transactionAmt)).multiply(ratePercent).movePointLeft(2).setScale(0, pgFeeRounding).longValueExact();
        return transactionAmt < 0 ? -fee : fee + fixedFeeAmt;
    }

    public boolean returnOnRefund() { return returnOnRefund; }

    public RoundingMode vatRounding() { return vatRounding; }

    /** 부가세를 포함한 금액 안의 부가세 */
    public long vat(long amtWithVat) { return vat(amtWithVat, vatRounding); }

    static long vat(long amtWithVat, RoundingMode m) { return m == RoundingMode.DOWN ? amtWithVat / 11 : (amtWithVat * 2 + 11) / 22; }
}
