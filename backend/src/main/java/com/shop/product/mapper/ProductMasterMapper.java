package com.shop.product.mapper;

import com.shop.common.persistence.Audited;
import com.shop.product.domain.MasterInsertRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 상품 마스터 4개(브랜드·시즌·관리 분류·컬러) 관리자 API (상품 PC-353 A·PC-354 A, 구현 IM-481 A~IM-489 A).
 * 테이블·컬럼 이름(${})은 서비스의 허용 목록 상수에서만 넘긴다.
 */
@Mapper
public interface ProductMasterMapper {

    Map<String, Object> findRow(@Param("table") String table, @Param("idCol") String idCol, @Param("id") long id);

    Map<String, Object> lockRow(@Param("table") String table, @Param("idCol") String idCol, @Param("id") long id);

    /** 상위 행을 공유 잠금으로 읽는다 (라인·하위 분류 재개, IM-485 A) */
    Map<String, Object> shareRow(@Param("table") String table, @Param("idCol") String idCol, @Param("id") long id);

    int insertRow(MasterInsertRow row);

    int updateRow(@Param("table") String table, @Param("idCol") String idCol, @Param("id") long id,
                  @Param("sets") Map<String, Object> sets, @Param("row") Audited row);

    int deleteRow(@Param("table") String table, @Param("idCol") String idCol, @Param("id") long id);

    int insertReserved(@Param("typeCd") String typeCd, @Param("val") String val, @Param("table") String table, @Param("rowId") long rowId,
                       @Param("reasonCd") String reasonCd, @Param("sourceCreatedAt") LocalDateTime sourceCreatedAt, @Param("row") Audited row);

    int countReserved(@Param("typeCd") String typeCd, @Param("val") String val);

    // ---------------------------------------------------------------- 목록

    List<Map<String, Object>> brands(@Param("useYn") String useYn);

    List<Map<String, Object>> lines(@Param("parentId") long parentId);

    List<Map<String, Object>> seasons(@Param("statusCd") String statusCd);

    List<Map<String, Object>> categories(@Param("reviewDueBy") LocalDate reviewDueBy);

    List<Map<String, Object>> colors(@Param("useYn") String useYn, @Param("familyCd") String familyCd, @Param("q") String q);

    /** 겹침 검사용: 지우지 않은 모든 컬러의 ID·코드·이름·별칭 (IM-487 A) */
    List<Map<String, Object>> colorNames();

    // ---------------------------------------------------------------- 검사

    /** 브랜드 전체 담당 범위 (PC-353 A: 새 브랜드는 전체 범위만) */
    int countAllBrandScope(@Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now);

    /** 고객에게 공개된 적 있는 그 브랜드 스타일 (고시 표시 버전을 바꿀 대상, PC-199 A) */
    List<Long> publishedStyleIds(@Param("brandId") long brandId);

    /** 사용 중인 라인 수 (잠금 읽기, IM-485 A) */
    int countActiveLines(@Param("parentId") long parentId);

    /** 사용 중인 바로 아래 분류 수 (잠금 읽기) */
    int countActiveChildren(@Param("pathKey") String pathKey);

    Long findCategoryIdByPath(@Param("pathKey") String pathKey);

    /** 그 브랜드(라인) 스타일 중 고객에게 공개된 것 (IM-484 A) */
    int countPublishedStyles(@Param("brandId") long brandId);

    /** 시즌을 가리키는 스타일 중 출시 전 취소가 아닌 것 (기획 취소 조건, PC-240 A) */
    int countLiveSeasonStyles(@Param("seasonId") long seasonId);

    // ---------------------------------------------------------------- 관리자 10 고를 값·이름 (IM-641 A, IM-643 A)

    List<Map<String, Object>> codeColumns();

    List<Map<String, Object>> adminCandidates(@Param("now") LocalDateTime now);

    List<Long> scopeBrandIds(@Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now);

    List<Map<String, Object>> adminNames(@Param("ids") java.util.Collection<Long> ids);

    Map<String, Object> rowCodeName(@Param("table") String table, @Param("idCol") String idCol, @Param("codeCol") String codeCol,
                                    @Param("nameCol") String nameCol, @Param("id") long id);
}
