package com.shop.inquiry.service;

import com.shop.inquiry.domain.InquiryRows.*;
import com.shop.inquiry.domain.QuestionRow;
import com.shop.inquiry.domain.GuestRows.LegalRequest;
import com.shop.inquiry.mapper.GuestInquiryMapper;
import com.shop.inquiry.domain.Evaluation;
import com.shop.inquiry.mapper.EvaluationMapper;
import com.shop.inquiry.mapper.InquiryMapper;
import com.shop.inquiry.mapper.QuestionMapper;
import com.shop.member.service.MemberWithdrawalListener;
import com.shop.system.service.PiiArchive;
import com.shop.system.service.PiiArchive.Retention;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 탈퇴 확정: 문의와 상품 Q&A의 내용을 암호화해 분리 보관하고 운영 행을 비운다 (회원 C-285 A, 확정표 5장).
 * 답하지 않은 문의는 "회원 탈퇴"로 닫는다. 파일은 커밋한 뒤 지우고, 지우지 못한 것은 파기 작업이 매일 다시 지운다.
 * 운영 행에는 날짜만 남긴다: 탈퇴 시각과 똑같은 값이 있으면 누구의 문의였는지 다시 이어진다.
 */
@Service
@Order(20)
public class InquiryWithdrawalService implements MemberWithdrawalListener {

    private static final Logger log = LoggerFactory.getLogger(InquiryWithdrawalService.class);
    private static final String REASON = "WITHDRAWN_INQUIRY";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final InquiryMapper mapper;
    private final GuestInquiryMapper guests;
    private final QuestionMapper questions;
    private final InquiryService inquiries;
    private final InquiryJobs jobs;
    private final PiiArchive archive;
    private final EvaluationMapper evaluations;

    public InquiryWithdrawalService(InquiryMapper mapper, GuestInquiryMapper guests, QuestionMapper questions, InquiryService inquiries, InquiryJobs jobs, PiiArchive archive, EvaluationMapper evaluations) {
        this.mapper = mapper;
        this.guests = guests;
        this.questions = questions;
        this.inquiries = inquiries;
        this.jobs = jobs;
        this.archive = archive;
        this.evaluations = evaluations;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void onWithdrawn(long memberId, LocalDateTime now) {
        LocalDateTime day = now.toLocalDate().atStartOfDay();
        List<Attachment> files = new ArrayList<>();
        for (long id : mapper.findIdsOfMember(memberId)) inquiry(memberId, mapper.lock(id), now, day, files);
        for (long id : questions.findIdsOfMember(memberId)) question(memberId, questions.lock(id), now, day);
        if (files.isEmpty()) return;
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) return;
                for (Attachment a : files) {
                    try {
                        jobs.deleteFile(a);
                    } catch (RuntimeException e) {
                        log.warn("탈퇴한 회원의 문의 사진을 지우지 못함. 파기 작업이 다시 지움: 첨부 {}", a.inquiryAttachmentId, e);
                    }
                }
            }
        });
    }

    private void inquiry(long memberId, Inquiry q, LocalDateTime now, LocalDateTime day, List<Attachment> files) {
        files.addAll(mapper.findFilesToDelete(q.inquiryId, 1000));
        if (!q.ended()) {
            String before = q.inquiryStatusCd;
            q.inquiryStatusCd = "CLOSED";
            q.closeReasonCd = "MEMBER_WITHDRAWN";
            q.closedAt = day.isBefore(q.receivedAt) ? q.receivedAt : day;   // 같은 날 받은 문의면 받은 시각 (CK)
            q.statusChangedAt = q.closedAt;
            inquiries.retain(q, now.toLocalDate());
            inquiries.recordClosed(q, before);
        }
        List<Map<String, String>> messages = new ArrayList<>();
        for (Message m : mapper.findMessages(q.inquiryId, false)) {
            if (m.messageBodyCn == null && m.hiddenReasonCn == null) continue;
            Map<String, String> x = new LinkedHashMap<>();
            x.put("id", String.valueOf(m.inquiryMessageId));
            x.put("writer", m.writerTypeCd);
            if (m.messageBodyCn != null) x.put("body", m.messageBodyCn);
            if (m.hiddenReasonCn != null) x.put("hiddenReason", m.hiddenReasonCn);   // 상담원이 이름이나 연락처를 적었을 수 있다
            messages.add(x);
        }
        Map<String, String> values = new LinkedHashMap<>();
        values.put("INQUIRY_TITLE_NM", q.inquiryTitleNm);
        values.put("DELIVERY_REPORT_JSON", q.deliveryReportJson);
        values.put("AUTO_CLOSE_HOLD_REASON_CN", q.autoCloseHoldReasonCn);
        Evaluation e = evaluations.find(q.inquiryId);
        if (e != null) {
            values.put("SATISFACTION_COMMENT_CN", e.satisfactionCommentCn);
            values.put("ABUSE_DETAIL_CN", e.abuseDetailCn);
        }
        values.put("MESSAGES", messages.isEmpty() ? null : JSON.writeValueAsString(messages));
        LegalRequest legal = guests.findLegal(q.inquiryId);
        if (legal != null) {
            values.put("REQUEST_SCOPE_CN", legal.requestScopeCn);
            values.put("REPRESENTATION_BASIS_CN", legal.representationBasisCn);
            values.put("RESULT_REASON_CN", legal.resultReasonCn);
            values.put("DEFERRAL_REASON_CN", legal.deferralReasonCn);
        }
        store(memberId, InquiryService.TABLE, q.inquiryId, values, q.piiRetentionBaseDt, q.piiRetentionEndDt, now);
        q.piiArchivedAt = day;
        mapper.archive(q);
        if (e != null) evaluations.archive(e);
        mapper.purgeMessages(q.inquiryId, day);
        guests.purgeApplicant(q.inquiryId, day);   // 이름과 번호는 회원 계정의 사본이라 따로 보관하지 않는다
        guests.archiveLegal(q.inquiryId, "탈퇴로 분리 보관함");
        for (String t : List.of("CLM_INQUIRY", "CLM_INQUIRY_EVALUATION", "CLM_INQUIRY_MESSAGE", "CLM_INQUIRY_ATTACHMENT", "CLM_INQUIRY_APPLICANT", "CLM_INQUIRY_LEGAL_REQUEST")) mapper.maskActor(t, q.inquiryId, memberId);
        mapper.maskHistory(q.inquiryId, memberId);
    }

    private void question(long memberId, QuestionRow q, LocalDateTime now, LocalDateTime day) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("QUESTION_BODY_CN", q.questionBodyCn);
        values.put("ANSWER_BODY_CN", q.answerBodyCn);
        values.put("HIDDEN_REASON_CN", q.hiddenReasonCn);
        store(memberId, "CLM_PRODUCT_QNA", q.productQnaId, values, q.piiRetentionBaseDt, q.piiRetentionEndDt, now);
        q.piiArchivedAt = day;
        questions.archive(q);
        questions.maskActor(q.productQnaId, memberId);
    }

    private void store(long memberId, String table, long id, Map<String, String> values, LocalDate base, LocalDate end, LocalDateTime now) {
        archive.store(memberId, table, id, values, new Retention(REASON, "INQUIRY_RECORD", base, end), now);
    }
}
