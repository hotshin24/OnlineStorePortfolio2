package com.shop.review.api;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.review.service.ReviewQueryService;
import com.shop.review.service.ReviewQueryService.*;
import com.shop.review.service.ReviewReportService;
import com.shop.review.service.ReviewWriteService;
import com.shop.review.service.ReviewWriteService.Input;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/** 고객의 상품평 쓰기와 신고. 탈퇴 유예 회원은 /api/members/** 의 공통 검사가 막는다 */
@RestController
public class MemberReviewController {

    public record ReviewBody(Integer rating, String sizeFeedback, String body, Integer rowVersion) {
        Input input() {
            return new Input(rating == null ? 0 : rating, sizeFeedback, body);
        }
    }
    public record ReportBody(String target, String reason, String detail) {}

    private final ReviewWriteService writes;
    private final ReviewReportService reports;
    private final ReviewQueryService queries;

    public MemberReviewController(ReviewWriteService writes, ReviewReportService reports, ReviewQueryService queries) {
        this.writes = writes;
        this.reports = reports;
        this.queries = queries;
    }

    @GetMapping("/api/members/me/reviews/writable")
    public WritablePage writable(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String cursor) {
        return queries.writable(id(jwt), cursor);
    }

    @GetMapping("/api/members/me/reviews")
    public MyPage mine(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String cursor) {
        return queries.mine(id(jwt), cursor);
    }

    @PostMapping(value = "/api/members/orders/{orderNo}/items/{orderItemNo}/review", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<MyReview> write(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo, @PathVariable String orderItemNo,
                                          @RequestPart("review") ReviewBody body, @RequestPart(value = "photos", required = false) List<MultipartFile> photos) {
        noPhotos(photos);
        long reviewId = writes.write(id(jwt), orderNo, orderItemNo, body.input());
        return ResponseEntity.status(HttpStatus.CREATED).body(queries.mineOne(id(jwt), reviewId));
    }

    @PutMapping(value = "/api/members/me/reviews/{reviewId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public MyReview edit(@AuthenticationPrincipal Jwt jwt, @PathVariable long reviewId, @RequestPart("review") ReviewBody body,
                         @RequestPart(value = "photos", required = false) List<MultipartFile> photos) {
        noPhotos(photos);
        if (body.rowVersion() == null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "화면에서 본 rowVersion이 필요합니다.");
        writes.edit(id(jwt), reviewId, body.rowVersion(), body.input());
        return queries.mineOne(id(jwt), reviewId);
    }

    @DeleteMapping("/api/members/me/reviews/{reviewId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long reviewId) {
        writes.delete(id(jwt), reviewId);
    }

    @PostMapping("/api/members/reviews/{reviewId}/reports")
    @ResponseStatus(HttpStatus.CREATED)
    public void report(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable long reviewId, @RequestBody ReportBody body) {
        reports.report(id(jwt), reviewId, body.target(), body.reason(), body.detail(), channel);
    }

    @GetMapping("/api/members/me/review-reactions")
    public List<ReactionView> reactions(@AuthenticationPrincipal Jwt jwt, @RequestParam List<Long> reviewIds) {
        return queries.reactions(id(jwt), reviewIds);
    }

    /** 사진은 검사 방법(PM-418)이 정해진 뒤에 연다. 조용히 버리면 고객은 올라간 줄 안다 */
    private static void noPhotos(List<MultipartFile> photos) {
        if (photos != null && !photos.isEmpty())
            throw new BusinessException(ErrorCode.REVIEW_PHOTO_INVALID, "지금은 사진을 올릴 수 없습니다.", Map.of("reason", "NOT_OPEN"));
    }

    private static long id(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
