package com.shop.payment.point;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 적립금 원장. 회원 행을 배타로 잠근 뒤에만 읽고 쓴다 (12-5 C) */
@Mapper
public interface PointLedgerMapper {

    /** 이 회원의 적립금 처리를 줄 세운다. 다른 줄은 잡지 않는다 */
    Long lockMember(@Param("memberId") long memberId);

    PointLedgerRow findByKey(@Param("key") String key);

    PointLedgerRow find(@Param("id") long id);

    int insert(PointLedgerRow row);

    /** 상태, 기한, 남은 금액, 확정·취소 일시, 차감 내역의 복원 금액만 고친다. 금액과 원인은 고치지 않는다 */
    int update(PointLedgerRow row);

    /** 지금 쓸 수 있는 적립 건. 유효기한이 이른 것부터 */
    List<PointLedgerRow> findSpendable(@Param("memberId") long memberId, @Param("today") LocalDate today);

    /** 기한이 지났는데 남은 금액이 있는 적립 건. 번호 순 */
    List<PointLedgerRow> findExpired(@Param("memberId") long memberId, @Param("today") LocalDate today);

    /** 확정도 취소도 되지 않은 행: 예정 적립과 결제를 기다리는 사용 */
    List<PointLedgerRow> findScheduled(@Param("memberId") long memberId);

    /** 계정 병합에서 예정 적립의 회원만 바꾼다 */
    int changeMember(PointLedgerRow row);

    /** 소멸시킬 것이 있는 회원 */
    List<Long> findMembersToExpire(@Param("today") LocalDate today, @Param("afterMemberId") long afterMemberId, @Param("limit") int limit);

    /** 곧 사라질 적립금이 있는 정상 회원과 날짜 */
    record Expiring(Long memberId, LocalDate expiresDt) {}

    List<Expiring> findExpiring(@Param("from") LocalDate from, @Param("until") LocalDate until, @Param("afterMemberId") long afterMemberId, @Param("limit") int limit);

    /** 그날까지만 쓸 수 있는 남은 금액. 회원이 정상이 아니면 0 */
    long sumExpiringOn(@Param("memberId") long memberId, @Param("expiresDt") LocalDate expiresDt);

    long sumSpendable(@Param("memberId") long memberId, @Param("today") LocalDate today);

    /** 그 적립에서 이미 거둔 금액 (양수). exceptKey의 행은 뺀다 */
    /** 이 적립과 여기서 나온 건(기한을 늘려 다시 준 것, 계정 합치기로 옮긴 것)에서 쓰지 못하고 사라진 금액. 소멸 작업이 아직 돌지 않았어도 기한이 지났으면 센다 */
    long sumLapsed(@Param("accrualId") long accrualId, @Param("today") LocalDate today);

    /** 이 적립에서 이미 거둔 금액. beforeId보다 먼저 적은 행만 */
    long sumClawedBack(@Param("accrualId") long accrualId, @Param("beforeId") long beforeId);

    /** 그 주문의 사용을 되돌리며 새 적립 행으로 준 금액. 적립 건마다 */
    long sumReissued(@Param("orderId") long orderId, @Param("accrualId") long accrualId);

    List<PointLedgerRow> findReissuedOfRefund(@Param("refundRequestId") long refundRequestId);

    /** 손해 배상이라는 사유(V215)가 생기기 전에 준 건인지. 언제 생겼는지 모르면 참 */
    boolean givenBeforeDamageReason(@Param("id") long id);

    /** 최근에 승인 없이 관리자가 준 금액. 합쳐진 옛 계정의 것도 넣는다 */
    long sumGrantedWithoutApproval(@Param("memberId") long memberId, @Param("since") LocalDateTime since);

    /** 고객에게 보일 한 줄. 차감 내역, 관리자, 지급·조정 사유는 읽지 않는다. expiresDt는 적립 건에만 있다 */
    record HistoryLine(Long pointLedgerId, String transactionTypeCd, String accrualReasonCd, String statusCd, Long amt, String description, String orderNo, java.time.LocalDate expiresDt, java.time.LocalDateTime createdAt) {}

    /** @param group EARNED | USED | EXPIRED, null이면 모두 */
    List<HistoryLine> findHistory(@Param("memberId") long memberId, @Param("group") String group, @Param("before") Long before, @Param("limit") int limit);

    /** 고객의 예정 적립 합계와, until까지 끝나는 쓸 수 있는 금액과 가장 이른 날 */
    record Upcoming(Long scheduledAmt, Long expiringAmt, java.time.LocalDate firstExpiresDt) {}

    Upcoming findUpcoming(@Param("memberId") long memberId, @Param("today") java.time.LocalDate today, @Param("until") java.time.LocalDate until);
}
