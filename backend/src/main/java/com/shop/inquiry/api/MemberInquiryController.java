package com.shop.inquiry.api;

import com.shop.common.web.SalesChannel;
import com.shop.inquiry.service.InquiryEvaluationService;
import com.shop.inquiry.service.InquiryQueryService;
import com.shop.inquiry.service.InquiryQueryService.Options;
import com.shop.inquiry.service.InquiryQueryService.Page;
import com.shop.inquiry.service.InquiryService;
import com.shop.inquiry.service.InquiryService.Input;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/** 회원의 1:1 문의. 남의 문의는 없는 문의와 같은 404다 */
@RestController
@RequestMapping("/api/members/me/inquiries")
public class MemberInquiryController {

    public record MessageBody(String body) {}
    public record RatingBody(Integer score, String comment) {}

    private final InquiryService inquiries;
    private final InquiryQueryService queries;
    private final InquiryEvaluationService evaluations;

    public MemberInquiryController(InquiryService inquiries, InquiryQueryService queries, InquiryEvaluationService evaluations) {
        this.inquiries = inquiries;
        this.queries = queries;
        this.evaluations = evaluations;
    }

    @GetMapping("/options")
    public Options options() {
        return queries.options();
    }

    @GetMapping
    public Page list(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String cursor) {
        return queries.mine(id(jwt), cursor);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> open(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestPart("inquiry") Input body,
                                                    @RequestPart(value = "photos", required = false) List<MultipartFile> photos) {
        String no = inquiries.open(id(jwt), body, photos, channel);
        return ResponseEntity.status(HttpStatus.CREATED).body(queries.mineOne(id(jwt), no));
    }

    @GetMapping("/summary")
    public Map<String, Object> summary(@AuthenticationPrincipal Jwt jwt) {
        return queries.summary(id(jwt));
    }

    /** 열어 둔 화면이 몇 초마다 부른다 (CL-226 A). 실시간 채팅이 아니다 */
    @GetMapping("/{inquiryNo}/version")
    public ResponseEntity<InquiryQueryService.Version> version(@AuthenticationPrincipal Jwt jwt, @PathVariable String inquiryNo) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queries.version(id(jwt), inquiryNo));
    }

    @GetMapping("/{inquiryNo}")
    public Map<String, Object> one(@AuthenticationPrincipal Jwt jwt, @PathVariable String inquiryNo) {
        return queries.mineOne(id(jwt), inquiryNo);
    }

    @PostMapping(value = "/{inquiryNo}/messages", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> reply(@AuthenticationPrincipal Jwt jwt, @PathVariable String inquiryNo, @RequestPart("message") MessageBody body,
                                                     @RequestPart(value = "photos", required = false) List<MultipartFile> photos) {
        inquiries.reply(id(jwt), inquiryNo, body.body(), photos);
        return ResponseEntity.status(HttpStatus.CREATED).body(queries.mineOne(id(jwt), inquiryNo));
    }

    @PostMapping("/{inquiryNo}/withdraw")
    public Map<String, Object> withdraw(@AuthenticationPrincipal Jwt jwt, @PathVariable String inquiryNo) {
        inquiries.withdraw(id(jwt), inquiryNo);
        return queries.mineOne(id(jwt), inquiryNo);
    }

    /** 상담 만족도. 문의마다 한 번, 끝난 뒤 7일 안 (CL-224 A) */
    @PostMapping("/{inquiryNo}/satisfaction")
    public Map<String, Object> rate(@AuthenticationPrincipal Jwt jwt, @PathVariable String inquiryNo, @RequestBody RatingBody b) {
        evaluations.submit(id(jwt), inquiryNo, b.score(), b.comment());
        return queries.mineOne(id(jwt), inquiryNo);
    }

    @GetMapping("/{inquiryNo}/attachments/{attachmentId}")
    public ResponseEntity<byte[]> photo(@AuthenticationPrincipal Jwt jwt, @PathVariable String inquiryNo, @PathVariable long attachmentId) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff").header("Content-Disposition", "inline")
                .body(queries.myFile(id(jwt), inquiryNo, attachmentId));
    }

    static long id(Jwt jwt) {
        return Long.parseLong(jwt.getSubject());
    }
}
