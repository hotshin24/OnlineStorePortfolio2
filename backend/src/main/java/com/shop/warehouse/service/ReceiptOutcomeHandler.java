package com.shop.warehouse.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 입고와 검수가 끝난 것을 다른 모듈(매입 원장, 입고 원가)이 받는 자리. 구현체를 빈으로 두면 입고·검수와 같은 트랜잭션에서 부른다. 구현체가 없으면 아무 일도 없다.
 * <p>부를 때 이미 잠겨 있는 것: 발주 → 입고 작업 → 입고 예정 → 현재고. 구현체는 그 뒤 순서인 매입 원장 → 지급 건만 잠근다.
 * 예외를 던지면 입고나 검수 전체가 되돌려진다.
 */
public interface ReceiptOutcomeHandler {

    /**
     * 받은 줄 1개.
     *
     * @param rootReceiptId 처음 입고 작업. 정정 작업의 줄이어도 처음 입고를 가리킨다
     * @param replacement   업체 반품의 대체 납품이면 참. 매입 확정을 만들지 않고 원가만 만든다
     * @param currencyCd    발주 통화. unitPriceAmt가 이 통화의 값이다
     * @param incotermsCd   인도 조건. FOB·CIF는 출항 때 이미 매입이 확정됐다 (CargoOutcomeHandler). 국내 납품과 DDP는 입고 때다
     */
    record Line(long rootReceiptId, long receiptLineId, long inboundPlanId, long purchaseOrderLineId, long supplierVendorId, boolean subcontractActApplied,
                BigDecimal unitPriceAmt, int receivedQty, boolean replacement, String currencyCd, String incotermsCd) {}

    /** 입고 완료. 받기로 한 줄만 온다. 처리 대기 줄은 오지 않는다 */
    void received(List<Line> lines, LocalDateTime arrivedAt, LocalDateTime now);

    /**
     * 입고 정정.
     *
     * @param reversedReceiptLineId 되돌려진 줄 (앞서 received나 corrected로 준 줄)
     * @param line                  다시 적은 줄. 0개로 고쳤으면 null
     */
    void corrected(long reversedReceiptLineId, Line line, String reason, LocalDateTime arrivedAt, LocalDateTime now);

    /**
     * 검수 대기 수량이 바뀜 (검수 완료, 검수 정정, 입고 정정 뒤). 0이면 그 입고의 그 예정은 검수가 모두 끝난 것이다.
     *
     * @param remaining 입고 예정 → 아직 검수하지 않은 수량
     */
    void inspectionChanged(long rootReceiptId, Map<Long, Integer> remaining, LocalDateTime now);
}
