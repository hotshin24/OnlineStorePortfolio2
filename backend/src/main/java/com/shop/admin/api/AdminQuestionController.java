package com.shop.admin.api;

import com.shop.admin.query.PiiAccessLogger;
import com.shop.admin.query.PiiAccessLogger.Subject;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.ActionView;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.admin.web.AdminWorkLog;
import com.shop.admin.web.PiiQuery;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inquiry.service.FaqService;
import com.shop.inquiry.service.QuestionService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 관리자 상품 Q&A와 자주 묻는 질문. Q&A 목록에는 회원 정보와 비밀글 본문이 없어 상세만 열람 사유를 받는다 */
@RestController
@RequestMapping("/api/admin")
public class AdminQuestionController {

    static final String MENU = "CLM_PRODUCT_QNA", FAQ_MENU = "CLM_FAQ";

    public record AnswerBody(String body, Integer rowVersion) {}
    public record HideBody(String reason, String detail, Integer rowVersion) {}
    public record VersionBody(Integer rowVersion) {}

    private final QuestionService questions;
    private final FaqService faqs;
    private final PiiAccessLogger access;
    private final AdminWorkLog workLog;
    private final AdminAuthorization auth;

    public AdminQuestionController(QuestionService questions, FaqService faqs, PiiAccessLogger access, AdminWorkLog workLog, AdminAuthorization auth) {
        this.questions = questions;
        this.faqs = faqs;
        this.access = access;
        this.workLog = workLog;
        this.auth = auth;
    }

    /** state: WAITING(답변 전, 오래된 순), ANSWERED, HIDDEN. 비우면 모두 */
    @GetMapping("/product-questions")
    @AdminPermission(menu = "CLM_PRODUCT_QNA", action = "READ")
    public QuestionService.AdminPage list(@RequestParam(required = false) String state, @RequestParam(required = false) String type, @RequestParam(required = false) String styleNo,
                                          @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer size) {
        return questions.search(AdminInquiryController.blank(state), AdminInquiryController.blank(type), AdminInquiryController.blank(styleNo), page, size);
    }

    @GetMapping("/product-questions/{id}")
    @AdminPermission(menu = "CLM_PRODUCT_QNA", action = "READ")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> detail(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, HttpServletRequest req) {
        QuestionService.Detail d = questions.detail(id);
        access.success(req, p.adminUserId(), p.adminSessionId(), "VIEW", MENU, Subject.member(d.memberId()), "question=" + id, null);
        String write = auth.permissions(p.adminUserId()).contains(MENU + ":WRITE") ? null : "NO_PERMISSION", removed = "WRITER_REQUEST".equals(d.hiddenReason()) ? "WRITER_DELETED" : null;
        d.body().put("actions", List.of(ActionView.of("ANSWER", write, removed), ActionView.of("HIDE", write, d.hiddenReason() == null ? null : "STATE"),
                ActionView.of("SHOW", write, removed, d.hiddenReason() == null ? "STATE" : null)));
        return d.body();
    }

    @PutMapping("/product-questions/{id}/answer")
    @AdminPermission(menu = "CLM_PRODUCT_QNA", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> answer(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody AnswerBody b, HttpServletRequest req) {
        questions.answer(id, version(b.rowVersion()), b.body(), p.adminUserId());
        return done(p, req, id, "상품 Q&A 답변", Map.of());
    }

    @PostMapping("/product-questions/{id}/hide")
    @AdminPermission(menu = "CLM_PRODUCT_QNA", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> hide(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody HideBody b, HttpServletRequest req) {
        questions.hide(id, version(b.rowVersion()), b.reason(), b.detail(), p.adminUserId());
        return done(p, req, id, "상품 Q&A 숨김", Map.of("사유", b.reason()));
    }

    @PostMapping("/product-questions/{id}/show")
    @AdminPermission(menu = "CLM_PRODUCT_QNA", action = "WRITE")
    @PiiQuery(type = "VIEW")
    public Map<String, Object> show(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody VersionBody b, HttpServletRequest req) {
        questions.show(id, version(b.rowVersion()));
        return done(p, req, id, "상품 Q&A 다시 보이기", Map.of());
    }

    private Map<String, Object> done(AdminPrincipal p, HttpServletRequest req, long id, String work, Map<String, Object> more) {
        workLog.done(p, req, MENU, "CLM_PRODUCT_QNA", id, work, more);
        return detail(p, id, req);
    }

    // ---- 자주 묻는 질문

    @GetMapping("/faqs")
    @AdminPermission(menu = "CLM_FAQ", action = "READ")
    public List<Map<String, Object>> faqs() {
        return faqs.all();
    }

    @PostMapping("/faqs")
    @AdminPermission(menu = "CLM_FAQ", action = "WRITE")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Long> create(@AuthenticationPrincipal AdminPrincipal p, @RequestBody FaqService.Input b, HttpServletRequest req) {
        long id = faqs.create(b, p.adminUserId());
        workLog.done(p, req, FAQ_MENU, "CLM_FAQ", id, "자주 묻는 질문 등록", Map.of());
        return Map.of("faqId", id);
    }

    @PutMapping("/faqs/{id}")
    @AdminPermission(menu = "CLM_FAQ", action = "WRITE")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void update(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestBody FaqService.Input b, HttpServletRequest req) {
        faqs.update(id, b, p.adminUserId());
        workLog.done(p, req, FAQ_MENU, "CLM_FAQ", id, "자주 묻는 질문 수정", Map.of());
    }

    @DeleteMapping("/faqs/{id}")
    @AdminPermission(menu = "CLM_FAQ", action = "WRITE")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AdminPrincipal p, @PathVariable long id, @RequestParam(required = false) Integer rowVersion, HttpServletRequest req) {
        faqs.delete(id, rowVersion, p.adminUserId());
        workLog.done(p, req, FAQ_MENU, "CLM_FAQ", id, "자주 묻는 질문 삭제", Map.of());
    }

    private static int version(Integer v) {
        if (v == null) throw new BusinessException(ErrorCode.INQUIRY_INPUT_INVALID, "화면을 다시 불러온 뒤 처리해 주세요.");
        return v;
    }
}
