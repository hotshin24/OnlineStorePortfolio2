package com.shop.display.mapper;

import com.shop.display.domain.DisplayRows.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface DisplayMapper {

    // ---- 상태와 승인 (기획전, 공지, 콘텐츠)
    Flow lockFlow(@Param("kind") Kind kind, @Param("id") long id);
    Flow findFlow(@Param("kind") Kind kind, @Param("id") long id);
    int saveFlow(@Param("kind") Kind kind, @Param("f") Flow f, @Param("byType") String byType, @Param("by") String by, @Param("now") LocalDateTime now);
    int softDelete(@Param("kind") Kind kind, @Param("id") long id, @Param("rowVer") int rowVer, @Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now);
    List<Map<String, Object>> search(@Param("kind") Kind kind, @Param("status") String status, @Param("type") String type, @Param("keyword") String keyword, @Param("offset") int offset, @Param("limit") int limit);
    int countSearch(@Param("kind") Kind kind, @Param("status") String status, @Param("type") String type, @Param("keyword") String keyword);
    List<Map<String, Object>> findHistory(@Param("table") String table, @Param("id") long id);
    String findAdminNm(@Param("adminUserId") Long adminUserId);

    // ---- 게시 버전
    Version findOpen(@Param("key") String key);
    Version findLast(@Param("key") String key);
    List<Version> findVersions(@Param("key") String key);
    int insertVersion(Version v);
    int closeVersion(@Param("id") long id, @Param("at") LocalDateTime at, @Param("reason") String reason, @Param("retainUntil") LocalDateTime retainUntil);
    /** 지금 보이는 버전. withContent가 아니면 본문을 빼고 읽는다 */
    /** 마지막 승인 뒤에 등록·수정하거나 검수를 요청한 적이 있는가 */
    boolean tookPart(@Param("table") String table, @Param("id") long id, @Param("adminUserId") long adminUserId, @Param("actor") String actor);
    /** 진행 중인 게시 버전의 번호. 내용은 읽지 않는다 */
    List<Long> findOpenVersionIds(@Param("kind") Kind kind);
    List<Version> findVersionsById(@Param("ids") java.util.Collection<Long> ids);
    List<Version> findOpenAll(@Param("kind") Kind kind, @Param("now") LocalDateTime now);
    Version findOpenByNo(@Param("kind") Kind kind, @Param("no") String no, @Param("now") LocalDateTime now);

    // ---- 기획전
    Integer maxNo(@Param("kind") Kind kind, @Param("prefix") String prefix);
    int insertExhibition(Exhibition e);
    int updateExhibition(Exhibition e);
    Exhibition findExhibition(@Param("exhibitionId") long exhibitionId);
    List<Section> findSections(@Param("exhibitionId") long exhibitionId);
    List<Item> findItems(@Param("exhibitionId") long exhibitionId);
    int insertSection(Section s);
    int updateSection(Section s);
    int deleteSection(@Param("exhibitionSectionId") long exhibitionSectionId);
    int deleteItems(@Param("exhibitionId") long exhibitionId);
    int insertItems(@Param("items") List<Item> items, @Param("byType") String byType, @Param("by") String by, @Param("now") LocalDateTime now);
    /** 없는 상품이나 다른 상품의 컬러는 빠진다: "스타일:컬러" */
    List<Map<String, Object>> findPairs(@Param("styleIds") List<Long> styleIds);
    int countCampaign(@Param("campaignId") long campaignId);
    List<Map<String, Object>> searchStyles(@Param("keyword") String keyword);
    List<Map<String, Object>> findStylesByNo(@Param("styleNos") List<String> styleNos);
    List<Map<String, Object>> findCampaigns(@Param("now") LocalDateTime now);
    List<Map<String, Object>> findStyleColors(@Param("styleIds") List<Long> styleIds);

    // ---- 공지
    int insertNotice(Notice n);
    int updateNotice(Notice n);
    Notice findNotice(@Param("noticeId") long noticeId);

    // ---- 콘텐츠
    int insertContent(Content c);
    int updateContent(Content c);
    /** 고치는 중이라 비어 있는 필수 칸을 게시했던 값으로 채운다. 숨기거나 철회한 행은 비울 수 없다 */
    int fillContent(@Param("id") long id, @Param("image") String image, @Param("alt") String alt, @Param("startAt") LocalDateTime startAt);
    Content findContent(@Param("id") long id);
    List<ContentProduct> findContentProducts(@Param("id") long id);
    int deleteContentProducts(@Param("id") long id);
    int insertContentProducts(@Param("id") long id, @Param("items") List<ContentProduct> items, @Param("byType") String byType, @Param("by") String by, @Param("now") LocalDateTime now);
    List<Map<String, Object>> findSkusOf(@Param("styleColorIds") java.util.Collection<Long> styleColorIds);

    // ---- 배치
    List<Long> findDue(@Param("kind") Kind kind, @Param("status") String status, @Param("column") String column, @Param("now") LocalDateTime now, @Param("after") long after, @Param("limit") int limit);
    /** 고치는 중이거나 검수 중인데 앞 버전의 기간이 끝난 것 */
    List<Long> findExpiredOpen(@Param("kind") Kind kind, @Param("now") LocalDateTime now, @Param("after") long after, @Param("limit") int limit);
    int purgeVersions(@Param("now") LocalDateTime now, @Param("limit") int limit);
    List<Long> findPurgeTargets(@Param("kind") Kind kind, @Param("before") LocalDateTime before, @Param("after") long after, @Param("limit") int limit);
    int retireNo(@Param("kind") Kind kind, @Param("id") long id);
    int deleteSections(@Param("exhibitionId") long exhibitionId);
    int deleteHistory(@Param("table") String table, @Param("id") long id);
    int delete(@Param("kind") Kind kind, @Param("id") long id);
    long countCheck(@Param("rule") String rule);
    List<String> check(@Param("rule") String rule, @Param("limit") int limit);
}
