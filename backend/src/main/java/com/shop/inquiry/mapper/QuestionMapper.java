package com.shop.inquiry.mapper;

import com.shop.inquiry.domain.QuestionRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface QuestionMapper {
    int countSince(@Param("memberId") long memberId, @Param("from") LocalDateTime from);
    Long lockMember(@Param("memberId") long memberId);
    Long findSku(@Param("styleId") long styleId, @Param("skuNo") String skuNo);
    boolean purchased(@Param("memberId") long memberId, @Param("styleId") long styleId);
    int insert(QuestionRow r);
    QuestionRow find(@Param("productQnaId") long productQnaId);
    QuestionRow lock(@Param("productQnaId") long productQnaId);
    int save(QuestionRow r);

    /** 비밀글은 본문과 답변을 SQL에서부터 읽지 않는다 */
    List<Map<String, Object>> findPublic(@Param("styleId") long styleId, @Param("type") String type, @Param("before") Long before, @Param("limit") int limit);
    int countPublic(@Param("styleId") long styleId, @Param("type") String type);
    List<Map<String, Object>> findMine(@Param("memberId") long memberId, @Param("before") Long before, @Param("limit") int limit);
    List<Map<String, Object>> search(@Param("state") String state, @Param("type") String type, @Param("styleNo") String styleNo, @Param("offset") int offset, @Param("limit") int limit);
    int countSearch(@Param("state") String state, @Param("type") String type, @Param("styleNo") String styleNo);
    Map<String, Object> findAdminView(@Param("productQnaId") long productQnaId);

    List<Long> findIdsOfMember(@Param("memberId") long memberId);
    int archive(QuestionRow r);
    int maskActor(@Param("productQnaId") long productQnaId, @Param("memberId") long memberId);
    List<Long> findPurgeTargets(@Param("today") LocalDate today, @Param("after") long after, @Param("limit") int limit);
    int delete(@Param("productQnaId") long productQnaId);
}
