package com.shop.payment.pg;

import java.net.URI;
import java.time.Duration;
import java.util.UUID;

/** 운영 담당자가 환경 변수를 주입해 명시적으로 실행하는 테스트 연결 확인. */
public final class TossTestConnectionCheck {
    public static void main(String[] args) {
        try {
            if (args.length != 0) throw new IllegalArgumentException();
            String secret = System.getenv().getOrDefault("SHOP_TOSS_SECRET_KEY", "");
            String clientKey = System.getenv().getOrDefault("SHOP_TOSS_CLIENT_KEY", "");
            TossTestPgConfiguration.validatePair(secret, clientKey);
            var client = new TossTestPgClient(secret, System.getenv("SHOP_ENVIRONMENT"),
                    URI.create("https://api.tosspayments.com"), Duration.ofSeconds(10));
            String order = "connection-check-" + UUID.randomUUID();
            try {
                client.inquire("TOSS_PAYMENTS", null, order);
                throw new IllegalStateException();
            } catch (PgNotFoundException expected) {
                System.out.println("조회 확인: 대상 없음");
            }
            try {
                client.confirm("TOSS_PAYMENTS", "connection-check-" + UUID.randomUUID(), order, 1);
                throw new IllegalStateException();
            } catch (PgDeclinedException expected) {
                if (!java.util.Set.of("INVALID_PAYMENT_KEY", "NOT_FOUND_PAYMENT", "NOT_FOUND_PAYMENT_SESSION").contains(expected.code())) throw new IllegalStateException();
                System.out.println("승인 확인: 잘못된 요청 거절");
            }
            System.out.println("테스트 연결 확인 끝. 실제 승인은 브라우저 검수 필요.");
        } catch (Exception failure) {
            System.err.println("테스트 연결 확인 실패. 환경과 연결 상태를 확인하세요.");
            System.exit(1);
        }
    }
}
