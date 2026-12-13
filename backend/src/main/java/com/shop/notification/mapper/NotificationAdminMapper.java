package com.shop.notification.mapper;

import com.shop.notification.domain.TemplateAdminRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 관리자 알림 템플릿·발송 조회 (구현 IM-471 A~IM-479 A) */
@Mapper
public interface NotificationAdminMapper {

    List<TemplateAdminRow> findTemplates(@Param("typeCd") String typeCd, @Param("channelCd") String channelCd, @Param("statusCd") String statusCd);

    TemplateAdminRow findTemplate(@Param("id") long id);

    List<TemplateAdminRow> lockTypeChannel(@Param("typeCd") String typeCd, @Param("channelCd") String channelCd);

    int nextVersionNo(@Param("typeCd") String typeCd, @Param("channelCd") String channelCd);

    int insertTemplate(TemplateAdminRow row);

    /** 화면에서 본 상태·수정 일시일 때만 (0행이면 다른 처리가 먼저 바꿈) */
    int updateTemplate(TemplateAdminRow row);

    int endUse(@Param("id") long id, @Param("endAt") LocalDateTime endAt, @Param("row") TemplateAdminRow audit);

    int countSendsOf(@Param("id") long id);

    int deleteTemplate(@Param("id") long id, @Param("expectStatusCd") String expectStatusCd, @Param("expectUpdatedAt") LocalDateTime expectUpdatedAt);

    Long findMemberIdByNo(@Param("memberNo") String memberNo);

    Long findOrderIdByNo(@Param("orderNo") String orderNo);

    long countSends(@Param("f") SendFilter f);

    List<Map<String, Object>> findSends(@Param("f") SendFilter f, @Param("offset") int offset, @Param("limit") int limit);

    Map<String, Object> findSend(@Param("id") long id);

    List<Map<String, Object>> findAttempts(@Param("sendKey") String sendKey);

    /** 목록 조건 (회원 또는 주문 하나는 필수, IM-476 A) */
    class SendFilter {
        public Long memberId;
        public Long orderId;
        public String typeCd;
        public String channelCd;
        public String statusCd;
        public LocalDateTime from;
        public LocalDateTime to;
    }
}
