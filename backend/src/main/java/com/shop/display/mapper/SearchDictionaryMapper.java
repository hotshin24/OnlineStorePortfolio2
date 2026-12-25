package com.shop.display.mapper;

import com.shop.display.domain.DictionaryRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface SearchDictionaryMapper {

    DictionaryRow find(@Param("id") long id);
    DictionaryRow lock(@Param("id") long id);
    /** 이 행을 바로 대신한 행 가운데 쓰는 중이거나 승인을 기다리는 것 */
    List<DictionaryRow> findSameWord(@Param("type") String type, @Param("normalized") String normalized);
    List<DictionaryRow> search(@Param("type") String type, @Param("use") String use, @Param("status") String status, @Param("keyword") String keyword, @Param("offset") int offset, @Param("limit") int limit);
    int countSearch(@Param("type") String type, @Param("use") String use, @Param("status") String status, @Param("keyword") String keyword);
    /** 쓰는 중인 금칙어. use는 REVIEW, QNA, INQUIRY, SEARCH */
    List<DictionaryRow> findActiveBlocked(@Param("use") String use);
    int insert(DictionaryRow r);
    /** 앞 상태와 행 버전이 화면에서 본 것과 같을 때만. 0이면 다른 관리자가 먼저 바꾼 것 */
    int changeStatus(@Param("r") DictionaryRow r, @Param("from") String from);
    /** 견줘 볼 최근 글. 글마다 종류와 본문만 (쓴 사람은 읽지 않는다) */
    List<Map<String, Object>> findRecentReviewTexts(@Param("limit") int limit);
    List<Map<String, Object>> findRecentQnaTexts(@Param("limit") int limit);
}
