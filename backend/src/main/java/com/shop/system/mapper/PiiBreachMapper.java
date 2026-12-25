package com.shop.system.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** 개인정보 유출 대응 기록 (시스템 SY-44 A, 구현 IM-898 A·IM-899 A). 사고 테이블 없이 관리자 작업 로그 PII_BREACH_RESPONSE를 사고 번호로 읽는다 */
@Mapper
public interface PiiBreachMapper {

    /** 같은 인지 일자의 사고 번호 중 가장 큰 순번 (없으면 0) */
    int maxSeqOfDay(@Param("prefix") String prefix);

    /** 한 사고의 단계 기록, 오래된 순 */
    List<Map<String, Object>> stepsOf(@Param("incidentNo") String incidentNo);

    /** 사고마다 처음 기록(인지)과 마지막 단계, 최근 인지 순 */
    List<Map<String, Object>> incidents(@Param("limit") int limit);

    /** 다운로드 접속 기록의 대상 회원 ID (정보주체 MEMBER) */
    List<Long> downloadSubjects(@Param("accessLogId") long accessLogId);

    /** 회원번호 → 회원 ID (없는 번호는 빠진다) */
    List<Map<String, Object>> memberIds(@Param("memberNos") Collection<String> memberNos);

    /** 탈퇴해 연락처가 지워진 회원 수 (통지할 수 없어 홈페이지 게시가 필요, 시행령 39조 3항·39조의3 4항) */
    int unreachableMembers(@Param("memberIds") Collection<Long> memberIds);

    /** 관리자 이름 (없으면 null) */
    String adminName(@Param("adminUserId") long adminUserId);

    /**
     * 통지 결과 건수: 발송 키마다 마지막 시도의 상태로 delivered(도달, 이메일은 접수로 끝남)·waiting(대기·발송 중·결과 기다림)·failed(실패·보내지 않음·취소).
     * @param prefix 발송 키 앞부분 (회원 ID 앞까지)
     */
    Map<String, Object> noticeResults(@Param("prefix") String prefix);
}
