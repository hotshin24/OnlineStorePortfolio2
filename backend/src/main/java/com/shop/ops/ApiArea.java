package com.shop.ops;

/** API 지표를 나누는 구역. 일반 업무와 AI를 갈라 본다. 관제 자신의 조회는 업무 숫자에 섞지 않는다 */
public enum ApiArea {
    CUSTOMER, ADMIN, WEBHOOK, AI, OPS;

    /** API가 아니면(사진 등) null */
    static ApiArea of(String path) {
        if (path == null || !path.startsWith("/api/")) return null;
        if (under(path, "/api/admin/ops")) return OPS;
        if (under(path, "/api/admin/ai") || under(path, "/api/members/ai")) return AI;
        if (under(path, "/api/pg/webhooks")) return WEBHOOK;
        return under(path, "/api/admin") ? ADMIN : CUSTOMER;
    }

    private static boolean under(String path, String base) { return path.equals(base) || path.startsWith(base + "/"); }
}
