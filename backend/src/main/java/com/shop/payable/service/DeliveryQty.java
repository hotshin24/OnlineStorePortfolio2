package com.shop.payable.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 납품 하나(처음 입고 + 입고 예정)에서 지급에 담을 수 있는 수량 (부분 지급, 2026-12-25 사용자 답).
 *
 * @param undecided     어떻게 할지 정하지 않은 불량. 업체 반품을 승인하면 정한 것이 된다
 * @param payable       담을 수 있는 수량: 검수한 수량 - undecided. 정하지 않은 불량과, 검수가 늦은 물건을 담게 할지는 사용자 답을 기다린다. 답이 오면 이 값만 고친다
 * @param inPayment     이미 지급에 담긴 수량
 * @param selected      지금 고른 것 가운데 아직 담기지 않은 수량
 * @param noticeOverdue 하도급인데 검사 결과를 기한 안에 알리지 않음. 하도급법 9조 2항은 합격으로 보므로 화면이 크게 알린다
 */
record DeliveryQty(String receiptNo, long received, long inspected, long defective, long undecided, long payable, long inPayment, long selected, boolean noticeOverdue) {

    static DeliveryQty of(Map<String, Object> m, LocalDate today, int noticeDays) {
        long inspected = n(m, "INSPECTED_QTY"), defective = n(m, "DEFECTIVE_QTY"), undecided = defective - n(m, "DECIDED_QTY");
        boolean overdue = "Y".equals(m.get("SUBCONTRACT_ACT_APPLIED_YN")) && m.get("INSPECTION_NOTIFIED_AT") == null && m.get("ARRIVED_AT") instanceof LocalDateTime at
                && today.isAfter(at.toLocalDate().plusDays(noticeDays));
        return new DeliveryQty((String) m.get("RECEIPT_NO"), n(m, "RECEIVED_QTY"), inspected, defective, undecided, inspected - undecided, n(m, "IN_PAYMENT_QTY"), n(m, "SELECTED_QTY"), overdue);
    }

    long after() { return inPayment + selected; }

    private static long n(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }
}
