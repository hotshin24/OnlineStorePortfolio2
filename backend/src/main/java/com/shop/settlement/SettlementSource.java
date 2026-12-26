package com.shop.settlement;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 정산 숫자의 출처 표시. 장부에 있는 줄도 가짜 결제사, 은행, 택배사가 만들었으면 실제로 오간 돈이 아니다 (IM-1602~1606의 조건 8).
 * 지금 설정으로 정하므로, 가짜로 쓰던 서버를 실제 업체로 바꾸면 그 전에 쌓인 가짜 줄까지 N이 된다. 실제 업체를 붙일 때는 새 DB로 시작해야 한다.
 */
@Component
public class SettlementSource {

    private static final String PG = "shop.payment.pg.client", COURIER = "shop.delivery.courier.client", MESSAGE = "shop.notification.vendor.client", BANK = "shop.settlement.bank.client";
    private static final Map<String, List<String>> BY_KIND = Map.of("PG_FEE", List.of(PG), "PG_DEPOSIT", List.of(PG, BANK), "ESCROW_PAYOUT", List.of(PG), "BANK_WITHDRAWAL", List.of(BANK),
            "COURIER_BILL", List.of(COURIER), "NOTIFICATION_BILL", List.of(MESSAGE), "EASY_PAY_PROMOTION", List.of(PG), "STATISTICS", List.of(PG));

    private final Environment env;

    public SettlementSource(Environment env) { this.env = env; }

    /** 하나라도 가짜면 Y. 은행은 실제로 붙인 것이 없어 설정이 없으면 가짜다 */
    public String fakeVendorYn() { return yn(List.of(PG, COURIER, MESSAGE, BANK)); }

    /** 모르는 대사 종류는 가짜로 본다 */
    public String fakeVendorYn(String reconciliationKindCd) {
        List<String> keys = BY_KIND.get(reconciliationKindCd);
        return keys == null ? "Y" : yn(keys);
    }

    private String yn(List<String> keys) {
        return keys.stream().anyMatch(k -> List.of("", "fake", "demo").contains(env.getProperty(k, "").trim().toLowerCase())) ? "Y" : "N";
    }
}
