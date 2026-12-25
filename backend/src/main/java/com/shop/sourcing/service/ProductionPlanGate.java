package com.shop.sourcing.service;

/**
 * 발주가 생산 계획에 묻는 자리 (WC-415 A). 생산 관리 모듈이 구현한다. 구현이 없으면 계획을 붙이는 발주는 400 PURCHASE_ORDER_NOT_OPENED.
 * 부르는 트랜잭션 안에서 생산 계획 행을 잠근다. 잠금 순서는 협력사 → 생산 계획 → 발주라 발주를 잠그기 전에 부른다.
 */
public interface ProductionPlanGate {

    /** 승인된 계획이고 그 스타일의 것인지. 아니면 예외 */
    void requireApproved(long productionPlanId, long styleId);

    /** 이 계획으로 발주를 확정했다 */
    void ordered(long productionPlanId);
}
