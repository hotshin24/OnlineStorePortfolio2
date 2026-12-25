package com.shop.inquiry.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 상품 Q&A. 질문과 답변이 한 행이다 (CL-48 A) */
public class QuestionRow extends Audited {
    public Long productQnaId;
    public long styleId;
    public Long styleColorId;
    public Long skuId;
    public Long memberId;
    public String questionTypeCd;
    public String questionBodyCn;
    public LocalDateTime questionEditedAt;
    public String secretYn;
    public String purchasedYn;
    public String answerBodyCn;
    public Long answeredByAdminUserId;
    public LocalDateTime answeredAt;
    public LocalDateTime answerEditedAt;
    public String hiddenReasonCd;
    public String hiddenReasonCn;
    public LocalDateTime hiddenAt;
    public Long hiddenByAdminUserId;
    public LocalDateTime piiArchivedAt;
    public int rowVer;
    public String piiRetentionReasonCd;
    public LocalDate piiRetentionBaseDt;
    public LocalDate piiRetentionEndDt;
}
