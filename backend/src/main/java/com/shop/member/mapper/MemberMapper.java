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

    int insertMember(MemberRow row);

    /** 가입 행의 생성 행위자를 본인 회원 ID로 채운다(공통 결정 8번, MY-1 A). 생성 컬럼을 고치는 것이라 감사 대상 인자가 아니다. */
    int fillCreatedByMemberSelf(@Param("memberId") long memberId);

    int insertDetail(MemberDetailRow row);

    /** 이메일 해시로 회원 ID를 찾는다. 키 교체 기간에는 버전마다 계산한 해시를 함께 넘긴다(C-25). */
    Long findIdByEmailHashes(@Param("hashes") List<byte[]> hashes);

    MemberRow findMember(long memberId);

    MemberDetailRow findDetail(long memberId);

    String findGradeCd(long gradeId);

    int touchActivity(MemberRow row);

    int updateLastLogin(MemberDetailRow row);
}
