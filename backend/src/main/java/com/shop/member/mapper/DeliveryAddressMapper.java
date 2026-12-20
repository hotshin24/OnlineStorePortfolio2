package com.shop.member.mapper;

import com.shop.common.persistence.IdRow;
import com.shop.member.domain.DeliveryAddressRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 회원 배송지 주소록 (C-47, C-57~C-64, C-311 A, 구현 IM-955 A~IM-957 A).
 * 쓰기는 모두 회원 상세 행을 먼저 잠근다(lockDetail): 개수 한도와 기본 배송지 바꾸기가 같은 회원 안에서 줄을 선다.
 */
@Mapper
public interface DeliveryAddressMapper {

    /** 회원 상세 행 잠금. 기본 배송지 ID를 돌려주고, 상세 행이 없으면(탈퇴 확정) null 대신 -1 */
    Long lockDetail(@Param("memberId") long memberId);

    Long findDefaultId(@Param("memberId") long memberId);

    /** 기본 배송지 먼저, 그다음 최근 사용 순, 쓴 적 없으면 최근 등록 순 (C-57 A) */
    List<DeliveryAddressRow> findByMember(@Param("memberId") long memberId);

    DeliveryAddressRow findOne(@Param("memberId") long memberId, @Param("id") long id);

    int countByMember(@Param("memberId") long memberId);

    void insert(DeliveryAddressRow row);

    int update(DeliveryAddressRow row);

    int delete(@Param("memberId") long memberId, @Param("id") long id);

    /** 기본 배송지를 지울 때 새 기본: 남은 것 중 최근 사용이 가장 늦은 것, 사용 기록이 없으면 최근 등록 (C-58 A) */
    Long findNextDefault(@Param("memberId") long memberId, @Param("exceptId") long exceptId);

    int setDefault(@Param("w") IdRow w, @Param("memberId") long memberId, @Param("id") Long id);

    /** 이 배송지로 주문했을 때 최근 사용 일시 (C-57 A). 다른 회원 행이면 0행 */
    int touch(@Param("w") IdRow w, @Param("memberId") long memberId, @Param("id") long id, @Param("at") java.time.LocalDateTime at);

    /** 탈퇴 확정: 상세 행을 지운 뒤 배송지를 모두 지운다 (28-4, C-189 B) */
    int deleteAll(@Param("memberId") long memberId);
}
