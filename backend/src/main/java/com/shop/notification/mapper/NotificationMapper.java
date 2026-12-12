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

    /** 탈퇴 확정: 그 회원의 대기 행 취소 (NT-24 A, 회원 C-262 A, 구현 IM-241 A). 보관 기한은 법정 통지 종류 60개월, 나머지 기본 */
    int cancelPendingForMember(@Param("memberId") long memberId, @Param("now") LocalDateTime now, @Param("longTypes") List<String> longTypes,
                               @Param("retainLong") LocalDateTime retainLong, @Param("retainDefault") LocalDateTime retainDefault,
                               @Param("row") NotificationSendRow audit);

    /** 탈퇴 확정: 끝난 행의 수신처 해시·키 버전 NULL (회원 ID와 결과는 법정 통지 증빙으로 남김, C-262 A) */
    int clearRecipientHashForMember(@Param("memberId") long memberId, @Param("row") NotificationSendRow audit);
}
