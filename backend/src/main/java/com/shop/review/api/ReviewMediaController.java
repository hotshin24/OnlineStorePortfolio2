package com.shop.review.api;

import com.shop.review.domain.ReviewRows.Media;
import com.shop.review.service.ReviewPhotoQueryService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.request.WebRequest;

/**
 * 상품평 사진. 브라우저가 가진 사본도 매번 서버에 물어보게 한다(no-cache + ETag): 숨기거나 지우면 다음 요청부터 404다.
 * 형식은 늘 image/jpeg로 고정하고 브라우저가 추측하지 못하게 한다(nosniff).
 */
@RestController
public class ReviewMediaController {

    private final ReviewPhotoQueryService photos;

    public ReviewMediaController(ReviewPhotoQueryService photos) {
        this.photos = photos;
    }

    @GetMapping("/api/reviews/{reviewId}/media/{mediaId}")
    public ResponseEntity<byte[]> open(@PathVariable long reviewId, @PathVariable long mediaId, WebRequest request) {
        return image(photos.requirePublic(reviewId, mediaId), CacheControl.noCache(), request);
    }

    @GetMapping("/api/members/me/reviews/{reviewId}/media/{mediaId}")
    public ResponseEntity<byte[]> mine(@AuthenticationPrincipal Jwt jwt, @PathVariable long reviewId, @PathVariable long mediaId, WebRequest request) {
        return image(photos.requireOwn(Long.parseLong(jwt.getSubject()), reviewId, mediaId), CacheControl.noStore(), request);
    }

    /** 파일은 저장한 뒤 바뀌지 않으므로 번호가 곧 내용의 버전이다 */
    private ResponseEntity<byte[]> image(Media m, CacheControl cache, WebRequest request) {
        String etag = "\"r" + m.reviewMediaId + "\"";
        if (request.checkNotModified(etag)) return null;
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(cache).eTag(etag).header("X-Content-Type-Options", "nosniff")
                .header("Content-Disposition", "inline").body(photos.read(m));
    }
}
