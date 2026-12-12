package com.shop.member.service;

import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.common.history.StatusHistory;
import com.shop.member.MemberProperties;
import com.shop.member.domain.AccountRows.MemberState;
import com.shop.member.domain.AccountRows.Write;
import com.shop.member.mapper.MemberAccountMapper;
import com.shop.notification.service.NotificationService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 회원 탈퇴 확정 MBR_WITHDRAWAL_BATCH (작업 6번, 앱 배치, 매일 03:00, 구현 IM-241 A, 외부 분석 판정 IM-242 A).
 * 회원 1명 = 트랜잭션 1개. 정책명세 탈퇴 확정 조 1차 항(1~7, 12)을 한 트랜잭션에서 처리한다:
 * ① 회원 행 잠금 뒤 예정 시각이 지난 유예 회원만 조건부 UPDATE로 비식별화(CI 해시 → 재가입 판별 해시, 실명·생년월일·최근 이용 일시 NULL,
 *    기타 내용·철회 안내 일시 NULL, 재가입 신규 혜택 제한 만료일 = 확정일 + 6개월, 외부 분석 삭제 상태)
 * ② 상태 이력 ③ 회원 상세 → 로그인 계정 → 토큰 행 → 기기 행 삭제 ④ 알림 대기 행 취소·끝난 행 수신처 해시 NULL (C-262).
 * 외부 분석: 국외 이전 동의 이력이 한 번도 없으면 외부 전송 없음 + 식별값 NULL, 있으면 요청 대기(식별값 유지). 요청 대기 행을 처리하는
 * 업체 어댑터·재시도 배치는 분석 업체 계약 때 (IM-242 A). 동의 행·가입 유입 경로는 남긴다 (28-1).
 */
@Service
public class MemberWithdrawalBatchService {

    public static final String JOB = "MBR_WITHDRAWAL_BATCH";

    private final BatchRunner runner;
    private final MemberAccountMapper mapper;
    private final StatusHistory history;
    private final NotificationService notifications;
    private final MemberProperties props;
    private final TransactionTemplate tx;

    public MemberWithdrawalBatchService(BatchRunner runner, MemberAccountMapper mapper, StatusHistory history,
                                        NotificationService notifications, MemberProperties props, PlatformTransactionManager tm) {
        this.runner = runner;
        this.mapper = mapper;
        this.history = history;
        this.notifications = notifications;
        this.props = props;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.mbr-withdrawal-batch:0 0 3 * * *}", zone = "Asia/Seoul")
    public BatchRunRow confirmWithdrawals() {
        return runner.run(JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findWithdrawalTargets(ctx.now(), after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "MEMBER:" + id, id -> tx.execute(s -> {
                    Outcome o = confirmOne(id, ctx.now());
                    if (o == Outcome.SUCCESS) ctx.count("withdrawn");
                    return o;
                }));
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
        });
    }

    private Outcome confirmOne(long memberId, LocalDateTime now) {
        MemberState m = mapper.lockMember(memberId);
        if (m == null || !"WITHDRAWAL_PENDING".equals(m.memberStatusCd) || m.withdrawalScheduledAt.isAfter(now)) return Outcome.SKIPPED;
        boolean transferred = mapper.countAnalyticsTransferConsent(memberId) > 0;
        Write w = Write.of(memberId, now);
        w.rejoinRestrictionEndDt = now.toLocalDate().plusMonths(props.rejoinBenefitRestrictionMonths());
        w.analyticsStatusCd = transferred ? "PENDING" : "NOT_TRANSFERRED";
        w.clearAnalyticsId = !transferred;
        if (mapper.confirmWithdrawal(w) != 1) return Outcome.SKIPPED;   // 같은 순간 철회가 먼저 커밋됨 (C-138)
        history.record(MemberAccountService.MEMBER, memberId, MemberAccountService.STATUS, "WITHDRAWAL_PENDING", "WITHDRAWN", "탈퇴 확정 배치", now);
        mapper.deleteDetail(memberId);
        mapper.deleteLoginAccounts(memberId);
        mapper.deleteTokens(memberId);
        mapper.deleteDevices(memberId);
        notifications.forgetMember(memberId);
        return Outcome.SUCCESS;
    }
}
