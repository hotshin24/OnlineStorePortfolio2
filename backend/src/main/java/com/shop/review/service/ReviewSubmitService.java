package com.shop.review.service;

import com.shop.review.domain.ReviewRows.Media;
import com.shop.review.service.ReviewWriteService.Input;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 사진이 든 상품평 저장의 순서: 받을 수 있는지 먼저 보기 → 사진 검사와 파일 저장(트랜잭션 밖) → DB 저장(한 트랜잭션) → 뺀 사진 파기.
 * DB 저장이 되돌려지면 새 파일을 지운다. 글만 저장되고 사진이 빠지는 일은 없다.
 */
@Service
public class ReviewSubmitService {

    private final ReviewWriteService writes;
    private final ReviewPhotoStore photos;
    private final Clock clock;

    public ReviewSubmitService(ReviewWriteService writes, ReviewPhotoStore photos, Clock clock) {
        this.writes = writes;
        this.photos = photos;
        this.clock = clock;
    }

    public long write(long memberId, String orderNo, String orderItemNo, Input in, List<MultipartFile> files) {
        writes.precheckWrite(memberId, orderNo, orderItemNo, in);
        List<Media> saved = photos.save(files);
        try {
            return writes.write(memberId, orderNo, orderItemNo, in, saved);
        } catch (RuntimeException e) {
            photos.discard(saved);
            throw e;
        }
    }

    public void edit(long memberId, long reviewId, int rowVersion, Input in, List<Long> keepMediaIds, List<MultipartFile> files) {
        writes.precheckEdit(memberId, reviewId, rowVersion, in);
        List<Media> saved = photos.save(files);
        try {
            writes.edit(memberId, reviewId, rowVersion, in, keepMediaIds, saved);
        } catch (RuntimeException e) {
            photos.discard(saved);
            throw e;
        }
        photos.purge(LocalDateTime.now(clock), reviewId, 100);
    }

    public void delete(long memberId, long reviewId) {
        writes.delete(memberId, reviewId);
        photos.purge(LocalDateTime.now(clock), reviewId, 100);
    }
}
