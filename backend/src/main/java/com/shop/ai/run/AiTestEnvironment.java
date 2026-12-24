package com.shop.ai.run;

import com.shop.common.env.ShopEnvironment;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/**
 * 가상 고객 시험(#11-A)을 켜도 되는 환경인지. shop.ai.virtual-customer-db(정해 둔 시험 DB의 "주소:포트")를 적은 서버에서만 켜지고,
 * 적었는데 운영 환경이거나 DB가 다르거나 실제 외부 업체가 하나라도 있으면 앱이 뜨지 않는다.
 */
@Component
class AiTestEnvironment {

    private static final List<String> VENDORS = List.of("shop.payment.pg.client", "shop.notification.vendor.client", "shop.delivery.courier.client", "shop.member.identity-verification.client", "shop.member.social.client");

    private final boolean open;

    AiTestEnvironment(Environment env, ObjectProvider<JdbcConnectionDetails> db) {
        String expected = env.getProperty("shop.ai.virtual-customer-db", "");
        open = !expected.isBlank();
        if (!open) return;
        JdbcConnectionDetails d = db.getIfAvailable();
        String why = problem(ShopEnvironment.of(env) == ShopEnvironment.PRODUCTION || env.acceptsProfiles(Profiles.of("prod")), expected, d == null ? null : d.getJdbcUrl(), VENDORS.stream().map(env::getProperty).toList());
        if (why != null) throw new IllegalStateException("가상 고객 시험을 켤 수 없는 환경: " + why);
    }

    boolean open() { return open; }

    /** 맞으면 null */
    static String problem(boolean prod, String expectedDb, String url, List<String> vendors) {
        if (prod) return "운영 환경";
        if (url == null || !url.startsWith("jdbc:mysql://" + expectedDb + "/")) return "정해 둔 시험 DB가 아님";
        if (vendors.stream().anyMatch(v -> !Objects.equals(v, "fake") && !Objects.equals(v, "demo"))) return "실제 외부 업체가 있음";
        return null;
    }
}
