package com.shop.order.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.notification.NotificationPolicy;
import com.shop.order.domain.ContractResendTarget;
import com.shop.order.mapper.OrderMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 서면 미교부 주문 다시 보내기 ORD_WRITTEN_NOTICE_RESEND (앱 배치 30분마다, 주문 OC-117 A·OC-118 A, 구현 IM-600 A~IM-602 A).
 * 계약 서면이 알림톡 → LMS → 이메일까지 모두 실패한 주문을, 마지막 실패 뒤 1시간·6시간·24시간(자동 재발송 차수별)이 지나면 다시 보낸다.
 * 자동 한도는 ORDER_POLICY.CONTRACT_DOC_RESEND_MAX이고 관리자 재발송은 따로 센다. 주문 1건 = 트랜잭션 1개, 주문 행을 잠근 뒤 다시 확인한다.
 */
@Service
public class ContractResendBatchService {

    public static final String JOB = "ORD_WRITTEN_NOTICE_RESEND";

    private final BatchRunner runner;
    private final OrderMapper mapper;
    private final OrderNotices notices;
    private final NotificationPolicy policy;
    private final List<Duration> intervals;
    private final TransactionTemplate tx;

    public ContractResendBatchService(BatchRunner runner, OrderMapper mapper, OrderNotices notices, NotificationPolicy policy,
                                      @Value("${shop.order.contract-resend-intervals:1h,6h,24h}") List<Duration> intervals, PlatformTransactionManager tm) {
        if (intervals.isEmpty()) throw new IllegalStateException("shop.order.contract-resend-intervals가 비어 있습니다");
        this.runner = runner;
        this.mapper = mapper;
        this.notices = notices;
        this.policy = policy;
        this.intervals = List.copyOf(intervals);
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(fixedDelayString = "${shop.batch.schedule.ord-written-notice-resend:PT30M}", initialDelayString = "PT70S")
    @BatchJob(JOB)
    public BatchRunRow resend() {
        return runner.run(JOB, this::run);
    }

    private void run(BatchContext ctx) {
        long after = 0;
        while (true) {
            List<ContractResendTarget> page = mapper.findContractResendTargets(after, ctx.pageSize());
            if (page.isEmpty()) return;
            after = page.get(page.size() - 1).orderId;
            ctx.each(page.stream().filter(t -> due(t, ctx.now())).toList(), t -> "ORDER:" + t.orderId, t -> one(t.orderId, ctx.now()));
        }
    }

    private Outcome one(long orderId, LocalDateTime now) {
        return tx.execute(s -> {
            if (mapper.lockForPaymentById(orderId) == null) return Outcome.SKIPPED;
            ContractResendTarget t = mapper.findContractResendTarget(orderId);   // 그사이 교부됐거나 관리자가 다시 보냈으면 대상이 아님
            if (t == null || !due(t, now)) return Outcome.SKIPPED;
            return notices.resendContract(t.orderId, t.orderNo, t.memberId) == null ? Outcome.SKIPPED : Outcome.SUCCESS;
        });
    }

    /** 한도가 남았고 마지막 실패 뒤 차수별 간격이 지났는지. 한도가 간격 수보다 크면 마지막 간격을 되풀이한다 */
    private boolean due(ContractResendTarget t, LocalDateTime now) {
        if (t.autoResendCnt >= policy.contractDocResendMax() || t.lastFailedAt == null) return false;
        return !now.isBefore(t.lastFailedAt.plus(intervals.get(Math.min(t.autoResendCnt, intervals.size() - 1))));
    }
}
