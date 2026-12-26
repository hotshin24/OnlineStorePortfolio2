package com.shop.product.mapper;

import com.shop.product.domain.FabricRows.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;

@Mapper
public interface FabricMapper {
    // 원단
    List<Fabric> search(@Param("keyword") String keyword, @Param("useYn") String useYn, @Param("unverified") boolean unverified, @Param("offset") int offset, @Param("limit") int limit);
    int countSearch(@Param("keyword") String keyword, @Param("useYn") String useYn, @Param("unverified") boolean unverified);
    Fabric find(@Param("id") long id);
    Fabric lock(@Param("id") long id);
    /** 상품의 소재를 확인하거나 기능성 표시를 승인하는 동안 혼용률이 바뀌지 않게 한다. 번호 순 */
    List<Fabric> lockShared(@Param("ids") Collection<Long> ids);
    int countCode(@Param("code") String code);
    int insertFabric(Fabric f);
    int updateFabric(Fabric f);
    List<StyleRef> findStylesOf(@Param("fabricId") long fabricId);
    /** 확인한 버전과 지금 버전이 다른 상품 */
    List<StyleRef> findOutdated(@Param("offset") int offset, @Param("limit") int limit);
    int countOutdated();
    List<Map<String, Object>> findAdmins();

    // 상품의 원단
    StyleRef findStyle(@Param("styleId") long styleId);
    int countColor(@Param("styleId") long styleId, @Param("styleColorId") long styleColorId);
    List<com.shop.product.domain.DisplaySource.Color> findColors(@Param("styleId") long styleId);
    List<StyleFabric> findStyleFabrics(@Param("styleId") long styleId);
    /** 표시를 만드는 줄: 확인했고 물러나지 않음 */
    List<StyleFabric> findCurrent(@Param("styleId") long styleId);
    StyleFabric findStyleFabric(@Param("id") long id);
    List<Piece> findPieces(@Param("styleId") long styleId);
    int insertStyleFabric(StyleFabric r);
    int updateStyleFabric(StyleFabric r);
    int deletePending(@Param("id") long id);

    // 기능성 표시
    List<Claim> findClaims(@Param("styleId") long styleId);
    /** 고객에게 보이는 것: 게시 중이고 성적서 기한 안 */
    List<Claim> findPosted(@Param("styleId") long styleId, @Param("today") LocalDate today);
    Claim findClaim(@Param("id") long id);
    Claim lockClaim(@Param("id") long id);
    int insertClaim(Claim c);
    int updateClaim(Claim c);
    int deleteDraft(@Param("id") long id, @Param("rowVer") int rowVer);
    int countOpened(@Param("adminUserId") long adminUserId, @Param("styleId") long styleId, @Param("work") String work, @Param("claimId") long claimId, @Param("path") String path, @Param("since") java.time.LocalDateTime since);
    List<Claim> findPostedByFabric(@Param("fabricId") long fabricId);
    List<Long> findStylesWithPostedFabric(@Param("fabricId") long fabricId);
    List<Long> findExpired(@Param("today") LocalDate today, @Param("after") long after, @Param("limit") int limit);
    List<Claim> findExpiring(@Param("today") LocalDate today, @Param("until") LocalDate until);
    /** 상품 설명에서 기능을 나타내는 말을 찾을 글 */
    String findTexts(@Param("styleId") long styleId);
}
