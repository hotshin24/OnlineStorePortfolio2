package com.shop.ops;

import java.util.Map;

/** 표 이름의 접두어로 도메인을 가른다 (저장 용량 관제). 운영 기반(SYS_) 표는 안의 갈래까지 나눈다. 모르는 접두어는 버리지 않고 OTHER에 넣어 합계가 표의 합과 같게 한다 */
public enum StorageDomain {
    MEMBER, PRODUCT, ORDER, PAYMENT, STOCK, DELIVERY, CLAIM, PROMOTION, SUPPLY, CODE, ADMIN, SYSTEM, BATCH, NOTIFICATION, STATISTICS, AI, OTHER;

    private static final Map<String, StorageDomain> PREFIX = Map.of("MBR", MEMBER, "PRD", PRODUCT, "ORD", ORDER, "PAY", PAYMENT, "INV", STOCK, "DLV", DELIVERY, "CLM", CLAIM, "PRM", PROMOTION, "SCM", SUPPLY);

    public static StorageDomain of(String table) {
        int i = table.indexOf('_');
        String head = i < 0 ? "" : table.substring(0, i);
        if (!"SYS".equals(head)) return PREFIX.getOrDefault(head, OTHER);
        if (table.startsWith("SYS_AI_")) return AI;
        if (table.startsWith("SYS_BATCH_")) return BATCH;
        if (table.startsWith("SYS_NOTIFICATION_")) return NOTIFICATION;
        if (table.startsWith("SYS_STAT_")) return STATISTICS;
        if (table.equals("SYS_CODE") || table.startsWith("SYS_CODE_")) return CODE;
        // 관리자 작업 로그는 이름이 SYS_ADMIN_으로 시작하지만 감사 로그라 시스템에 넣는다 (정의서의 도메인과 같게)
        return table.startsWith("SYS_ADMIN_") && !table.equals("SYS_ADMIN_ACTION_LOG") ? ADMIN : SYSTEM;
    }
}
