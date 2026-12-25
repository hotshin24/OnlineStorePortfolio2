package com.shop.member.productalert;

import com.shop.common.persistence.Audited;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 상품 알림 신청 (재입고, 발매. 회원 C-402 A, V99) */
@Mapper
public interface ProductAlertMapper {

    class Row extends Audited {
        public Long productNotificationRequestId;
        public long memberId;
        public String notificationRequestTypeCd;
        public long styleColorId;
        public Long skuId;
        public LocalDateTime requestedAt;
        public String requestSourceCd;
        public String requestStatusCd;
        public LocalDateTime statusChangedAt;
        public Long sourceStockLedgerId;
        public Long notificationSendId;
        public LocalDateTime notificationSentAt;
        public LocalDateTime deleteDueAt;
    }

    Row find(@Param("id") long id);

    Row findByTarget(@Param("memberId") long memberId, @Param("type") String type, @Param("styleColorId") long styleColorId, @Param("skuId") Long skuId);

    /** 아직 끝나지 않은 재입고 신청 수. 회원 행을 배타로 잠근 뒤 센다 */
    int countOpenRestock(@Param("memberId") long memberId);

    void insert(Row row);

    /** 다시 신청: 보냈거나 실패한 행을 대기로. 발송 번호와 원장 번호와 보낸 때를 비운다 */
    int reopen(Row row);

    int updateSource(Row row);

    int delete(@Param("id") long id, @Param("memberId") long memberId);

    List<Row> page(@Param("memberId") long memberId, @Param("at") LocalDateTime at, @Param("id") Long id, @Param("limit") int limit);

    int count(@Param("memberId") long memberId);

    List<Row> waiting(@Param("memberId") long memberId);

    // ---- 보내기

    /** 기다리는 재입고 신청이 있는 사이즈 */
    List<Long> findWaitingSkus(@Param("after") long after, @Param("limit") int limit);

    LocalDateTime firstWaitingAt(@Param("skuId") long skuId);

    /** 입고 전에 신청한 것부터 신청한 순서로 */
    List<Long> findWaitingBySku(@Param("skuId") long skuId, @Param("before") LocalDateTime before, @Param("limit") int limit);

    int countByLedger(@Param("ledgerId") long ledgerId);

    List<Long> findWaitingLaunchColors(@Param("after") long after, @Param("limit") int limit);

    List<Long> findWaitingByColor(@Param("styleColorId") long styleColorId, @Param("after") long after, @Param("limit") int limit);

    /** 읽은 뒤 바뀌지 않은 대기 행만 잠근다. 다른 작업이 잡았으면 건너뛰고 null */
    int resumeRestock(@Param("memberId") long memberId, @Param("now") LocalDateTime now, @Param("w") com.shop.common.persistence.Audited w);
    int resumeLaunch(@Param("memberId") long memberId, @Param("now") LocalDateTime now, @Param("w") com.shop.common.persistence.Audited w);
    Long lockWaiting(@Param("id") long id, @Param("requestedAt") LocalDateTime requestedAt);

    int markSendRequested(Row row);

    /** 발송 번호가 같은 행만. 늦게 온 옛 결과는 0행 */
    int markSent(Row row);

    /** 보내기 직전에 멈춘 신청을 대기로 되돌린다 */
    int backToWaiting(Row row);

    /** 발송 행이 모두 실패로 끝난 신청 */
    List<Row> findFailedSends(@Param("limit") int limit);

    int markFailed(Row row);

    // ---- 지우기

    /** 판매 시작일이 새로 정해지거나 바뀐 발매 신청의 삭제 예정 일시 = 판매 시작 + days */
    int refreshLaunchDue(@Param("days") int days, @Param("w") Audited w);

    int deleteDue(@Param("now") LocalDateTime now, @Param("limit") int limit);

    /** 단종한 상품의 신청. 셋 다 null이면 모든 상품 */
    int deleteDiscontinued(@Param("styleId") Long styleId, @Param("styleColorId") Long styleColorId, @Param("skuId") Long skuId);

    int deleteDiscontinuedWishes(@Param("styleId") Long styleId, @Param("styleColorId") Long styleColorId);

    int deleteOfMember(@Param("memberId") long memberId);

    int deleteWishesOfMember(@Param("memberId") long memberId);

    /** 탈퇴 확정 트랜잭션에서 */
    default void forget(long memberId) {
        deleteOfMember(memberId);
        deleteWishesOfMember(memberId);
    }
}
