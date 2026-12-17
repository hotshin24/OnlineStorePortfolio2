package com.shop.product.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.product.domain.DisplayAudit;
import com.shop.product.mapper.ProductRetentionMapper;
import com.shop.product.media.MediaStorage;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

/**
 * 상품 보관 정리 PRD_RETENTION_PURGE (매일 04:35, 구현 IM-746 A, 배치 BT-77 A). 행 1개 = 트랜잭션 1개, 실패한 행만 되돌리고 다음 날 다시 한다.
 * <ul>
 *   <li>① 표시 내용 이력: 최소 보존 일시가 지난 행을 오래된 것부터, 그 행 대상 상태 이력과 함께 (PC-204 A, SY-75 A). 남아 있는 앞 버전(보존 연장)이
 *       다음 버전으로 가리키는 행은 건너뛴다 (PC-200 A).</li>
 *   <li>② 삭제한 사진·영상: 파일 보존 일시가 지난 논리 삭제 행. 행을 잠그고 파일을 먼저 지운 뒤 행을 지운다 (IM-747 A). 파일이 이미 없으면 성공으로 본다.
 *       교체본의 "교체 대상" 칸과 세트 구성의 미리보기 칸은 비우고 지운다 (IM-748 B, PC-358 B). 편집본이 가리키는 원본은 남긴다 (PC-179 A).
 *       번호가 큰 것부터 지워 편집본이 원본보다 먼저 지워진다.</li>
 * </ul>
 */
@Service
public class ProductRetentionService {

    public static final String JOB = "PRD_RETENTION_PURGE";

    private final BatchRunner runner;
    private final ProductRetentionMapper mapper;
    private final MediaStorage storage;
    private final TransactionTemplate tx;

    public ProductRetentionService(BatchRunner runner, ProductRetentionMapper mapper, MediaStorage storage, PlatformTransactionManager tm) {
        this.runner = runner;
        this.mapper = mapper;
        this.storage = storage;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.prd-retention-purge:0 35 4 * * *}", zone = "Asia/Seoul")
    @BatchJob(JOB)
    public BatchRunRow purge() {
        return runner.run(JOB, ctx -> {
            long after = 0;
            while (true) {
                List<Long> ids = mapper.findExpiredHists(ctx.now(), after, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "DISPLAY_HIST:" + id, id -> {
                    boolean done = Boolean.TRUE.equals(tx.execute(s -> deleteHist(id, ctx.now())));
                    ctx.count(done ? "display_hists" : "kept_display_hists");
                    return done ? Outcome.SUCCESS : Outcome.SKIPPED;
                });
                after = ids.getLast();
            }
            long before = Long.MAX_VALUE;
            while (true) {
                List<Long> ids = mapper.findExpiredMedia(ctx.now(), before, ctx.pageSize());
                if (ids.isEmpty()) break;
                ctx.each(ids, id -> "MEDIA:" + id, id -> {
                    boolean done = Boolean.TRUE.equals(tx.execute(s -> deleteMedia(id, ctx.now())));
                    ctx.count(done ? "media" : "kept_media");
                    return done ? Outcome.SUCCESS : Outcome.SKIPPED;
                });
                before = ids.getLast();
            }
        });
    }

    private boolean deleteHist(long id, java.time.LocalDateTime now) {
        Map<String, Object> h = mapper.lockExpiredHist(id, now);
        if (h == null || mapper.countHistReferrers(id) > 0) return false;
        deleteFile(h.get("CAPTURE_FILE_URL"));
        mapper.deleteHist(id);
        mapper.deleteHistStatus(id);
        return true;
    }

    private boolean deleteMedia(long id, java.time.LocalDateTime now) {
        Map<String, Object> m = mapper.lockExpiredMedia(id, now);
        if (m == null || mapper.countDerivatives(id) > 0) return false;
        for (String col : List.of("MEDIA_URL", "VIDEO_THUMBNAIL_URL", "VIDEO_CAPTION_URL")) {
            Object path = m.get(col);
            if (path != null && mapper.countOtherFileUsers(id, path.toString()) == 0) deleteFile(path);   // 같은 파일을 쓰는 다른 행이 있으면 파일은 둔다
        }
        mapper.clearReplaces(id, new DisplayAudit());
        mapper.clearSetPreviews(id, new DisplayAudit());
        mapper.deleteMedia(id);
        return true;
    }

    private void deleteFile(Object path) {
        if (path != null) storage.delete(path.toString());
    }
}
