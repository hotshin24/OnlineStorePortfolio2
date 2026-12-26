package com.shop.resilience;

import java.net.URI;

/** 시험용 서버는 내 컴퓨터의 정해 둔 포트에만 붙는다. 실제 모델이나 결제사, 다른 세션의 DB로 나가는 길을 막는다 */
final class Loopback {

    private Loopback() {}

    static URI require(String url) {
        URI u = URI.create(url);
        if (!"http".equals(u.getScheme()) || !"127.0.0.1".equals(u.getHost()) || u.getPort() <= 0) throw new IllegalStateException("127.0.0.1의 가짜 서버만 쓸 수 있습니다: " + url);
        return u;
    }

    /** 장애 시험 DB(3367)나 그 앞의 중계(3368)만 */
    static void requireChaosDb(String host, String port) {
        if (!"127.0.0.1".equals(host) || !("3367".equals(port) || "3368".equals(port))) throw new IllegalStateException("장애 시험 DB가 아닙니다: " + host + ":" + port);
    }
}
