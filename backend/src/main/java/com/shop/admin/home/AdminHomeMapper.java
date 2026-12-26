package com.shop.admin.home;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 관리자 홈 숫자 (관리자 29, 구현 IM-938~IM-942). 이름·연락처는 읽지 않는다 */
@Mapper
public interface AdminHomeMapper {

    /** 공급 기한이 오늘보다 앞인 미출고 상품 수. 공급 기한 목록의 overdueCnt와 같다. */
    long countSupplyOverdue(@Param("today") LocalDate today);

    /** 환불 기한이 이날 이하인 끝나지 않은 환불 요청 수 (환불 요청 목록 dueBy 조건과 같음) */
    long countRefundsDue(@Param("dueBy") LocalDate dueBy);

    /** 날짜별 주문 처리 건수: 결제 완료 주문(테스트 계정 제외), 창고 출발 출고, 배송 완료 주문 상품, 구매 확정 주문 상품 */
    List<Map<String, Object>> orderFlow(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** 최근 최종 실패 알림 (마지막 시도가 실패, 관리자 알림 포함). 회원·주문 번호는 고르지 않는다 */
    List<Map<String, Object>> recentFailedSends(@Param("from") LocalDateTime from, @Param("limit") int limit);

    long countFailedSends(@Param("from") LocalDateTime from);

    /** 지금 효력 있는 역할 이름 (홈 "내 정보") */
    String roleNames(@Param("adminUserId") long adminUserId);
}
