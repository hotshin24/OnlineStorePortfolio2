package com.shop.notification.mapper;

import com.shop.notification.domain.NotificationSendRow;
import com.shop.notification.domain.NotificationTemplateRow;
import com.shop.notification.domain.RecipientContact;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface NotificationMapper {

    Long findFirstAttemptId(@Param("sendKey") String sendKey);

    int countFirstAttempts(@Param("prefix") String prefix);

    NotificationTemplateRow findCurrentTemplate(@Param("typeCd") String typeCd, @Param("channelCd") String channelCd, @Param("now") LocalDateTime now);

    NotificationTemplateRow findTemplate(@Param("id") long notificationTemplateId);

    int insertSend(NotificationSendRow row);

    List<Long> lockClaimable(@Param("now") LocalDateTime now, @Param("limit") int limit, @Param("keyScope") String keyScope);

    int markSending(@Param("id") long id, @Param("lockExpiresAt") LocalDateTime lockExpiresAt, @Param("instance") String instance,
                    @Param("now") LocalDateTime now, @Param("updatedByTypeCd") String updatedByTypeCd, @Param("updatedBy") String updatedBy);

    NotificationSendRow findSend(@Param("id") long id);

    NotificationSendRow lockSend(@Param("id") long id);

    /** 상태와 결과 칸을 고친다. previousStatusCd가 지금 상태일 때만 (0행이면 다른 처리가 먼저 바꿈, NT-5 A) */
    int updateState(NotificationSendRow row);

    int markApplied(@Param("id") long id, @Param("appliedAt") LocalDateTime appliedAt, @Param("row") NotificationSendRow audit);

    List<Long> findInquiryTargets(@Param("sentBefore") LocalDateTime sentBefore, @Param("afterId") long afterId, @Param("limit") int limit);

    List<Long> findApplyPending(@Param("afterId") long afterId, @Param("limit") int limit);

    RecipientContact findMemberContact(@Param("memberId") long memberId);

    RecipientContact findAdminContact(@Param("adminUserId") long adminUserId);

    List<Long> findActiveAdminsWithPermission(@Param("menu") String menu, @Param("action") String action, @Param("now") LocalDateTime now);

    List<NotificationSendRow> findByBusinessRef(@Param("refs") List<String> refs);
}
