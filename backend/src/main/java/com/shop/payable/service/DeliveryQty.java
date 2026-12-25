package com.shop.payable.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 납품 하나(선적으로 산 물건은 선적 상품 하나, receiptNo 자리에 B/L 번호)(처음 입고 + 입고 예정)에서 지급에 담을 수 있는 수량 (부분 지급, 2026-12-25 사용자 답).
 *
 * @param undecided     어떻게 할지 정하지 않은 불량. 업체 반품은 내보내 차감이 적혀야, 대체 납품은 승인하면 정한 것이 된다
 * @param payable       담을 수 있는 수량: 검수한 수량 - undecided + deemed. 불량을 까닭과 증빙을 남기고 담는 것은 둘 칸을 정하는 중이라 아직 막혀 있다
 * @param deemed        합격 간주: 하도급 물건을 받고 기한(정책값, 10일) 안에 검사 결과를 알리지 않아 하도급법 9조 2항이 합격으로 보는 미검수 수량. 실제 검수 합격과 섞지 않고 따로 보인다.
 *                      대금만 열 뿐 재고는 그대로 검수 대기다. 정당한 사유가 있으면 간주되지 않으므로 운영 전 법률 검토가 필요하다
 * @param inPayment     이미 지급에 담긴 수량
 * @param selected      지금 고른 것 가운데 아직 담기지 않은 수량
 */
record DeliveryQty(String receiptNo, long received, long inspected, long defective, long undecided, long deemed, long payable, long inPayment, long selected) {

    static DeliveryQty of(Map<String, Object> m, LocalDate today, int noticeDays) {
        long inspected = n(m, "INSPECTED_QTY"), defective = n(m, "DEFECTIVE_QTY"), undecided = defective - n(m, "DECIDED_QTY");
        boolean overdue = "Y".equals(m.get("SUBCONTRACT_ACT_APPLIED_YN")) && m.get("INSPECTION_NOTIFIED_AT") == null && m.get("ARRIVED_AT") instanceof LocalDateTime at
                && today.isAfter(at.toLocalDate().plusDays(noticeDays));
        if (m.containsKey("PAY_ON_SHIPMENT_YN")) {   // FOB·CIF: 계약이 선적 기준이면 실은 수량까지, 아니면 검수한 수량까지 (WC-439 A). 하도급이 아니라 합격 간주는 없다
            long shipped = n(m, "RECEIVED_QTY");
            return new DeliveryQty((String) m.get("RECEIPT_NO"), shipped, inspected, defective, undecided, 0, "Y".equals(m.get("PAY_ON_SHIPMENT_YN")) ? shipped : inspected - undecided, n(m, "IN_PAYMENT_QTY"), n(m, "SELECTED_QTY"));
        }
        long deemed = overdue ? Math.max(0, n(m, "RECEIVED_QTY") - inspected) : 0;
        return new DeliveryQty((String) m.get("RECEIPT_NO"), n(m, "RECEIVED_QTY"), inspected, defective, undecided, deemed, inspected - undecided + deemed, n(m, "IN_PAYMENT_QTY"), n(m, "SELECTED_QTY"));
    }

    long after() { return inPayment + selected; }

    /** 담긴 수량 가운데 합격 간주로만 설명되는 수량. 검수한 것부터 담은 것으로 본다 */
    long deemedInPayment() { return deemed == 0 ? 0 : Math.max(0, after() - (inspected - undecided)); }

    private static long n(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }
}
