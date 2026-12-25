package com.shop.supply.service;

import com.shop.batch.BatchAlerts;
import com.shop.batch.BatchJob;
import com.shop.batch.BatchMapper;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.supply.domain.SupplyLedgerRow;
import com.shop.supply.domain.SupplyStockRow;
import com.shop.supply.mapper.SupplyMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 포장재 하루 차감 (창고 WC-166 B, 재고 IC-527 A, IC-529 A). 매일 00:30에 어제 창고를 떠난 박스를 창고와 규격마다 세어, 그 규격으로 사용 중인 품목의 현재고에서 뺀다.
 * 키 PACK:{사용 일자}:{현재고 ID}라 다시 돌려도 한 번만 뺀다. 재고가 모자라면 0까지만 빼고, 모자란 수량을 사유와 알림에 남긴다. 없는 수량을 만들지 않고 실사로 맞춘다.
 * 그 규격의 품목이나 현재고가 없으면 빼지 않고 알린다.
 */
@Service
public class PackagingDeductService {

    public static final String JOB = "SCM_PACKAGING_DEDUCT";

    private final BatchRunner runner;
    private final SupplyMapper mapper;
    private final SupplyStockService stocks;
    private final BatchAlerts alerts;
    private final BatchMapper jobs;
    private final TransactionTemplate tx;

    public PackagingDeductService(BatchRunner runner, SupplyMapper mapper, SupplyStockService stocks, BatchAlerts alerts, BatchMapper jobs, PlatformTransactionManager tm) {
        this.runner = runner;
        this.mapper = mapper;
        this.stocks = stocks;
        this.alerts = alerts;
        this.jobs = jobs;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.scm-packaging-deduct:0 30 0 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow deduct() {
        return runner.run(JOB, this::run);
    }

    private void run(BatchContext ctx) {
        LocalDate day = ctx.now().toLocalDate().minusDays(1);
        ctx.each(mapper.findBoxUse(day.atStartOfDay(), day.plusDays(1).atStartOfDay()), u -> u.warehouseId + ":" + u.boxSizeCd, u -> tx.execute(s -> one(ctx, u, day)));
    }

    private Outcome one(BatchContext ctx, SupplyMapper.BoxUse u, LocalDate day) {
        Long item = mapper.findActiveBoxItemId(u.boxSizeCd);
        Long id = item == null ? null : mapper.findStockId(u.warehouseId, item);
        if (id == null) {
            shortage(ctx, u, day, u.cnt, item == null ? "사용 중인 품목이 없음" : "이 창고에 현재고가 없음");
            return Outcome.SUCCESS;
        }
        SupplyStockRow st = mapper.lockStock(id);   // 실사와 겹치면 줄을 선다
        String key = "PACK:" + day + ":" + id;
        if (mapper.existsKey(key)) return Outcome.SKIPPED;
        int n = Math.min(st.normalQty, u.cnt);
        if (n > 0) {
            SupplyLedgerRow l = SupplyStockService.ledger(id, "PACKAGING_USE", key, day, -n);
            if (n < u.cnt) l.reasonNoteCn = "박스 " + u.cnt + "개를 썼지만 재고가 " + n + "개뿐이라 " + (u.cnt - n) + "개를 빼지 못함";
            stocks.post(st, l, ctx.now(), null);
        }
        if (n < u.cnt) shortage(ctx, u, day, u.cnt - n, "재고가 모자람");
        return Outcome.SUCCESS;
    }

    private void shortage(BatchContext ctx, SupplyMapper.BoxUse u, LocalDate day, int qty, String why) {
        ctx.note("shortages", Map.of("warehouseId", u.warehouseId, "boxSizeCd", u.boxSizeCd, "qty", qty, "reason", why));
        var job = jobs.findJob(JOB);
        alerts.send(job.batchJobId, JOB, BatchAlerts.CHECK_VIOLATION, day + ":" + u.warehouseId + ":" + u.boxSizeCd, ctx.runId(),
                "포장재 부족: 창고 " + u.warehouseId + " " + u.boxSizeCd + " " + qty + "개, " + why);
    }
}
