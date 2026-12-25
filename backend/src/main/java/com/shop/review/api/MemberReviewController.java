package com.shop.review.api;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.review.service.ReviewBodyInfoService;
import com.shop.review.service.ReviewQueryService;
import com.shop.review.service.ReviewQueryService.*;
import com.shop.review.service.ReviewReportService;
import com.shop.review.service.ReviewHelpfulService;
import com.shop.review.service.ReviewObjectionService;
import com.shop.review.service.ReviewSubmitService;
import com.shop.review.service.ReviewWriteService;
import com.shop.review.service.ReviewWriteService.Input;
import jakarta.servlet.http.HttpServletRequest;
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

    public record NewPhoto(Boolean marketingUse) {}
    public record ReviewBody(Integer rating, String sizeFeedback, Map<String, String> detailRatings, String body, Integer rowVersion, List<Long> keepMediaIds,
                             List<NewPhoto> newPhotos, ReviewBodyInfoService.Given bodyInfo) {
        Input input(SalesChannel channel, HttpServletRequest req) {
            return new Input(rating == null ? 0 : rating, sizeFeedback, detailRatings, body,
                    newPhotos == null ? List.of() : newPhotos.stream().map(n -> n != null && Boolean.TRUE.equals(n.marketingUse())).toList(),
                    bodyInfo, channel == null ? null : channel.name(), req.getRemoteAddr());
        }
    }
    public record ReportBody(String target, Long mediaId, String reason, String detail) {}
    public record ObjectionBody(Long mediaId, String content) {}
    public record ConsentBody(boolean consent) {}

    private final ReviewSubmitService submits;
    private final ReviewObjectionService objections;
    private final ReviewHelpfulService helpful;
    private final ReviewWriteService writes;
    private final ReviewReportService reports;
    private final ReviewQueryService queries;
    private final ReviewBodyInfoService bodies;

    public MemberReviewController(ReviewHelpfulService helpful, ReviewObjectionService objections, ReviewSubmitService submits, ReviewWriteService writes, ReviewReportService reports, ReviewQueryService queries, ReviewBodyInfoService bodies) {
        this.bodies = bodies;
        this.submits = submits;
        this.objections = objections;
        this.helpful = helpful;
        this.writes = writes;
        this.reports = reports;
        this.queries = queries;
    }

    @GetMapping("/api/members/me/reviews/writable")
    public WritablePage writable(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String orderNo,
                                 @RequestParam(required = false) String orderItemNo, @RequestParam(required = false) String cursor) {
        return queries.writable(id(jwt), orderNo, orderItemNo, cursor);
    }

    @GetMapping("/api/members/me/reviews")
    public MyPage mine(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String cursor) {
        return queries.mine(id(jwt), cursor);
    }

    @GetMapping("/api/members/me/reviews/{reviewId}")
    public MyReview one(@AuthenticationPrincipal Jwt jwt, @PathVariable long reviewId) {
        return queries.mineOne(id(jwt), reviewId);
    }

    @PostMapping(value = "/api/members/orders/{orderNo}/items/{orderItemNo}/review", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<MyReview> write(@AuthenticationPrincipal Jwt jwt, @PathVariable String orderNo, @PathVariable String orderItemNo,
                                          @RequestPart("review") ReviewBody body, @RequestPart(value = "photos", required = false) List<MultipartFile> photos,
                                          @RequestHeader(value = SalesChannel.HEADER, required = false) SalesChannel channel, HttpServletRequest req) {
        long reviewId = submits.write(id(jwt), orderNo, orderItemNo, body.input(channel, req), files(photos));
        return ResponseEntity.status(HttpStatus.CREATED).body(queries.mineOne(id(jwt), reviewId));
    }

    @PutMapping(value = "/api/members/me/reviews/{reviewId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public MyReview edit(@AuthenticationPrincipal Jwt jwt, @PathVariable long reviewId, @RequestPart("review") ReviewBody body,
                         @RequestPart(value = "photos", required = false) List<MultipartFile> photos,
                                          @RequestHeader(value = SalesChannel.HEADER, required = false) SalesChannel channel, HttpServletRequest req) {
        if (body.rowVersion() == null) throw new BusinessException(ErrorCode.INVALID_REQUEST, "화면에서 본 rowVersion이 필요합니다.");
        submits.edit(id(jwt), reviewId, body.rowVersion(), body.input(channel, req), body.keepMediaIds(), files(photos));
        return queries.mineOne(id(jwt), reviewId);
    }

    @DeleteMapping("/api/members/me/reviews/{reviewId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long reviewId) {
        submits.delete(id(jwt), reviewId);
    }

    /** 이 상품평에서만 키와 평소 사이즈를 지운다. 동의는 그대로다 */
    @DeleteMapping("/api/members/me/reviews/{reviewId}/body-info")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeBodyInfo(@AuthenticationPrincipal Jwt jwt, @PathVariable long reviewId) {
        bodies.remove(id(jwt), reviewId);
    }

    /** 숨긴 상품평이나 사진의 이의. 권리침해로 가린 것이면 재게시 요청 */
    @PostMapping("/api/members/me/reviews/{reviewId}/objection")
    public MyReview object(@AuthenticationPrincipal Jwt jwt, @PathVariable long reviewId, @RequestBody ObjectionBody body) {
        objections.object(id(jwt), reviewId, body.mediaId(), body.content());
        return queries.mineOne(id(jwt), reviewId);
    }

    @PutMapping("/api/members/me/reviews/{reviewId}/media/{mediaId}/marketing-consent")
    public MyReview marketing(@AuthenticationPrincipal Jwt jwt, @PathVariable long reviewId, @PathVariable long mediaId, @RequestBody ConsentBody body) {
        writes.marketingConsent(id(jwt), reviewId, mediaId, body.consent());
        return queries.mineOne(id(jwt), reviewId);
    }

    /** 도움돼요를 누르거나(PUT) 뗀다(DELETE). 수는 1분 안에 바뀐다 */
    @PutMapping("/api/members/reviews/{reviewId}/helpful")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void helpful(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable long reviewId) {
        helpful.react(id(jwt), reviewId, true, channel);
    }

    @DeleteMapping("/api/members/reviews/{reviewId}/helpful")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void notHelpful(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable long reviewId) {
        helpful.react(id(jwt), reviewId, false, channel);
    }

    @PostMapping("/api/members/reviews/{reviewId}/reports")
    @ResponseStatus(HttpStatus.CREATED)
    public void report(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable long reviewId, @RequestBody ReportBody body) {
        reports.report(id(jwt), reviewId, body.target(), body.mediaId(), body.reason(), body.detail(), channel);
    }

    @DeleteMapping("/api/members/reviews/{reviewId}/reports")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancelReport(@AuthenticationPrincipal Jwt jwt, @PathVariable long reviewId, @RequestParam String target, @RequestParam(required = false) Long mediaId) {
        reports.cancel(id(jwt), reviewId, target, mediaId);
    }

    @GetMapping("/api/members/me/review-reactions")
    public List<ReactionView> reactions(@AuthenticationPrincipal Jwt jwt, @RequestParam List<Long> reviewIds) {
        return queries.reactions(id(jwt), reviewIds);
    }

    private static List<MultipartFile> files(List<MultipartFile> photos) {
        return photos == null ? List.of() : photos;
    }

    private static long id(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
