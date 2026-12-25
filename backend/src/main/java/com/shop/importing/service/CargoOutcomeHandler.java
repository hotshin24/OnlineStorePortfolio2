package com.shop.importing.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 선적에서 일어난 일을 매입 원장과 입고 원가가 받는 자리. 구현체를 빈으로 두면 선적 처리와 같은 트랜잭션에서 부른다. 예외를 던지면 선적 처리 전체가 되돌려진다.
 * <p>이미 잠겨 있는 것: 발주 → 선적 → 선적 상품 (→ 부대비 청구). 구현체는 그 뒤 순서만 잠근다.
 */
public interface CargoOutcomeHandler {

    /**
     * 실은 상품 1줄.
     *
     * @param replacement 업체 반품의 대체 납품이면 참. 매입을 다시 확정하지 않는다
     * @param incotermsCd FOB·CIF면 출항이 매입 확정이다. DDP는 입고 때다
     */
    record Line(long cargoShipmentId, long cargoShipmentItemId, long inboundPlanId, long purchaseOrderLineId, long supplierVendorId, BigDecimal unitPriceAmt, int shippedQty,
                String currencyCd, String incotermsCd, boolean replacement) {}

    /** 출항. 환율은 ExchangeRateService.base(통화, 출항 일자) */
    void departed(List<Line> lines, LocalDateTime departedAt, LocalDateTime now);

    /** 출항 일시나 수량을 고침 (통관 완료 전). lines는 고친 뒤의 값이고 바뀐 줄만 온다. 출항 일시를 고쳤으면 모든 줄이 온다 */
    void corrected(List<Line> lines, LocalDateTime departedAt, String reason, LocalDateTime now);

    /** 통관 완료. 상품 줄의 관세가 모두 채워졌다 */
    void cleared(long cargoShipmentId, LocalDateTime now);

    /** 부대비 청구를 받거나 취소함. 선적과 발주 가운데 하나만 온다 */
    void chargesChanged(Long cargoShipmentId, Long purchaseOrderId, LocalDateTime now);
}
