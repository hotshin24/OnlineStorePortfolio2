package com.shop.ops;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 저장 용량 하루 기록 (배치 BT-81, 구현 IM-1056, 사용자 답 용량-1 A). 하루 한 번 크기를 읽어 실행 결과 칸에 담는다. 새 테이블은 없고 아무것도 지우지 않는다.
 * DB와 바깥을 따로 센다: 하나를 재지 못해도 다른 것은 남고, 실행은 일부 실패로 끝나 빠진 것이 배치 화면에 보인다.
 */
@Service
public class StorageRecordService {

    public static final String JOB = "SYS_STORAGE_DAILY_RECORD";

    private final BatchRunner runner;
    private final StorageService storage;
    private final StorageOutside outside;

    public StorageRecordService(BatchRunner runner, StorageService storage, StorageOutside outside) {
        this.runner = runner;
        this.storage = storage;
        this.outside = outside;
    }

    @Scheduled(cron = "${shop.batch.schedule.sys-storage-daily-record:0 40 6 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow record() {
        return runner.run(JOB, ctx -> ctx.each(outside.homeOn() ? List.of("DATABASE", "OUTSIDE", "HOME") : List.of("DATABASE", "OUTSIDE"), k -> k,
                k -> "DATABASE".equals(k) ? database(ctx) : outside(ctx, "HOME".equals(k) ? outside.readHome() : outside.read())));
    }

    private BatchRunner.Outcome database(BatchRunner.BatchContext ctx) {
        List<StorageService.Size> tables = storage.sizesNow();
        if (tables == null) return BatchRunner.Outcome.failed("DB_READ_FAILED");
        for (StorageService.Size d : StorageService.byDomain(tables)) ctx.note("domains", item("domain", d.domain().name(), "bytes", d.totalBytes(), "estimatedRows", d.estimatedRows()));
        for (StorageService.Size t : tables) ctx.note("tables", item("name", t.name(), "bytes", t.totalBytes()));
        return BatchRunner.Outcome.SUCCESS;
    }

    /** 수집을 켜지 않았으면 건너뛰고, 멈췄거나 깨졌으면 옛 값을 오늘 것으로 적지 않고 실패로 남긴다 */
    private static BatchRunner.Outcome outside(BatchRunner.BatchContext ctx, StorageOutside.View v) {
        if (v.state() == StorageOutside.State.OFF) return BatchRunner.Outcome.SKIPPED;
        if (v.state() != StorageOutside.State.OK) return BatchRunner.Outcome.failed("COLLECT_" + v.state());
        if (v.disks() != null) for (StorageOutside.Disk d : v.disks()) if (d.available()) ctx.note("disks", item("code", d.code(), "usedBytes", d.totalBytes() - d.freeBytes(), "totalBytes", d.totalBytes()));
        if (v.files() != null) for (StorageOutside.Files f : v.files()) if (f.available())
            ctx.note("files", item("db", f.db(), "tables", f.tables(), "binlog", f.binlog(), "redo", f.redo(), "undo", f.undo(), "temp", f.temp(), "system", f.system()));
        return BatchRunner.Outcome.SUCCESS;
    }

    private static Map<String, Object> item(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }
}
