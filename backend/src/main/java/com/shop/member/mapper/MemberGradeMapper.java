package com.shop.member.mapper;

import com.shop.member.domain.MemberGradeRows.Change;
import com.shop.member.domain.MemberGradeRows.Current;
import com.shop.member.domain.MemberGradeRows.Grade;
import com.shop.member.domain.MemberGradeRows.Hist;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface MemberGradeMapper {

    /** 회원 행 잠금: 주문 생성의 첫 잠금과 같은 행이라 지정과 주문이 줄을 선다 (주문 OC-268 A) */
    Current lockByNo(@Param("memberNo") String memberNo);

    Current lockById(@Param("memberId") long memberId);

    /** 오늘 적용 중이고 사용 중인 등급 버전, 낮은 서열부터 */
    List<Grade> findActiveGrades(@Param("today") LocalDate today);

    /** 이력에서 수동 지정 전 등급: 수동 지정이 아닌 마지막 행의 새 등급, 없으면 첫 수동 지정 행의 이전 등급. 둘 다 없으면 null */
    Long findBaseGradeId(@Param("memberId") long memberId);

    /** 그 버전과 같은 등급 코드의 오늘 버전. 없으면 null */
    Grade findCurrentVersion(@Param("gradeId") long gradeId, @Param("today") LocalDate today);

    Grade findGrade(@Param("gradeId") long gradeId);

    int updateGrade(Change c);

    int insertHist(Hist h);

    int deleteHists(@Param("memberId") long memberId);

    List<Long> findExpired(@Param("today") LocalDate today, @Param("afterId") long afterId, @Param("limit") int limit);

    /** 관리자 12 (IM-680 C): 잠그지 않는 지금 등급 상태 */
    Current findByNo(@Param("memberNo") String memberNo);

    /** 수동 등급 회원 (탈퇴 확정 제외), 만료일 이른 순, 최대 500 */
    List<Current> findManual();
}
