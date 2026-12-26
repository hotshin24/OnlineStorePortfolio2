package com.shop.product.mapper;

import com.shop.product.domain.StyleAdminRows;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 관리자 스타일 등록·검수 (구현 IM-177 A~IM-188 A) */
@Mapper
public interface StyleAdminMapper {

    // ---------------------------------------------------------------- 품번 발급 (IM-181 A)

    Map<String, Object> lockSeason(@Param("seasonId") long seasonId);

    Map<String, Object> shareBrand(@Param("brandId") long brandId);

    /** 소분류 행과 그 중분류의 품번 약어 */
    Map<String, Object> findCategory(@Param("categoryId") long categoryId);

    Integer maxSerial(@Param("prefix") String prefix, @Param("len") int len);

    int insertStyle(StyleAdminRows.Style s);

    int insertContent(StyleAdminRows.Child c);

    int insertSaleDetail(StyleAdminRows.Child c);

    // ---------------------------------------------------------------- 조회

    /** 관리자 목록 (관리자 07, IM-595 A) */
    long countStyles(@Param("f") StyleAdminRows.ListFilter f);

    List<Map<String, Object>> listStyles(@Param("f") StyleAdminRows.ListFilter f, @Param("offset") int offset, @Param("size") int size);

    /** 고를 값 (관리자 07, IM-596 A) */
    List<Map<String, Object>> findBrandOptions(@Param("adminUserId") long adminUserId, @Param("now") java.time.LocalDateTime now);

    List<Map<String, Object>> findSeasonOptions();

    List<Map<String, Object>> findCategoryOptions();

    List<Map<String, Object>> findColorOptions();

    List<Map<String, Object>> findMdOptions(@Param("now") java.time.LocalDateTime now);

    List<Map<String, Object>> findCodeColumns();

    /** 상세의 이름 (관리자 07, IM-598 A) */
    Map<String, Object> findStyleNames(@Param("styleId") long styleId);

    Map<String, Object> findStyle(@Param("styleId") long styleId);

    Map<String, Object> findContent(@Param("styleId") long styleId);

    Map<String, Object> findSaleDetail(@Param("styleId") long styleId);

    List<Map<String, Object>> findColors(@Param("styleId") long styleId);

    List<Map<String, Object>> findSkus(@Param("styleId") long styleId);

    List<Map<String, Object>> findHistory(@Param("styleId") long styleId);

    Long findBrandOfStyle(@Param("styleId") long styleId);

    Long findStyleOfColor(@Param("styleColorId") long styleColorId);

    Long findStyleOfSku(@Param("skuId") long skuId);

    /** 잠금 뒤 다시 읽는 상태 (잠금은 DisplayPublisher.lock 또는 lockStyleOnly) */
    StyleAdminRows.State findState(@Param("styleId") long styleId);

    Long lockStyleOnly(@Param("styleId") long styleId);

    /** 검수 검사용: 컬러 ID, 최초 승인 일시, 만든 관리자, SKU 수 */
    List<Map<String, Object>> findColorStates(@Param("styleId") long styleId);

    /** 검수 검사용: SKU ID, 컬러 ID, 사이즈, 실측 예외 */
    List<Map<String, Object>> findSkuStates(@Param("styleId") long styleId);

    Map<String, Object> findColorRow(@Param("styleColorId") long styleColorId);

    Map<String, Object> findSkuRow(@Param("skuId") long skuId);

    Map<String, Object> findColorMaster(@Param("colorId") long colorId);

    // ---------------------------------------------------------------- 수정

    int updateStyleBasic(StyleAdminRows.Style s);

    /** 다시 낸 상품 → 맨 처음 상품 (IM-837 A) */
    int updateOriginalStyle(StyleAdminRows.Style s);

    Map<String, Object> findOriginalCandidate(@Param("styleNo") String styleNo);

    List<Map<String, Object>> findGenerations(@Param("styleId") long styleId);

    int updateContent(StyleAdminRows.Content c);

    int updateSaleDetail(StyleAdminRows.SaleDetail d);

    int updateStage(StyleAdminRows.Transition t);

    int updateRegistration(StyleAdminRows.Transition t);

    int approveStyle(StyleAdminRows.Transition t);

    int approveColorsOfStyle(StyleAdminRows.Transition t);

    int insertColor(StyleAdminRows.Color c);

    int markColorFirstUsed(@Param("colorId") long colorId, @Param("at") LocalDateTime at, @Param("a") StyleAdminRows.Transition a);

    int updateColor(StyleAdminRows.Color c);

    int updateColorOperational(StyleAdminRows.Color c);

    int approveColor(@Param("styleColorId") long styleColorId, @Param("at") LocalDateTime at, @Param("a") StyleAdminRows.Transition a);

    // ---------------------------------------------------------------- 수정 검수 (IM-190 A~IM-193 A)

    String findPendingRevision(@Param("styleId") long styleId);

    int startRevision(@Param("styleId") long styleId, @Param("json") String json, @Param("a") StyleAdminRows.Transition a);

    int finishRevision(@Param("styleId") long styleId, @Param("a") StyleAdminRows.Transition a);

    int updateStyleName(@Param("styleId") long styleId, @Param("styleNm") String styleNm, @Param("a") StyleAdminRows.Transition a);

    // ---------------------------------------------------------------- 미디어 (IM-197 A~IM-199 A)

    int insertMedia(StyleAdminRows.Media m);

    StyleAdminRows.Media findMedia(@Param("id") long id);

    List<Map<String, Object>> findMediaOfStyle(@Param("styleId") long styleId);

    int updateMediaInfo(StyleAdminRows.Media m);

    int reviewMedia(@Param("id") long id, @Param("statusCd") String statusCd, @Param("failure") String failure, @Param("at") LocalDateTime at,
                    @Param("adminId") long adminId, @Param("a") StyleAdminRows.Transition a);

    /** 같은 컬러의 통과한 컬러칩 (교체본 통과 전에 지운다, PC-270 A) */
    List<Long> findPassedSwatches(@Param("styleColorId") long styleColorId);

    int stopMedia(@Param("id") long id, @Param("at") LocalDateTime at, @Param("reasonCd") String reasonCd, @Param("a") StyleAdminRows.Transition a);

    int resumeMedia(@Param("id") long id, @Param("a") StyleAdminRows.Transition a);

    int deleteMedia(@Param("id") long id, @Param("at") LocalDateTime at, @Param("retainUntil") LocalDateTime retainUntil, @Param("a") StyleAdminRows.Transition a);

    int insertSku(StyleAdminRows.Sku k);

    int updateSku(StyleAdminRows.Sku k);

    int updateSkuOperational(StyleAdminRows.Sku k);
    int updateSkuSizeNotice(StyleAdminRows.Sku k);
}
