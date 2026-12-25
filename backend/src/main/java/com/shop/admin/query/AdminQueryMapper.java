package com.shop.admin.query;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 관리자 주문·회원·출고 조회 (구현 IM-319 A). 응답 행은 컬럼 이름 그대로의 맵이고, 암호문·해시·IP 칸은 고르지 않는다.
 * 가린 값은 서비스가 만든다(IM-316 A). 원문은 가림 해제 조회(find*Pii)로만 읽는다.
 */
@Mapper
public interface AdminQueryMapper {

    // 주문
    long countOrders(@Param("f") Filter f);

    List<Map<String, Object>> findOrders(@Param("f") Filter f, @Param("offset") int offset, @Param("size") int size);

    Map<String, Object> findOrder(String orderNo);

    List<Map<String, Object>> findOrderItems(long orderId);

    List<Map<String, Object>> findOrderPayments(long orderId);

    List<Map<String, Object>> findOrderRefunds(long orderId);

    List<Map<String, Object>> findOrderShipmentRequests(long orderId);

    List<Map<String, Object>> findOrderShipments(long orderId);

    List<Map<String, Object>> findOrderWaybills(long orderId);

    List<Map<String, Object>> findOrderItemHists(long orderId);

    Map<String, Object> findOrderPii(long orderId);

    // 회원
    long countMembers(@Param("f") Filter f);

    List<Map<String, Object>> findMembers(@Param("f") Filter f, @Param("offset") int offset, @Param("size") int size);

    Map<String, Object> findMember(String memberNo);

    List<Map<String, Object>> findMemberGradeHists(@Param("memberId") long memberId, @Param("limit") int limit);
    List<Map<String, Object>> findMemberConsents(long memberId);

    long countActiveDevices(@Param("memberId") long memberId, @Param("now") LocalDateTime now);

    List<Map<String, Object>> findMemberRecentOrders(@Param("memberId") long memberId, @Param("limit") int limit);

    Map<String, Object> findMemberPii(long memberId);

    // 출고 (출고 요청 단위)
    long countShipments(@Param("f") Filter f);

    /** 엑셀용: 출고 요청 1건 = 1줄 (이름·회원 번호 없음, IM-651 A·IM-652 A) */
    List<Map<String, Object>> findShipmentExports(@Param("f") Filter f, @Param("limit") int limit);

    List<Map<String, Object>> findShipments(@Param("f") Filter f, @Param("offset") int offset, @Param("size") int size);

    Map<String, Object> findShipmentRequest(long shipmentRequestId);

    /** 발송 키가 이 글자로 시작하는 요청 수 (대체 발송은 빼고) */
    int countSendRequests(@Param("prefix") String prefix);

    List<Map<String, Object>> findShipmentRequestItems(long shipmentRequestId);

    List<Map<String, Object>> findRequestShipments(long shipmentRequestId);

    List<Map<String, Object>> findRequestWaybills(long shipmentRequestId);

    List<Map<String, Object>> findRequestWaybillItems(long shipmentRequestId);

    List<Map<String, Object>> findRequestStatusHists(long shipmentRequestId);

    List<Map<String, Object>> findRequestShipmentPii(long shipmentRequestId);

    /**
     * 목록 검색 조건 (IM-317 A). 해시 조건은 정규화 뒤 HMAC의 모든 키 버전(키 교체 기간). from·to는 [from, to).
     * 한 건을 가리키는 조건(번호·해시)이 있으면 서비스가 기간을 비운다.
     */
    class Filter {
        public LocalDateTime from;
        public LocalDateTime to;
        public String status;
        public String orderNo;
        public String memberNo;
        public List<byte[]> recipientPhoneHashes;
        public List<byte[]> ordererPhoneHashes;
        public List<byte[]> emailHashes;
        public List<byte[]> phoneHashes;
        public String shipmentNo;
        public String trackingNo;
        public Long warehouseId;
        /** 담당 창고 범위 (전체 담당이면 null) */
        public List<Long> warehouseIds;
        /** 주문 목록 추가 조건 (구현 IM-555 A): 보류 중만, 출고 전 상품의 공급 조치 기한이 이 날짜 이하, 비회원만, 판매 채널 */
        public boolean holdOnly;
        /** 재판매 의심으로 보류한 적이 있는 주문만 (IM-853) */
        public boolean resaleOnly;
        /** 결제 완료 일시 기간 (구현 IM-937 B, 통계 결제 완료 주문 수와 같은 기준). 테스트 계정 제외는 회원 목록과 같은 excludeTest 칸 */
        public LocalDateTime paidFrom;
        public LocalDateTime paidTo;
        public java.time.LocalDate supplyDueTo;
        public boolean guestOnly;
        public String salesChannel;
        /** 출고 목록 추가 조건 (관리자 04, IM-578 A): 원인·서비스 유형·보류 중·미출고만·기한 초과(오늘 전)·기한 임박(오늘~이날)·결품 있음, 기한 순 정렬 */
        public String reason;
        public String serviceType;
        public boolean openOnly;
        public java.time.LocalDate overdueBefore;
        public java.time.LocalDate dueSoonFrom;
        public java.time.LocalDate dueSoonTo;
        /** 배송 완료 박스에서 못 받은 것으로 확정했고 아직 재발송도 환불도 하지 않은 수량이 있는 요청 (IM-982) */
        public boolean missingOpen;
        public boolean shortageOnly;
        /** 당일 출고 마감 지난 미지시 (IM-964 B): 오늘 출고 대상의 결제 완료 일시 범위 [from, to). 아직 마감 전이면 빈 범위 */
        public LocalDateTime cutoffPaidFrom;
        public LocalDateTime cutoffPaidTo;
        /** 출고 정체 (IM-800 A): 취소 요청·출발 대기가 이 시각보다 앞 */
        public java.time.LocalDateTime cancelRequestedBefore;
        public java.time.LocalDateTime awaitingBefore;
        public boolean sortDue;
        /** 회원 목록 추가 조건 (관리자 12, IM-678 A): 이름 부분 검색, 등급 코드, 테스트 계정 빼기 */
        public String memberNamePart;
        public String gradeCd;
        public boolean excludeTest;
    }

    /** 지금 보류 중인 주문의 사유별 건수: HOLD_REASON_CD, HOLD_CNT */
    java.util.List<java.util.Map<String, Object>> countHoldsByReason();
}
