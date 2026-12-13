package com.shop.admin.service;

import com.shop.admin.AdminProperties;
import com.shop.admin.domain.AdminAccountRows.Hist;
import com.shop.admin.domain.AdminAccountRows.User;
import com.shop.admin.domain.AdminSessionRow;
import com.shop.admin.mapper.AdminAccountMapper;
import com.shop.admin.mapper.AdminMapper;
import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 관리자 장기 미사용 잠금 SYS_ADMIN_INACTIVE_LOCK (매일 03:00, 앱 배치, AD-6 A, IM-209 A).
 * 사용 중 계정 중 마지막 로그인(없으면 발급)과 마지막 상태 변경이 모두 정책값보다 오래된 계정을 잠근다(사유 장기 미사용).
 * 상태 변경 일시를 함께 보는 것은 해제 직후 다음 날 다시 잠기지 않게 하려는 반영 해석이다.
 * 계정 1개 = 트랜잭션 1개: 계정 행 잠금 → 조건부 UPDATE → 열린 세션 종료 → 권한 변경 이력(처리 관리자 NULL).
 */
@Service
public class AdminInactiveLockService {

    public static final String JOB = "SYS_ADMIN_INACTIVE_LOCK";

    private final BatchRunner runner;
    private final AdminAccountMapper mapper;
    private final AdminMapper auth;
    private final AdminProperties props;
    private final TransactionTemplate tx;

    public AdminInactiveLockService(BatchRunner runner, AdminAccountMapper mapper, AdminMapper auth, AdminProperties props, PlatformTransactionManager tm) {
        this.runner = runner;
        this.mapper = mapper;
        this.auth = auth;
        this.props = props;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.sys-admin-inactive-lock:0 0 3 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow lockInactive() {
        return runner.run(JOB, ctx -> {
            LocalDateTime before = ctx.now().minus(props.longInactiveLockPeriod());
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findInactiveTargets(before, after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "ADMIN_USER:" + id, id -> tx.execute(s -> {
                    LocalDateTime now = ctx.now();
                    User u = mapper.lockUser(id);
                    User w = new User();
                    w.adminUserId = id;
                    w.statusChangedAt = now;
                    if (u == null || mapper.lockInactive(w, before) != 1) return Outcome.SKIPPED;
                    auth.endOpenSessions(id, "ACCOUNT_DEACTIVATED", now, new AdminSessionRow());
                    Hist h = new Hist();
                    h.permissionChangeTypeCd = "ACCOUNT_LOCKED";
                    h.processedAt = now;
                    h.targetAdminUserId = id;
                    h.beforeValueJson = "{\"ADMIN_USER_STATUS_CD\": \"ACTIVE\"}";
                    h.afterValueJson = "{\"ADMIN_USER_STATUS_CD\": \"LOCKED\", \"LOCK_REASON_CD\": \"LONG_INACTIVE\"}";
                    h.permissionChangeReasonCd = "LONG_INACTIVE";
                    mapper.insertHist(h);
                    ctx.count("locked");
                    return Outcome.SUCCESS;
                }));
                after = ids.getLast();
                if (ids.size() < ctx.pageSize()) break;
            }
        });
    }
}
