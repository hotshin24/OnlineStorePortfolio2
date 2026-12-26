package com.shop.inquiry.api;

import com.shop.common.web.SalesChannel;
import com.shop.inquiry.api.MemberInquiryController.MessageBody;
import com.shop.inquiry.service.*;
import com.shop.inquiry.service.GuestCodeService.Access;
import com.shop.inquiry.service.GuestCodeService.Issued;
import com.shop.inquiry.service.GuestInquiryService.Input;
import com.shop.inquiry.service.GuestTickets.Ticket;
import com.shop.inquiry.service.InquiryQueryService.GroupView;
import com.shop.inquiry.service.InquiryQueryService.Options;
import com.shop.inquiry.service.InquiryQueryService.TypeView;
import com.shop.inquiry.service.InquiryQueryService.Version;
import com.shop.member.api.IdentityVerificationController;
import com.shop.member.service.JoinTicketCodec;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 비회원의 1:1 문의 (CL-221 A). 접수와 다시 보기 모두 휴대폰을 확인한 뒤에만 되고, 다시 보기는 확인한 그 문의 하나만 연다.
 * 회원의 문의 번호를 넣어도 없는 문의와 같은 답이다. 쿠키는 이 경로에만 보내고 화면의 스크립트가 읽지 못한다.
 */
@RestController
@RequestMapping(GuestInquiryController.PATH)
public class GuestInquiryController {

    static final String PATH = "/api/inquiries/guest";
    /** 번호를 받겠다고 한 브라우저 */
    static final String CODE_COOKIE = "SHOP_GQ_CODE";
    /** 권리 요청(/api/privacy-requests)도 같은 번호를 쓴다 */
    static final String CODE_PATH = "/api";
    static final String ACCESS_COOKIE = "SHOP_GQ";

    public record CodeRequest(String purpose, String mobile, String inquiryNo) {}
    public record CodeView(String codeId, long expiresInSec, long resendInSec) {}
    public record OpenRequest(String inquiryNo, String codeId, String code) {}
    public record RecoveryRequest(String inquiryNo) {}
    public record Submitted(String inquiryNo) {}
    /** 회원의 options에 수집 안내의 버전을 더한 것 */
    public record GuestOptions(List<GroupView> groups, List<TypeView> types, int titleMax, int bodyMax, int photoMax, int photoMaxBytes, boolean pdfAllowed, int pdfPageMax, long requestMaxBytes, int reopenDays, int nameMax,
                               String agreementVersion) {}

    private final GuestCodeService codes;
    private final LegalRequestService legals;
    private final GuestInquiryService guests;
    private final InquiryService inquiries;
    private final InquiryQueryService queries;
    private final JoinTicketCodec identities;
    private final boolean secure;

    public GuestInquiryController(GuestCodeService codes, LegalRequestService legals, GuestInquiryService guests, InquiryService inquiries, InquiryQueryService queries, JoinTicketCodec identities,
                                  @Value("${shop.member.cookie-secure:true}") boolean secure) {
        this.codes = codes;
        this.legals = legals;
        this.guests = guests;
        this.inquiries = inquiries;
        this.queries = queries;
        this.identities = identities;
        this.secure = secure;
    }

    @GetMapping("/options")
    public GuestOptions options() {
        Options o = queries.guestOptions();
        return new GuestOptions(o.groups(), o.types(), o.titleMax(), o.bodyMax(), o.photoMax(), o.photoMaxBytes(), o.pdfAllowed(), o.pdfPageMax(), o.requestMaxBytes(), o.reopenDays(), GuestInquiryService.NAME_MAX, guests.noticeVersion());
    }

    /** 인증번호를 보낸다. 다시 보기(VIEW)는 맞는 문의가 없어도 같은 답과 같은 시간이고 문자만 가지 않는다 */
    @PostMapping("/codes")
    public ResponseEntity<CodeView> send(@RequestBody CodeRequest b, HttpServletRequest req) {
        Issued i = "VIEW".equals(b.purpose()) ? codes.sendForView(b.mobile(), b.inquiryNo(), req.getRemoteAddr()) : "SUBMIT".equals(b.purpose()) ? codes.sendForSubmit(b.mobile(), req.getRemoteAddr())
                : null;
        if (i == null) throw new com.shop.common.web.BusinessException(com.shop.common.web.ErrorCode.INQUIRY_INPUT_INVALID, "무엇을 위한 번호인지 확인해 주세요.");
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).header(HttpHeaders.SET_COOKIE, cookie(CODE_COOKIE, CODE_PATH, i.cookie(), Duration.ofSeconds(i.expiresInSec())))
                .body(new CodeView(i.codeId(), i.expiresInSec(), i.resendInSec()));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Submitted> submit(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestPart("inquiry") Input body, @RequestPart(value = "photos", required = false) List<MultipartFile> photos,
                                            @CookieValue(value = CODE_COOKIE, required = false) String cookie, HttpServletRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(new Submitted(guests.submit(body, photos, channel, cookie, req.getRemoteAddr())));
    }

    // ---------------------------------------------------------------- 다시 보기

    @PostMapping("/access")
    public ResponseEntity<Void> open(@RequestBody OpenRequest b, @CookieValue(value = CODE_COOKIE, required = false) String cookie, HttpServletRequest req) {
        return opened(codes.open(cookie, b.inquiryNo(), b.codeId(), b.code(), req.getRemoteAddr()), CODE_COOKIE, CODE_PATH);
    }

    /** 잠겼거나 문자를 다 쓴 주인이 본인인증(목적 GUEST_INQUIRY_RECOVERY)으로 연다 */
    @PostMapping("/access/recovery")
    public ResponseEntity<Void> recover(@RequestBody RecoveryRequest b, @CookieValue(value = IdentityVerificationController.GUEST_COOKIE, required = false) String cookie, HttpServletRequest req) {
        return opened(codes.recover(cookie == null ? null : identities.decodeIdentity(cookie), b.inquiryNo(), req.getRemoteAddr()), IdentityVerificationController.GUEST_COOKIE,
                IdentityVerificationController.GUEST_PATH);
    }

    @DeleteMapping("/access")
    public ResponseEntity<Void> close() {
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie(ACCESS_COOKIE, PATH, "", Duration.ZERO)).build();
    }

    private ResponseEntity<Void> opened(Access a, String used, String usedPath) {
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).header(HttpHeaders.SET_COOKIE, cookie(ACCESS_COOKIE, PATH, a.cookie(), a.valid()), cookie(used, usedPath, "", Duration.ZERO)).build();
    }

    // ---------------------------------------------------------------- 연 문의 하나. 번호를 주소에 넣지 않는다

    @GetMapping("/current")
    public ResponseEntity<Map<String, Object>> current(@CookieValue(value = ACCESS_COOKIE, required = false) String cookie) {
        return view(codes.opened(cookie), HttpStatus.OK);
    }

    @GetMapping("/current/version")
    public ResponseEntity<Version> version(@CookieValue(value = ACCESS_COOKIE, required = false) String cookie) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queries.guestVersion(codes.opened(cookie).inquiryId()));
    }

    @PostMapping(value = "/current/messages", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> reply(@CookieValue(value = ACCESS_COOKIE, required = false) String cookie, @RequestPart("message") MessageBody body,
                                                     @RequestPart(value = "photos", required = false) List<MultipartFile> photos) {
        Ticket t = codes.opened(cookie);
        inquiries.replyAsGuest(t.inquiryId(), t.inquiryNo(), body.body(), photos);
        return view(t, HttpStatus.CREATED);
    }

    @PostMapping("/current/withdraw")
    public ResponseEntity<Map<String, Object>> withdraw(@CookieValue(value = ACCESS_COOKIE, required = false) String cookie) {
        Ticket t = codes.opened(cookie);
        inquiries.withdrawAsGuest(t.inquiryId(), t.inquiryNo());
        return view(t, HttpStatus.OK);
    }

    /** 개인정보 요구의 본인 확인: 연 문의에 본인인증(목적 PRIVACY_REQUEST)의 결과를 붙인다 */
    @PostMapping("/current/identity")
    public ResponseEntity<Map<String, Object>> identity(@CookieValue(value = ACCESS_COOKIE, required = false) String cookie,
                                                        @CookieValue(value = IdentityVerificationController.GUEST_COOKIE, required = false) String identity) {
        Ticket t = codes.opened(cookie);
        legals.verifyIdentity(t, identity == null ? null : identities.decodeIdentity(identity));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie(IdentityVerificationController.GUEST_COOKIE, IdentityVerificationController.GUEST_PATH, "", Duration.ZERO)).body(queries.guestOne(t.inquiryId()));
    }

    @GetMapping("/current/attachments/{attachmentId}")
    public ResponseEntity<byte[]> photo(@CookieValue(value = ACCESS_COOKIE, required = false) String cookie, @PathVariable long attachmentId) {
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore()).header("X-Content-Type-Options", "nosniff").header("Content-Disposition", "inline")
                .body(queries.guestFile(codes.opened(cookie).inquiryId(), attachmentId));
    }

    private ResponseEntity<Map<String, Object>> view(Ticket t, HttpStatus status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(queries.guestOne(t.inquiryId()));
    }

    private String cookie(String name, String path, String value, Duration age) {
        return ResponseCookie.from(name, value).httpOnly(true).secure(secure).sameSite("Strict").path(path).maxAge(age).build().toString();
    }
}
