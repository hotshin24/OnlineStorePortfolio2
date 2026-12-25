package com.shop.inquiry.api;

import com.shop.common.web.SalesChannel;
import com.shop.inquiry.service.FaqService;
import com.shop.inquiry.service.QuestionService;
import com.shop.inquiry.service.QuestionService.Input;
import com.shop.inquiry.service.QuestionService.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** 상품 Q&A와 자주 묻는 질문. 목록은 로그인 없이 본다 */
@RestController
public class QuestionController {

    private static final String FAQ_COOKIE = "SHOP_FAQ";
    private static final int FAQ_COOKIE_MAX = 200;   // 쿠키에 적어 두는 의견 수

    public record FeedbackBody(boolean helpful) {}

    private final QuestionService questions;
    private final FaqService faqs;

    public QuestionController(QuestionService questions, FaqService faqs) {
        this.questions = questions;
        this.faqs = faqs;
    }

    @GetMapping("/api/products/{styleNo}/questions")
    public Page list(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String styleNo, @RequestParam(required = false) String type, @RequestParam(required = false) String cursor) {
        return questions.list(channel, styleNo, type, cursor);
    }

    @PostMapping("/api/members/products/{styleNo}/questions")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> ask(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String styleNo, @RequestBody Input body) {
        return Map.of("questionId", questions.ask(MemberInquiryController.id(jwt), channel, styleNo, body));
    }

    @GetMapping("/api/members/me/questions")
    public Page mine(@AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String cursor) {
        return questions.mine(MemberInquiryController.id(jwt), cursor);
    }

    @PutMapping("/api/members/me/questions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void edit(@AuthenticationPrincipal Jwt jwt, @PathVariable long id, @RequestBody Input body) {
        questions.edit(MemberInquiryController.id(jwt), id, body);
    }

    @DeleteMapping("/api/members/me/questions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
        questions.remove(MemberInquiryController.id(jwt), id);
    }

    // ---- 자주 묻는 질문

    @GetMapping("/api/faqs")
    public List<Map<String, Object>> faqs() {
        return faqs.list();
    }

    @PostMapping("/api/faqs/{id}/view")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void viewed(@PathVariable long id) {
        faqs.viewed(id);
    }

    /** 브라우저를 닫을 때까지 질문마다 한 번만 센다. 두 번째부터는 아무것도 하지 않는다 */
    @PostMapping("/api/faqs/{id}/feedback")
    public ResponseEntity<Void> feedback(@PathVariable long id, @RequestBody FeedbackBody body, @CookieValue(name = FAQ_COOKIE, required = false) String seen) {
        List<String> ids = seen == null || !seen.matches("\\d+(\\.\\d+)*") ? List.of() : Arrays.asList(seen.split("\\."));
        if (ids.contains(String.valueOf(id)) || ids.size() >= FAQ_COOKIE_MAX) return ResponseEntity.noContent().build();
        faqs.feedback(id, body.helpful());
        String next = ids.isEmpty() ? String.valueOf(id) : seen + "." + id;
        return ResponseEntity.noContent().header("Set-Cookie", ResponseCookie.from(FAQ_COOKIE, next).path("/api/faqs").httpOnly(true).sameSite("Lax").build().toString()).build();
    }
}
