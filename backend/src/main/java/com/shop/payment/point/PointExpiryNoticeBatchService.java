package com.shop.payment.point;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.notification.domain.NotificationType;
import com.shop.notification.domain.Recipient;
import com.shop.notification.service.NotificationService;
import com.shop.payment.point.PointLedgerMapper.Expiring;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 적립금이 사라지기 30일 전과 7일 전에 알린다 (PYC-250 B, PYC-251 A, 일수는 NS-130 A의 정책값). 매일 10:00, 회원의 날짜 하나 = 알림 하나 = 트랜잭션 하나.
 * <ul>
 *   <li>금액은 요청하는 순간에 다시 읽는다. 그사이 다 썼으면 보내지 않는다. 문구에 기준 시각이 있어 뒤에 쓴 것과 헷갈리지 않는다.</li>
 *   <li>작업이 하루 이틀 멈췄어도 이어서 알린다. 발송 키가 같아 두 번 가지 않는다. 그보다 오래 멈췄으면 첫 알림은 건너뛴다: "30일 전"이라고 할 수 없는 날에 보내지 않는다.</li>
 *   <li>상품이나 할인을 권하는 말은 넣지 않는다. 넣으면 광고가 되어 동의가 있어야 한다.</li>
 * </ul>
 */
@Service
public class PointExpiryNoticeBatchService {

    public static final String JOB = "PAY_POINT_EXPIRY_NOTICE";
    private static final int CATCH_UP_DAYS = 2;
    private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("HH:mm");

    private final BatchRunner runner;
    private final PointLedgerMapper mapper;
    private final NotificationService notifications;
    private final PolicyValues policy;
    private final TransactionTemplate tx;
    private final Clock clock;

    public PointExpiryNoticeBatchService(BatchRunner runner, PointLedgerMapper mapper, NotificationService notifications, PolicyValues policy, PlatformTransactionManager tm, Clock clock) {
        this.runner = runner;
        this.mapper = mapper;
        this.notifications = notifications;
        this.policy = policy;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    @Scheduled(cron = "${shop.batch.schedule.pay-point-expiry-notice:0 0 10 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow notice() {
        return runner.run(JOB, ctx -> {
            LocalDate today = LocalDate.now(clock);
            for (PolicyKey k : List.of(PolicyKey.POINT_EXPIRY_FIRST_NOTICE_DAYS, PolicyKey.POINT_EXPIRY_SECOND_NOTICE_DAYS)) {
                int days = policy.number(k);
                LocalDate until = today.plusDays(days), from = today.plusDays(Math.max(1, days - CATCH_UP_DAYS));
                for (long after = 0; ; ) {
                    List<Expiring> found = mapper.findExpiring(from, until, after, ctx.pageSize());
                    if (found.isEmpty()) break;
                    ctx.each(found, e -> "MEMBER:" + e.memberId() + ":" + e.expiresDt() + ":" + days, e -> tx.execute(s -> request(e, days)));
                    after = found.getLast().memberId();
                }
            }
        });
    }

    Outcome request(Expiring e, int days) {
        String key = JOB + ":" + e.memberId() + ":" + e.expiresDt() + ":" + days;
        if (notifications.requested(key)) return Outcome.SKIPPED;
        long amt = mapper.sumExpiringOn(e.memberId(), e.expiresDt());
        if (amt == 0) return Outcome.SKIPPED;
        notifications.request(NotificationType.PAY_POINT_EXPIRY_NOTICE, Recipient.member(e.memberId()), key, null, null,
                Map.of("소멸금액", String.format("%,d", amt), "소멸일자", e.expiresDt().toString(), "기준시각", LocalDateTime.now(clock).format(AT)));
        return Outcome.SUCCESS;
    }
}
