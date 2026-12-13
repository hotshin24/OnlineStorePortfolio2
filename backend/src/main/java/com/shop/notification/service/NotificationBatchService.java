package com.shop.notification.service;

import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.notification.NotificationProperties;
import com.shop.notification.mapper.NotificationMapper;
import com.shop.notification.service.NotificationSender.Claim;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 알림 앱 배치 3개 (알림 NT-28 A, 구현 IM-225 A). 작업 행은 V13 시드 36·37·38, 보관 기한 정리(39)는 DB 이벤트 (V14).
 * 대상 1건 = 트랜잭션 1~2개 (IM-76 A와 같음). 업체 호출은 트랜잭션 밖.
 */
@Service
public class NotificationBatchService {

    public static final String SEND_JOB = "SYS_NOTIFICATION_SEND";
    public static final String INQUIRY_JOB = "SYS_NOTIFICATION_RESULT_INQUIRY";
    public static final String APPLY_RETRY_JOB = "SYS_NOTIFICATION_APPLY_RETRY";

    private final BatchRunner runner;
    private final NotificationSender sender;
    private final NotificationMapper mapper;
    private final NotificationProperties props;

    public NotificationBatchService(BatchRunner runner, NotificationSender sender, NotificationMapper mapper, NotificationProperties props) {
        this.runner = runner;
        this.sender = sender;
        this.mapper = mapper;
        this.props = props;
    }

    /** 발송 (10초마다, NT-2 A·NT-22 A): 잡을 행이 없을 때까지 묶음으로 잡아 보낸다. 대체 행은 같은 실행 안에서 다음 묶음으로 잡힌다 */
    @Scheduled(fixedDelayString = "${shop.batch.schedule.sys-notification-send:PT10S}", initialDelayString = "PT20S")
    @BatchJob(SEND_JOB)
    public BatchRunRow send() {
        return runner.run(SEND_JOB, ctx -> {
            for (int round = 0; round < 100; round++) {
                List<Claim> claims = sender.claim(props.pageSize());
                if (claims.isEmpty()) break;
                ctx.each(claims, c -> "SEND:" + c.id(), c -> sender.send(c) ? Outcome.SUCCESS : Outcome.SKIPPED);
            }
        });
    }

    /** 결과 조회 (5분마다, NT-18 A): 결과 조회 대기 시간이 지난 접수 행 */
    @Scheduled(fixedDelayString = "${shop.batch.schedule.sys-notification-result-inquiry:PT5M}", initialDelayString = "PT50S")
    @BatchJob(INQUIRY_JOB)
    public BatchRunRow inquire() {
        return runner.run(INQUIRY_JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findInquiryTargets(ctx.now().minus(props.resultInquiryWait()), after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "SEND:" + id, id -> sender.inquire(id) ? Outcome.SUCCESS : Outcome.SKIPPED);
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
        });
    }

    /** 업무 반영 다시 처리 (10분마다, NT-19 A) */
    @Scheduled(fixedDelayString = "${shop.batch.schedule.sys-notification-apply-retry:PT10M}", initialDelayString = "PT55S")
    @BatchJob(APPLY_RETRY_JOB)
    public BatchRunRow applyRetry() {
        return runner.run(APPLY_RETRY_JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findApplyPending(after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "SEND:" + id, id -> sender.applyRetry(id) ? Outcome.SUCCESS : Outcome.SKIPPED);
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
        });
    }
}
