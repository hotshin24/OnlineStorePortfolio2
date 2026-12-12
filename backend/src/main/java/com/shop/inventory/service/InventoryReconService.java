package com.shop.inventory.service;

import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.DailyChecks;
import com.shop.common.persistence.IdRow;
import com.shop.inventory.mapper.InventoryCheckMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * 재고 대사 INV_RECON (매일 01:00). 1차는 재고 매일 검증 규칙 3개만 돌린다 (구현 IM-249 A): 피킹 결품 실사 조정 기준 초과 사후 확인(IC-521 A),
 * 재고 등급 기준 묶음(IC-449 A, IC-453 C), 같은 등급 적용 기간 겹침(IC-314 B). 대사 실행 행 INV_RECONCILIATION_RUN과 현재고 ↔ 원장 대사는 뒤로.
 * 기준 초과 원장은 그 재고 예외 처리 내용에 사후 확인 문구를 한 번 덧붙인다 (IM-251 A).
 */
@Service
public class InventoryReconService {

    public static final String JOB = "INV_RECON";
    public static final String PICK_RULE = "PICK_SHORTAGE_OVER_THRESHOLD";
    public static final List<String> RULES = List.of(PICK_RULE, "GRADE_STANDARD_SET", "GRADE_STANDARD_OVERLAP");

    private final BatchRunner runner;
    private final DailyChecks checks;
    private final InventoryCheckMapper mapper;
    private final TransactionTemplate tx;

    public InventoryReconService(BatchRunner runner, DailyChecks checks, InventoryCheckMapper mapper, PlatformTransactionManager tm) {
        this.runner = runner;
        this.checks = checks;
        this.mapper = mapper;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.inv-recon:0 0 1 * * *}", zone = "Asia/Seoul")
    public BatchRunRow recon() {
        return runner.run(JOB, ctx -> checks.run(ctx, JOB, "재고 매일 검증", RULES, mapper::countCheck, mapper::check, this::mark));
    }

    int mark(String rule) {
        if (!PICK_RULE.equals(rule)) return 0;
        Integer n = tx.execute(s -> {
            int c = 0;
            for (String k : mapper.allKeys(rule)) c += mapper.markPickShortageOver(new IdRow(Long.parseLong(k.substring(k.indexOf(':') + 1))));
            return c;
        });
        return n == null ? 0 : n;
    }
}
