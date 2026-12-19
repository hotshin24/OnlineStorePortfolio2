package com.shop.admin.query;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 감사 기록 조회 (구현 IM-522 A~IM-529 A). SQL은 mapper/admin/AdminAuditMapper.xml */
@Mapper
public interface AdminAuditMapper {

    long countAccess(@Param("f") AdminAuditService.AccessFilter f);

    List<Map<String, Object>> findAccess(@Param("f") AdminAuditService.AccessFilter f, @Param("size") int size, @Param("offset") long offset);

    List<Map<String, Object>> countAccessByType(@Param("f") AdminAuditService.AccessFilter f);

    Map<String, Object> findAccessDetail(@Param("id") long id);

    List<Map<String, Object>> findAccessSubjects(@Param("id") long id, @Param("size") int size, @Param("offset") long offset);

    Map<String, Object> reviewCounts(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("bulkCnt") int bulkCnt);

    List<Map<String, Object>> findPiiAccessForReview(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    List<Map<String, Object>> findLoginEvents(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** 감사 화면 관리자 고를 값 (구현 IM-733 A) */
    List<Map<String, Object>> findAuditAdmins();

    Map<String, Object> findLastReview(@Param("since") LocalDateTime since);

    /** 파기 결과 확인 (BT-31 A): 파기 작업마다 [from, to) 사이 시작한 실행 */
    java.util.List<Map<String, Object>> purgeRunSummary(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    Map<String, Object> findLastPurgeReview(@Param("since") LocalDateTime since);

    long countAction(@Param("f") AdminAuditService.ActionFilter f);

    List<Map<String, Object>> findAction(@Param("f") AdminAuditService.ActionFilter f, @Param("size") int size, @Param("offset") long offset);

    Map<String, Object> findActionDetail(@Param("id") long id);

    long countChange(@Param("f") AdminAuditService.ChangeFilter f);

    List<Map<String, Object>> findChange(@Param("f") AdminAuditService.ChangeFilter f, @Param("size") int size, @Param("offset") long offset);

    Map<String, Object> findChangeDetail(@Param("id") long id);

    Long findLoginAccountMember(@Param("id") long id);
}
