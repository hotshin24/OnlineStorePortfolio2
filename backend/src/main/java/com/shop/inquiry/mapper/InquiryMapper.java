package com.shop.inquiry.mapper;

import com.shop.inquiry.domain.InquiryRows.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Mapper
public interface InquiryMapper {

    // ---- 접수
    String findMemberStatus(@Param("memberId") long memberId);
    Long lockMember(@Param("memberId") long memberId);
    List<Inquiry> findRecent(@Param("memberId") long memberId, @Param("typeCd") String typeCd, @Param("since") LocalDateTime since);
    Long lockOrderShared(@Param("memberId") long memberId, @Param("orderNo") String orderNo);
    /** 고른 주문 상품. 주문 상품 번호가 없으면 orderItemId가 비어 있다 */
    OrderTarget findOrderItem(@Param("orderId") long orderId, @Param("orderItemNo") String orderItemNo);
    Long findClaim(@Param("orderId") long orderId, @Param("claimNo") String claimNo);
    Long findStyle(@Param("styleNo") String styleNo);
    int insert(Inquiry r);
    int insertMessage(Message m);
    int insertAttachment(Attachment a);

    // ---- 읽기
    Inquiry findOwn(@Param("memberId") long memberId, @Param("inquiryNo") String inquiryNo);
    Inquiry find(@Param("inquiryId") long inquiryId);
    Inquiry findByNo(@Param("inquiryNo") String inquiryNo);
    /** name과 phone(암호문). 회원이 남을 대신해 낸 요청의 신청인을 적을 때 */
    Map<String, Object> findMemberContact(@Param("memberId") long memberId);
    Inquiry lock(@Param("inquiryId") long inquiryId);
    List<Map<String, Object>> findOwnList(@Param("memberId") long memberId, @Param("before") Long before, @Param("limit") int limit);
    /** 신고 내역의 주문 상품을 번호와 이름으로 */
    List<Map<String, Object>> findReportItems(@Param("orderId") long orderId);
    Map<String, Object> findOwnSummary(@Param("memberId") long memberId);
    Map<String, Object> findTargetView(@Param("inquiryId") long inquiryId);
    /** customer면 고객에게 보이는 것만: 공개, 보낸 것, 숨기지 않은 것 (CL-55 A, CL-56 A) */
    List<Message> findMessages(@Param("inquiryId") long inquiryId, @Param("customer") boolean customer);
    List<Attachment> findAttachments(@Param("inquiryId") long inquiryId);
    Attachment findAttachment(@Param("inquiryId") long inquiryId, @Param("inquiryAttachmentId") long inquiryAttachmentId, @Param("customer") boolean customer);
    int markRead(@Param("inquiryId") long inquiryId, @Param("now") LocalDateTime now);

    // ---- 처리
    /** 상태와 시각 칸을 통째로 저장한다. 잠그고 읽은 상태가 그대로일 때만 */
    int save(Inquiry r);
    int bumpVersion(@Param("inquiryId") long inquiryId);
    int saveHold(Inquiry r);
    int hideMessage(Message m);
    int markFileDeleted(@Param("inquiryAttachmentId") long inquiryAttachmentId, @Param("now") LocalDateTime now);
    Message findMessage(@Param("inquiryId") long inquiryId, @Param("inquiryMessageId") long inquiryMessageId);

    // ---- 관리자 목록
    record Search(String status, String typeCd, Long assignedAdminUserId, boolean unassigned, boolean overdue, boolean openOnly, boolean abuseOnly, String inquiryNo, String memberNo, String orderNo,
                  LocalDate from, LocalDate toExclusive, String sort, LocalDateTime now, int offset, int limit) {}
    List<Map<String, Object>> search(Search s);
    int countSearch(Search s);
    Map<String, Object> counts(@Param("adminUserId") long adminUserId, @Param("now") LocalDateTime now);
    List<Map<String, Object>> findHistory(@Param("inquiryId") long inquiryId);
    List<Map<String, Object>> findRelated(@Param("inquiryId") long inquiryId, @Param("memberId") Long memberId);

    // ---- 자동 종료, 기한 감시
    List<Long> findAutoCloseTargets(@Param("answeredBefore") LocalDateTime answeredBefore, @Param("waitingBefore") LocalDateTime waitingBefore, @Param("after") long after, @Param("limit") int limit);
    int countOpenClaims(@Param("claimId") Long claimId, @Param("orderId") Long orderId);
    int countOpenRefunds(@Param("orderId") long orderId);
    /** 답변 목표가 until 안이거나 법정 기한이 legalUntil 안인 것. dueAt에는 둘 중 이른 것 */
    List<Inquiry> findDue(@Param("legalUntil") LocalDateTime legalUntil, @Param("until") LocalDateTime until);

    // ---- 탈퇴와 파기
    List<Long> findIdsOfMember(@Param("memberId") long memberId);
    int archive(Inquiry r);
    int purgeMessages(@Param("inquiryId") long inquiryId, @Param("now") LocalDateTime now);
    /** table은 코드의 상수만 */
    int maskActor(@Param("table") String table, @Param("inquiryId") long inquiryId, @Param("memberId") long memberId);
    int maskHistory(@Param("inquiryId") long inquiryId, @Param("memberId") long memberId);
    List<Attachment> findFilesToDelete(@Param("inquiryId") Long inquiryId, @Param("limit") int limit);
    List<Long> findPurgeTargets(@Param("today") LocalDate today, @Param("after") long after, @Param("limit") int limit);
    /** table과 column은 코드의 상수만 */
    int clearReference(@Param("table") String table, @Param("column") String column, @Param("inquiryId") long inquiryId);
    int retireNo(@Param("inquiryId") long inquiryId);
    int deleteAttachments(@Param("inquiryId") long inquiryId);
    int deleteMessages(@Param("inquiryId") long inquiryId);
    int deleteHistory(@Param("inquiryId") long inquiryId);
    int delete(@Param("inquiryId") long inquiryId);
    List<Map<String, Object>> findAssignees(@Param("now") LocalDateTime now);
}
