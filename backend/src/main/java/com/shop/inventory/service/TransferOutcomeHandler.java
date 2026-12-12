package com.shop.inventory.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Map;

/**
 * 창고 이동이 배송·주문·결제에 넘기는 결과 (구현 IM-286 A, IM-288 A). 재고 모듈은 배송을 직접 부르지 않고 이 인터페이스만 알고, 배송 모듈이 구현한다.
 * 모두 창고 이동 트랜잭션 안에서 부른다.
 */
public interface TransferOutcomeHandler {

    /** 주문 행 → 출고 요청 행을 잠근다 (피킹 결품과 같은 순서: 주문 → 출고 요청 → 입고 예정 → 현재고, DC-148 A·IC-503 A) */
    void lock(Collection<Long> orderItemIds);

    /** 주문 상품별 출고 법정 기한 (출고 요청이 없으면 빠짐). 전환·해제 순서에 쓴다 (구현 IM-285 A) */
    Map<Long, LocalDate> dueDates(Collection<Long> orderItemIds);

    /** 실물 전환으로 할당이 된 주문 상품. 모든 줄의 입고 대기가 끝난 출고 요청을 재고 입고 대기 → 출고 대기로 (DC-170 A) */
    void stockSecured(Collection<Long> orderItemIds, LocalDateTime now);

    /** 검수 양품 부족 결품 (IC-476 A): 출고 요청 상품 결품·주문 취소 수량·공급 곤란 통지·결품 환불 요청. key = 해제 이력 요청 키 */
    void inspectionShortage(long orderItemId, int qty, String key, LocalDateTime now);
}
