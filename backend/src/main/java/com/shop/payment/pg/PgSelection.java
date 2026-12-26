package com.shop.payment.pg;

import java.util.List;

public final class PgSelection {
    private PgSelection() {}
    public static PgClient select(List<PgClient> clients, String pgCd, String environment) {
        if (environment != null) return clients.stream().filter(c -> c.supports(pgCd) && environment.equals(c.environmentCode()))
                .findFirst().orElseThrow(() -> new IllegalStateException("결제 환경의 PG 어댑터 없음"));
        String selected = clients.stream().anyMatch(c -> "PG_TEST".equals(c.environmentCode())) ? "PG_TEST" : "FAKE";
        return clients.stream().filter(c -> c.supports(pgCd) && selected.equals(c.environmentCode())).findFirst()
                .orElseThrow(() -> new IllegalStateException("선택한 환경의 PG 어댑터 없음"));
    }
}
