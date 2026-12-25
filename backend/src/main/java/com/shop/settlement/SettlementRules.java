package com.shop.settlement;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.RoundingMode;

/**
 * 회계 검토 뒤에 확정할 규칙 (WC-459 B). 계산하는 코드는 값을 직접 쓰지 않고 여기서만 읽는다.
 * 넣은 원장 줄은 다시 계산하지 않으므로, 바꾸면 그 뒤에 넣는 줄부터 달라진다.
 */
@Component
public class SettlementRules {

    private final RoundingMode vatRounding;

    /** @param vatRounding 부가세의 원 미만. DOWN 버림(지금 주문의 PG 부가세와 같음), HALF_UP 반올림 */
    public SettlementRules(@Value("${shop.settlement.vat-rounding:DOWN}") RoundingMode vatRounding) {
        if (vatRounding != RoundingMode.DOWN && vatRounding != RoundingMode.HALF_UP) throw new IllegalArgumentException("부가세 끝수는 DOWN이나 HALF_UP: " + vatRounding);
        this.vatRounding = vatRounding;
    }

    public RoundingMode vatRounding() { return vatRounding; }

    /** 부가세를 포함한 금액 안의 부가세 */
    public long vat(long amtWithVat) { return vat(amtWithVat, vatRounding); }

    static long vat(long amtWithVat, RoundingMode m) { return m == RoundingMode.DOWN ? amtWithVat / 11 : (amtWithVat * 2 + 11) / 22; }
}
