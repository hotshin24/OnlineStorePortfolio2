package com.shop.payable.mapper;

import com.shop.payable.domain.PurchaseLedgerRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 매입 원장과 협력사 지급의 조회, 지급 번호 채우기 */
@Mapper
public interface PayableMapper {

    // 매입 원장
    List<Long> findLiveConfirmIdsOfLine(@Param("receiptLineId") long receiptLineId);

    List<Long> findLiveConfirmIdsOfShipmentItem(@Param("shipmentItemId") long shipmentItemId);

    /** 이 입고 줄의 물건에 걸린, 취소하지 않은 업체 반품 번호 */
    List<String> findLiveReturnsOfLine(@Param("receiptLineId") long receiptLineId);

    /** 짝(원래 줄과 되돌린 줄)이 아직 지급에 담기지 않았는데 ids에 없는 행 */
    List<Long> findUnpairedIds(@Param("ids") Collection<Long> ids);

    List<Long> findIdsToLock(@Param("ids") Collection<Long> ids);

    List<Map<String, Object>> findDeliveries(@Param("ids") Collection<Long> ids);

    List<Long> findLeftOutMinusIds(@Param("ids") Collection<Long> ids);

    List<Map<String, Object>> findSettlement(@Param("supplierId") long supplierId, @Param("orderNo") String orderNo);

    int attachToPayment(PurchaseLedgerRow row);

    int releaseFromPayment(PurchaseLedgerRow row);

    List<Long> findLedgerIdsOfPayment(@Param("paymentId") long paymentId);

    /** 하도급 적용 확정 행의 도착 일자 (기산 후보) */
    List<LocalDate> findSubcontractReceiptDates(@Param("ids") Collection<Long> ids);

    /** 매달 약정한 세금계산서 발행일. 약정이 없으면 null */
    Integer findAgreedInvoiceDay(@Param("supplierId") long supplierId);

    /** 지급에 담지 않은 이 협력사의 대금 */
    List<Map<String, Object>> findPayable(@Param("supplierId") long supplierId);

    List<Map<String, Object>> findPayableSuppliers();

    List<Map<String, Object>> findLedgersOfPayment(@Param("paymentId") long paymentId);

    // 지급
    String maxPaymentNo(@Param("prefix") String prefix);

    Long findPaymentId(@Param("paymentNo") String paymentNo);

    /** 같은 세금계산서를 쓴, 취소하지 않은 다른 지급 */
    String findPaymentNoOfEvidence(@Param("evidenceNo") String evidenceNo, @Param("exceptId") long exceptId, @Param("supplierId") Long supplierId);

    Map<String, Object> findPayment(@Param("paymentId") long paymentId);

    long countPayments(@Param("f") PaymentFilter f);

    List<Map<String, Object>> findPayments(@Param("f") PaymentFilter f, @Param("limit") int limit, @Param("offset") long offset);

    /** 눈에 띄어야 할 것: LEGAL_OVERDUE_CNT, RESULT_UNKNOWN_CNT */
    Map<String, Object> findPaymentAlerts(@Param("today") LocalDate today);

    List<Map<String, Object>> findPaymentHist(@Param("paymentId") long paymentId);

    /** 끝나지 않은 지급 번호 (협력사 거래 종료 검사, WC-437 A) */
    List<String> findOpenPaymentNos(@Param("supplierId") long supplierId);

    long countUnpaidLedgers(@Param("supplierId") long supplierId);

    /**
     * @param status OPEN(끝나지 않은 것) | ALL | 상태 값
     * @param approver 내가 승인할 것만이면 내 번호
     * @param dueBy 법정 기한이 이 날 이전인, 아직 나가지 않은 것
     */
    record PaymentFilter(String no, Long supplierId, String status, LocalDate from, LocalDate to, Long approver, LocalDate dueBy) {}

    String findAdminNm(@Param("adminUserId") long adminUserId);

    /** 선적으로 산 대금(FOB·CIF)의 선적 상품마다. findDeliveries와 같은 칸에 PAY_ON_SHIPMENT_YN */
    List<Map<String, Object>> findShipmentDeliveries(@Param("ids") Collection<Long> ledgerIds);

    default List<Map<String, Object>> deliveriesOf(Collection<Long> ledgerIds) {
        List<Map<String, Object>> all = new java.util.ArrayList<>(findDeliveries(ledgerIds));
        all.addAll(findShipmentDeliveries(ledgerIds));
        return all;
    }

    // 원장 행을 넣기 전에 외래 키가 볼 행을 입고 정정과 같은 순서로 잡는다: 발주, 입고 줄, 입고 예정
    Long shareOrderOfLedger(@Param("ledgerId") long ledgerId);

    Long shareReceiptLineOfLedger(@Param("ledgerId") long ledgerId);

    Long sharePlanOfLedger(@Param("ledgerId") long ledgerId);

    /** 통화마다 협력사에게 돌려받을 돈 (CURRENCY_CD, AMT). 0보다 작으면 돌려받을 것이 없다 */
    List<Map<String, Object>> findRefundable(@Param("supplierId") long supplierId);

    Long findRefundBasisId(@Param("supplierId") long supplierId, @Param("currencyCd") String currencyCd);

    Long findLedgerIdOfKey(@Param("key") String key);

    Long findReversalId(@Param("ledgerId") long ledgerId);

    String findBankEvidence(@Param("ledgerId") long ledgerId);

    int countCompanyAccount(@Param("code") String code);
}
