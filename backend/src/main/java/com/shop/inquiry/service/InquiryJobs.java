package com.shop.inquiry.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.inquiry.InquiryPolicy;
import com.shop.inquiry.domain.InquiryRows.Attachment;
import com.shop.inquiry.domain.InquiryRows.Inquiry;
import com.shop.inquiry.domain.GuestRows.LegalRequest;
import com.shop.inquiry.mapper.GuestInquiryMapper;
import com.shop.inquiry.mapper.EvaluationMapper;
import com.shop.inquiry.mapper.InquiryMapper;
import com.shop.inquiry.mapper.QuestionMapper;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;

/** 고객센터의 배치 3개: 기한 알림, 저절로 닫기, 3년 지난 것의 파기 */
@Service
public class InquiryJobs {

    public static final String MONITOR = "CLM_INQUIRY_DEADLINE_MONITOR", AUTO_CLOSE = "CLM_INQUIRY_AUTO_CLOSE", PURGE = "CLM_INQUIRY_PURGE";
    /** 문의를 가리키는 칸 (확정표 5장). 마지막 것은 FK가 없다 */
    private static final List<String[]> REFERENCES = List.of(new String[]{"CLM_INQUIRY", "PARENT_INQUIRY_ID"}, new String[]{"ORD_ORDER_ITEM_STATUS_HIST", "SOURCE_INQUIRY_ID"},
            new String[]{"ORD_ORDER_RECORD", "SOURCE_INQUIRY_ID"}, new String[]{"DLV_WAYBILL_ACCIDENT", "SOURCE_INQUIRY_ID"}, new String[]{"DLV_PICKUP_WAYBILL_ACCIDENT", "SOURCE_INQUIRY_ID"},
            new String[]{"PRM_REVIEW_MODERATION", "RIGHTS_REQUEST_INQUIRY_ID"});
    private static final int LEGAL_ALERT_DAYS = 3;   // 구현 상수: 개인정보 요구의 법정 기한은 쉬는 날이 끼어도 처리할 수 있게 사흘 전부터
    private static final int ALERT_FROM_HOUR = 9, ALERT_TO_HOUR = 18;   // 구현 상수: 밤에는 알리지 않는다

    private final BatchRunner runner;
    private final InquiryMapper mapper;
    private final GuestInquiryMapper guests;
    private final EvaluationMapper evaluations;
    private final QuestionMapper questions;
    private final InquiryService inquiries;
    private final InquiryFiles files;
    private final InquiryPolicy policy;
    private final NotificationService notifications;
    private final TransactionTemplate tx;

    public InquiryJobs(BatchRunner runner, InquiryMapper mapper, GuestInquiryMapper guests, EvaluationMapper evaluations, QuestionMapper questions, InquiryService inquiries, InquiryFiles files, InquiryPolicy policy, NotificationService notifications,
                       PlatformTransactionManager tm) {
        this.runner = runner;
        this.mapper = mapper;
        this.guests = guests;
        this.evaluations = evaluations;
        this.questions = questions;
        this.inquiries = inquiries;
        this.files = files;
        this.policy = policy;
        this.notifications = notifications;
        this.tx = new TransactionTemplate(tm);
    }

    // ---------------------------------------------------------------- 기한

    /** 담당자에게, 담당이 없으면 문의를 처리하는 모두에게 하루 한 통 */
    @Scheduled(cron = "${shop.batch.schedule.clm-inquiry-deadline-monitor:0 5 * * * *}")
    @BatchJob(MONITOR)
    public BatchRunRow monitor() {
        return runner.run(MONITOR, ctx -> {
            LocalDateTime now = ctx.now();
            if (now.getHour() < ALERT_FROM_HOUR || now.getHour() >= ALERT_TO_HOUR) return;
            Map<Long, List<Inquiry>> to = new TreeMap<>();
            List<Long> team = notifications.activeAdminsWithPermission("CLM_INQUIRY", "WRITE");
            for (Inquiry q : mapper.findDue(now.plusDays(LEGAL_ALERT_DAYS), now.plusHours(policy.alertHours())))
                for (long a : q.assignedAdminUserId != null && team.contains(q.assignedAdminUserId) ? List.of(q.assignedAdminUserId) : team) to.computeIfAbsent(a, x -> new ArrayList<>()).add(q);
            NotificationType type = NotificationType.CLM_INQUIRY_DEADLINE_ALERT;
            tx.executeWithoutResult(s -> to.forEach((admin, list) -> {
                long late = list.stream().filter(q -> !q.dueAt.isAfter(now)).count();
                notifications.request(type, Recipient.admin(admin), type.name() + ":" + now.toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE) + ":" + admin, null, null,
                        Map.of("임박건수", String.valueOf(list.size() - late), "경과건수", String.valueOf(late), "가장이른목표시각",
                                list.getFirst().dueAt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))));
            }));
        });
    }

    // ---------------------------------------------------------------- 저절로 닫기

    /** 답변 완료와 고객 답변 대기만 본다. 접수와 처리 중, 보류한 것, 끝나지 않은 반품·환불이 걸린 것은 날짜가 지나도 닫지 않는다 (CL-211 A 조건) */
    @Scheduled(cron = "${shop.batch.schedule.clm-inquiry-auto-close:0 20 0 * * *}")
    @BatchJob(AUTO_CLOSE)
    public BatchRunRow autoClose() {
        return runner.run(AUTO_CLOSE, ctx -> {
            LocalDateTime answered = ctx.now().minusDays(policy.reopenDays()), waiting = ctx.now().minusDays(policy.noResponseDays());
            each(ctx, "INQUIRY:", after -> mapper.findAutoCloseTargets(answered, waiting, after, ctx.pageSize()), id -> tx.execute(s -> {
                Inquiry q = mapper.lock(id);   // 그사이 고객이 글을 썼을 수 있어 다시 본다
                boolean isAnswered = q != null && "ANSWERED".equals(q.inquiryStatusCd) && !q.answeredAt.isAfter(answered);
                boolean isWaiting = q != null && "WAITING_CUSTOMER".equals(q.inquiryStatusCd) && !q.statusChangedAt.isAfter(waiting);
                if ((!isAnswered && !isWaiting) || q.autoCloseHoldReasonCn != null) return Outcome.SKIPPED;
                if (q.orderId != null && (mapper.countOpenClaims(q.claimId, q.orderId) > 0 || mapper.countOpenRefunds(q.orderId) > 0)) {
                    ctx.count("held_by_claim_or_refund");
                    return Outcome.SKIPPED;
                }
                LegalRequest legal = guests.findLegal(id);   // 되물은 채 답이 없어도 법정 요구의 결과는 정해야 한다
                if (legal != null && !legal.settled()) {
                    ctx.count("held_by_legal_request");
                    return Outcome.SKIPPED;
                }
                inquiries.end(q, "CLOSED", isAnswered ? "ANSWER_PERIOD_PASSED" : "NO_CUSTOMER_RESPONSE", null, inquiries.now());
                inquiries.systemMessage(id, "AUTO_CLOSED", null, inquiries.now());
                return Outcome.SUCCESS;
            }));
        });
    }

    // ---------------------------------------------------------------- 파기

    /** 문의 1건 = 트랜잭션 1개. 하나가 실패해도 나머지는 계속한다 (CL-215 A 조건) */
    @Scheduled(cron = "${shop.batch.schedule.clm-inquiry-purge:0 55 3 * * *}")
    @BatchJob(PURGE)
    public BatchRunRow purge() {
        return runner.run(PURGE, ctx -> {
            // 탈퇴로 보관한 문의에 남은 파일 (탈퇴 확정 뒤 지우지 못한 것)
            ctx.each(mapper.findFilesToDelete(null, 1000), a -> "FILE:" + a.inquiryAttachmentId, a -> {
                deleteFile(a);
                return Outcome.SUCCESS;
            });
            each(ctx, "INQUIRY:", after -> mapper.findPurgeTargets(ctx.now().toLocalDate(), after, ctx.pageSize()), id -> {
                mapper.findFilesToDelete(id, 1000).forEach(this::deleteFile);   // 파일이 하나라도 남으면 예외로 끝나 이 문의는 내일 다시 한다
                return tx.execute(s -> {
                    if (mapper.lock(id) == null) return Outcome.SKIPPED;
                    if (!mapper.findFilesToDelete(id, 1).isEmpty()) return Outcome.failed("FILE_REMAINS");
                    for (String[] r : REFERENCES) mapper.clearReference(r[0], r[1], id);
                    guests.deleteLegal(id);
                    guests.deleteApplicant(id);
                    mapper.deleteAttachments(id);
                    evaluations.delete(id);   // 표시한 글을 가리키므로 글보다 먼저
                    mapper.deleteMessages(id);
                    mapper.deleteHistory(id);
                    mapper.retireNo(id);
                    mapper.delete(id);
                    ctx.count("inquiries");
                    return Outcome.SUCCESS;
                });
            });
            each(ctx, "QUESTION:", after -> questions.findPurgeTargets(ctx.now().toLocalDate(), after, ctx.pageSize()), id -> tx.execute(s -> {
                questions.delete(id);
                ctx.count("questions");
                return Outcome.SUCCESS;
            }));
        });
    }

    void deleteFile(Attachment a) {
        files.delete(a);
        tx.executeWithoutResult(s -> mapper.markFileDeleted(a.inquiryAttachmentId, inquiries.now()));
    }

    private static void each(BatchContext ctx, String key, Function<Long, List<Long>> page, Function<Long, Outcome> work) {
        long after = 0;
        while (true) {
            List<Long> ids = page.apply(after);
            if (ids.isEmpty()) return;
            ctx.each(ids, id -> key + id, work);
            after = ids.getLast();
        }
    }
}
