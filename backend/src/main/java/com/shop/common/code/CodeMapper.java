package com.shop.common.code;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface CodeMapper {

    CodeRows.Stamp stamp();

    List<CodeRows.Group> findGroups();

    List<CodeRows.Value> findValues();

    List<CodeRows.Column> findColumns();

    CodeRows.Group findGroup(@Param("groupCd") String groupCd);

    CodeRows.Group lockGroup(@Param("groupCd") String groupCd);

    List<CodeRows.Value> findGroupValues(@Param("groupCd") String groupCd);

    CodeRows.Value findValue(@Param("codeId") long codeId);

    List<CodeRows.Column> findGroupColumns(@Param("groupCd") String groupCd);

    int updateGroup(CodeRows.Group g);

    int insertValue(CodeRows.Value v);

    int updateValue(CodeRows.Value v);

    /** 매일 검증: 업무 컬럼 값이 그룹에 없는 행 수. 테이블·컬럼 이름은 information_schema와 맞춰 본 것만 넘긴다 */
    long countUnknown(@Param("table") String table, @Param("column") String column, @Param("groupCd") String groupCd);

    List<String> findUnknown(@Param("table") String table, @Param("column") String column, @Param("groupCd") String groupCd, @Param("max") int max);

    /** 실제 있는 (테이블.컬럼) */
    List<String> findExistingColumns();

    /** 값 목록 CHECK 식: 테이블 이름과 식 */
    List<java.util.Map<String, Object>> findCheckClauses();
}
