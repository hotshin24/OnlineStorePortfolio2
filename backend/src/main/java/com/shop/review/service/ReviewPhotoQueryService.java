package com.shop.review.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.review.domain.ReviewRows;
import com.shop.review.domain.ReviewRows.Media;
import com.shop.review.domain.ReviewRows.Review;
import com.shop.review.mapper.ReviewMapper;
import org.springframework.stereotype.Service;

/** 사진 파일을 내줄 수 있는지 매번 지금 상태로 본다. 숨기거나 뺀 순간부터 주소를 알아도 열리지 않는다 */
@Service
public class ReviewPhotoQueryService {

    private final ReviewMapper mapper;
    private final ReviewPhotoStore store;

    public ReviewPhotoQueryService(ReviewMapper mapper, ReviewPhotoStore store) {
        this.mapper = mapper;
        this.store = store;
    }

    /** 누구나: 게시된 상품평의 게시된, 검사를 통과한 사진만 */
    public Media requirePublic(long reviewId, long mediaId) {
        Review r = mapper.find(reviewId);
        Media m = r == null || !ReviewRows.PUBLISHED.equals(r.reviewStatusCd) || r.memberId == null ? null : mapper.findOneMedia(reviewId, mediaId);
        if (m == null || !"PUBLISHED".equals(m.mediaDisplayStatusCd) || !"PASSED".equals(m.scanStatusCd)) throw notFound();
        return m;
    }

    /** 쓴 사람: 숨겨진 것도 보인다. 지운 상품평의 것은 보이지 않는다 */
    public Media requireOwn(long memberId, long reviewId, long mediaId) {
        Review r = ReviewWriteService.own(memberId, mapper.find(reviewId));
        Media m = ReviewRows.DELETED_BY_WRITER.equals(r.reviewStatusCd) ? null : mapper.findOneMedia(reviewId, mediaId);
        if (m == null) throw notFound();
        return m;
    }

    public byte[] read(Media m) {
        return store.read(m);
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.REVIEW_NOT_FOUND, "사진이 없습니다.");
    }
}
