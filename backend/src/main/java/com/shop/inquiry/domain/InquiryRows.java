package com.shop.inquiry.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

public final class InquiryRows {

    private InquiryRows() {}

    public static class Inquiry extends Audited {
        public Long inquiryId;
        public String inquiryNo;
        public String inquiryKindCd;
        public String inquiryTypeCd;
        public Long parentInquiryId;
        public String requestChannelCd;
        public String salesChannelCd;
        public LocalDateTime receivedAt;
        public String inquiryTitleNm;
        public Long memberId;
        public Long orderId;
        public Long orderItemId;
        public Long claimId;
        public Long styleId;
        public String deliveryReportJson;
        public String inquiryStatusCd;
        public LocalDateTime statusChangedAt;
        public String closeReasonCd;
        public String autoCloseHoldReasonCn;
        public Long assignedAdminUserId;
        public LocalDateTime assignedAt;
        public LocalDateTime dueAt;
        public LocalDateTime firstRespondedAt;
        public LocalDateTime answeredAt;
        public LocalDateTime closedAt;
        public LocalDateTime lastMessageAt;
        public String lastMessageWriterTypeCd;
        public LocalDateTime piiArchivedAt;
        public int rowVer;
        public String piiRetentionReasonCd;
        public LocalDate piiRetentionBaseDt;
        public LocalDate piiRetentionEndDt;

        /** 저장 조건: 잠그고 읽은 상태 */
        public String expectStatusCd;

        public boolean ended() {
            return "CLOSED".equals(inquiryStatusCd) || "WITHDRAWN".equals(inquiryStatusCd);
        }
    }

    public static class Message extends Audited {
        public Long inquiryMessageId;
        public long inquiryId;
        public String writerTypeCd;
        public Long writtenByAdminUserId;
        public String customerVisibleYn;
        public String messageBodyCn;
        public String systemEventCd;
        public String systemEventJson;
        public Long correctedInquiryMessageId;
        public LocalDateTime sentAt;
        public LocalDateTime customerReadAt;
        public LocalDateTime hiddenAt;
        public Long hiddenByAdminUserId;
        public String hiddenReasonCn;
        public LocalDateTime bodyPurgedAt;
        public String adminUserNm;
    }

    public static class Attachment extends Audited {
        public Long inquiryAttachmentId;
        public long inquiryMessageId;
        public int sortSn;
        public String fileUrl;
        public String originalFileNm;
        public long fileSizeByteVal;
        public String fileFormatCd;
        public LocalDateTime fileDeletedAt;
        public long inquiryId;
    }

    /** 고객이 고른 주문. 그 회원의 것만 나온다 */
    public static class OrderTarget {
        public long orderId;
        public Long orderItemId;
        public Long claimId;
        public Long styleId;
        public int orderQty;
    }
}
