package com.shop.sourcing.mapper;

import com.shop.common.persistence.IdRow;
import com.shop.sourcing.domain.PurchaseOrderDocumentRow;
import com.shop.sourcing.domain.SupplierRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 협력사와 발주의 조회와 조건부 저장 (4차 핵심) */
@Mapper
public interface SourcingMapper {

    // 협력사
    /** 발주 작성과 확정이 거래 종료와 엇갈리지 않게 (WC-437 A) */
    SupplierRow shareSupplier(@Param("id") long id);

    boolean existsSupplier(@Param("id") long id);

    Map<String, Object> findVendor(@Param("id") long id);

    List<Map<String, Object>> findSuppliers(@Param("f") SupplierFilter f, @Param("limit") int limit, @Param("offset") long offset);

    long countSuppliers(@Param("f") SupplierFilter f);

    Map<String, Object> findSupplier(@Param("id") long id);

    Map<String, Object> findSupplierContact(@Param("id") long id);

    List<Map<String, Object>> findVendorCandidates();

    /** 거래를 끝내기 전에 남은 것 (WC-437 A): 종류, 번호 */
    List<Map<String, Object>> findOpenWork(@Param("vendorId") long vendorId);

    List<Map<String, Object>> findStatusHist(@Param("table") String table, @Param("id") long id);

    record SupplierFilter(String q, String tradeStatus, String grade) {}

    // 발주
    String maxOrderNo(@Param("prefix") String prefix);

    Long findOrderId(@Param("orderNo") String orderNo);

    /** 품번의 브랜드. 지운 스타일이면 null */
    Map<String, Object> findStyle(@Param("styleNo") String styleNo, @Param("styleId") Long styleId);

    List<Map<String, Object>> findStyleSkus(@Param("styleId") long styleId);

    boolean usableWarehouse(@Param("id") long id);

    int deleteLines(@Param("orderId") long orderId);

    List<Long> findLineIds(@Param("orderId") long orderId);

    String findDocumentPath(@Param("orderId") long orderId, @Param("ver") int ver);

    Long findDocumentId(@Param("orderId") long orderId, @Param("ver") int ver);

    Long findChangeDocumentId(@Param("changeId") long changeId);

    Long findIssuedDocumentId(@Param("orderId") long orderId);

    int maxDocumentVer(@Param("orderId") long orderId);

    int maxChangeSn(@Param("orderId") long orderId);

    int supersedeDocument(@Param("id") long id, @Param("audit") IdRow audit);

    int signDocument(PurchaseOrderDocumentRow row);

    /** 이 발주에 끝나지 않은 입고 작업이나 정하지 않은 처리 대기 물건이 있는가 */
    int countOpenReceipts(@Param("orderId") long orderId);

    List<Map<String, Object>> findOrders(@Param("f") OrderFilter f, @Param("limit") int limit, @Param("offset") long offset);

    /** 이 발주 줄에서 배에 실은 수량 (대체 납품 제외) */
    int sumShipped(@Param("lineId") long lineId);

    long countOrders(@Param("f") OrderFilter f);

    Map<String, Object> findOrder(@Param("orderId") long orderId);

    List<Map<String, Object>> findLines(@Param("orderId") long orderId);

    List<Map<String, Object>> findDocuments(@Param("orderId") long orderId);

    List<Map<String, Object>> findChanges(@Param("f") ChangeFilter f);

    List<Map<String, Object>> findReceipts(@Param("orderId") long orderId);

    /** brands: 담당 브랜드(전체면 null). approver: 이 사람이 결재할 수 있는 것만 */
    record OrderFilter(String orderNo, String styleNo, Long supplierId, String status, LocalDate dueFrom, LocalDate dueTo, Long approver,
                       boolean overdue, boolean unissued, List<Long> brands, LocalDate today) {}

    record ChangeFilter(Long orderId, Long approver, String view, List<Long> brands) {}

    Map<String, Object> findChangeRef(@Param("changeId") long changeId);

}
