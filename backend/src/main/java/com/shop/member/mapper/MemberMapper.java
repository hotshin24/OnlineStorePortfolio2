package com.shop.member.mapper;

import com.shop.member.domain.MemberDetailRow;
import com.shop.member.domain.MemberRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface MemberMapper {

    Long findDefaultGradeId(@Param("today") LocalDate today);

    Long findIdByCiHash(byte[] ciHash);

    LocalDate findRejoinRestrictionEnd(@Param("ciHash") byte[] ciHash, @Param("today") LocalDate today);

    int insertMember(MemberRow row);

    /** 가입 행의 생성 행위자를 본인 회원 ID로 채운다(공통 결정 8번, MY-1 A). 생성 컬럼을 고치는 것이라 감사 대상 인자가 아니다. */
    int fillCreatedByMemberSelf(@Param("memberId") long memberId);

    int insertDetail(MemberDetailRow row);

    /** 가입 유입 경로 (구현 IM-214 A, 통계 ST-11 A의 가입 채널) */
    int insertJoinAttribution(com.shop.member.domain.JoinAttributionRow row);

    /** 이메일 해시로 회원 ID를 찾는다. 키 교체 기간에는 버전마다 계산한 해시를 함께 넘긴다(C-25). */
    Long findIdByEmailHashes(@Param("hashes") List<byte[]> hashes);

    MemberRow findMember(long memberId);

    MemberDetailRow findDetail(long memberId);

    String findGradeCd(long gradeId);

    int touchActivity(MemberRow row);

    int updateLastLogin(MemberDetailRow row);

    /** 주문 생성: 회원 행을 SELECT … FOR UPDATE로 잠그고 등급 기준 버전 행을 함께 읽는다 (주문 OC-268 A 잠금 순서 회원 → 주문 → 결제) */
    com.shop.member.domain.OrderMemberSnapshot lockForOrder(long memberId);

    /** 재고 행을 잡기 전 회원 행 공유 잠금, 회원 ID 순 (구현 IM-970 B·IM-971 A) */
    java.util.List<Long> lockSharedBeforeStock(@org.apache.ibatis.annotations.Param("memberIds") java.util.Collection<Long> memberIds);

    /** 등급 코드의 오늘 적용 버전 서열 (구매 가능 최소 등급 비교, 상품 PC-1 B) */
    Integer findGradeOrderSn(@Param("gradeCd") String gradeCd, @Param("today") LocalDate today);
}
