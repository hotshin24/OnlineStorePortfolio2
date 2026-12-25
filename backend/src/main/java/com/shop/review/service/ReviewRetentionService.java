package com.shop.review.service;

import com.shop.batch.BatchJob;
import com.shop.batch.BatchRunRow;
import com.shop.batch.BatchRunner;
import com.shop.batch.BatchRunner.BatchContext;
import com.shop.batch.BatchRunner.Outcome;
import com.shop.review.domain.ReviewRows.Media;
import com.shop.review.mapper.ReviewJobMapper;
import com.shop.review.mapper.ReviewMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Function;

/**
 * 상품평 정리 PRM_REVIEW_PURGE (앱 배치 매일 03:50). 한 건의 실패가 나머지를 막지 않게 한 건씩 한다.
 * <ol>
 *   <li>파일 삭제 예정이 지난 사진: 뺀 것(실패해서 남은 것, 30일이 된 다툼 중인 것)과 숨긴 채 보관 기간이 지난 것 (PM-425 A, PM-434 A, PM-436 A)</li>
 *   <li>작성자가 지운 지 30일이 된 글을 비움 (PM-123 A)</li>
 *   <li>주문한 지 10년이 된 상품평의 사진. 10년 삭제(DB 작업)는 파일을 지울 수 없어 앞서 치운다 (PM-421 A)</li>
 * </ol>
 * 권리침해로 가린 것은 기한이 지나도 저절로 공개하거나 지우지 않는다 (PM-432 보류).
 */
@Service
public class ReviewRetentionService {

    public static final String JOB = "PRM_REVIEW_PURGE";
    private static final int YEARS = 10;   // 주문 10년 삭제와 같은 기간

    private final BatchRunner runner;
    private final ReviewMapper mapper;
    private final ReviewJobMapper jobs;
    private final ReviewPhotoStore photos;
    private final TransactionTemplate tx;

    public ReviewRetentionService(BatchRunner runner, ReviewMapper mapper, ReviewJobMapper jobs, ReviewPhotoStore photos, PlatformTransactionManager tm) {
        this.runner = runner;
        this.mapper = mapper;
        this.jobs = jobs;
        this.photos = photos;
        this.tx = new TransactionTemplate(tm);
    }

    @Scheduled(cron = "${shop.batch.schedule.prm-review-purge:0 50 3 * * *}")
    @BatchJob(JOB)
    public BatchRunRow purge() {
        return runner.run(JOB, ctx -> {
            LocalDateTime old = ctx.now().toLocalDate().minusYears(YEARS).atStartOfDay();
            each(ctx, "PHOTO:", after -> jobs.findDuePhotos(ctx.now(), after, ctx.pageSize()), id -> photo(ctx, id, false));
            each(ctx, "PHOTO_10Y:", after -> jobs.findOldPhotos(old, after, ctx.pageSize()), id -> photo(ctx, id, true));
            each(ctx, "CONTENT:", after -> jobs.findContentDue(ctx.now(), after, ctx.pageSize()), id -> tx.execute(s -> {
                mapper.lock(id);
                if (jobs.purgeContent(id, ctx.now()) == 0) return Outcome.SKIPPED;
                ctx.count("contents");
                return Outcome.SUCCESS;
            }));
        });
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

    /** 먼저 접근을 막고 커밋한 뒤 파일을 지운다. 파일이 지워져야 행을 지우므로 중간에 멈춰도 다음 날 다시 한다 */
    private Outcome photo(BatchContext ctx, long mediaId, boolean old) {
        Media m = tx.execute(s -> {
            Long reviewId = jobs.findReviewIdOfMedia(mediaId);
            if (reviewId == null) return null;
            mapper.lock(reviewId);
            Media found = mapper.findAnyMedia(reviewId, mediaId);
            if (found == null) return null;
            // 목록을 읽은 뒤 관리자가 다시 보였거나 이의가 들어와 예정이 비었으면 지우지 않는다
            if (!old && (found.fileDeleteDueAt == null || found.fileDeleteDueAt.isAfter(ctx.now()))) return null;
            if (!"REMOVED_BY_WRITER".equals(found.mediaDisplayStatusCd)) {   // 보관 기간이 지났거나 10년: 상태는 "없앰" 하나뿐이다
                found.fileDeleteDueAt = ctx.now();
                mapper.removeMedia(found);
                jobs.refreshPhotoYnById(reviewId);
            }
            jobs.closePhotoModeration(reviewId, mediaId, ctx.now());
            return found;
        });
        if (m == null) return Outcome.SKIPPED;
        photos.purge(ctx.now(), m.reviewId, 100);
        if (jobs.findReviewIdOfMedia(mediaId) != null) return Outcome.failed("FILE_DELETE_FAILED");
        ctx.count("photos");
        return Outcome.SUCCESS;
    }
}
