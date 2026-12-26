package com.shop.inquiry.service;

import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.display.service.BannedWordChecker;
import com.shop.inquiry.InquiryPolicy;
import com.shop.inquiry.domain.QuestionRow;
import com.shop.inquiry.mapper.QuestionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** 상품 Q&A (CL-48 A, 확정표 4장 9). 비밀글의 본문은 작성자와 담당자에게만 나간다 */
@Service
public class QuestionService {

    private static final Set<String> TYPES = Set.of("SIZE", "MATERIAL", "CARE", "DELIVERY", "RESTOCK", "OTHER"), HIDE = Set.of("ABUSIVE", "ADVERTISEMENT", "PERSONAL_INFO_EXPOSED", "OTHER");
    private static final int BODY_MAX = 1000, PAGE = 10;

    public record Input(String type, String body, boolean secret, Long skuId, Integer rowVersion) {}
    public record Page(List<Map<String, Object>> items, String nextCursor, Integer totalCount) {}
    public record AdminPage(List<Map<String, Object>> items, int totalCnt, int page, int size) {}

    private final QuestionMapper mapper;
    private final InquiryPolicy policy;
    private final InquiryService inquiries;
    private final QuestionStyles styles;
    private final BannedWordChecker bannedWords;

    public QuestionService(QuestionMapper mapper, InquiryPolicy policy, InquiryService inquiries, QuestionStyles styles, BannedWordChecker bannedWords) {
        this.bannedWords = bannedWords;
        this.mapper = mapper;
        this.policy = policy;
        this.inquiries = inquiries;
        this.styles = styles;
    }

    // ---------------------------------------------------------------- 고객

    @Transactional
    public long ask(long memberId, SalesChannel channel, String styleNo, Input in) {
        check(in);
        long styleId = styles.visible(channel, styleNo);
        LocalDateTime now = inquiries.now();
        mapper.lockMember(memberId);
        inquiries.requireWritable(memberId);
        if (mapper.countSince(memberId, now.toLocalDate().atStartOfDay()) >= policy.questionDailyLimit())
            throw new BusinessException(ErrorCode.QUESTION_DAILY_LIMIT, "하루에 " + policy.questionDailyLimit() + "건까지 쓸 수 있습니다.");
        QuestionRow q = new QuestionRow();
        q.styleId = styleId;
        if (in.skuId() != null && (q.skuId = mapper.findSku(styleId, in.skuId())) == null) throw InquiryService.invalid("이 상품의 사이즈가 아닙니다.");
        q.memberId = memberId;
        put(q, in);
        q.purchasedYn = mapper.purchased(memberId, styleId) ? "Y" : "N";
        q.piiRetentionReasonCd = "INQUIRY_RECORD";
        retain(q, now.toLocalDate());
        mapper.insert(q);
        return q.productQnaId;
    }

    /** 답변이 달리기 전에만 고친다 */
    @Transactional
    public void edit(long memberId, long id, Input in) {
        check(in);
        QuestionRow q = own(memberId, id);
        if (in.rowVersion() == null || q.rowVer != in.rowVersion()) throw conflict(id);
        if (q.answeredAt != null) throw new BusinessException(ErrorCode.QUESTION_ANSWERED, "답변이 달린 질문은 고칠 수 없습니다.");
        if (q.hiddenAt != null) throw notFound();
        put(q, in);
        q.questionEditedAt = inquiries.now();
        save(q);
    }

    /** 작성자가 지우면 본인에게도 보이지 않는다. 두 번 눌러도 같다 */
    @Transactional
    public void remove(long memberId, long id) {
        QuestionRow q = own(memberId, id);
        if ("WRITER_REQUEST".equals(q.hiddenReasonCd)) return;
        q.hiddenReasonCd = "WRITER_REQUEST";
        q.hiddenReasonCn = null;
        q.hiddenByAdminUserId = null;
        q.hiddenAt = inquiries.now();
        save(q);
    }

    @Transactional(readOnly = true)
    public Page list(SalesChannel channel, String styleNo, String type, String cursor) {
        if (type != null && !TYPES.contains(type)) throw InquiryService.invalid("질문 유형이 잘못됐습니다.");
        long styleId = styles.visible(channel, styleNo);
        Long before = cursor(cursor);
        return page(mapper.findPublic(styleId, type, before, PAGE + 1), before == null ? mapper.countPublic(styleId, type) : null);
    }

    @Transactional(readOnly = true)
    public Page mine(long memberId, String cursor) {
        return page(mapper.findMine(memberId, cursor(cursor), PAGE + 1), null);
    }

    // ---------------------------------------------------------------- 관리자

    /** 답변을 처음 쓰거나 고친다 */
    @Transactional
    public void answer(long id, int rowVersion, String raw, long adminUserId) {
        String body = InquiryService.text(raw, InquiryService.BODY_MAX, "답변");
        bannedWords.requireClean(BannedWordChecker.Use.QNA, body);   // 답변도 모두에게 보인다
        LocalDateTime now = inquiries.now();
        QuestionRow q = lock(id, rowVersion);
        if ("WRITER_REQUEST".equals(q.hiddenReasonCd)) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "작성자가 지운 질문입니다.");
        q.answerBodyCn = body;
        if (q.answeredAt == null) {
            q.answeredAt = now;
            q.answeredByAdminUserId = adminUserId;
            retain(q, now.toLocalDate());   // 보관은 답변한 날부터 다시 센다 (C-286 A)
        } else q.answerEditedAt = now;
        save(q);
    }

    @Transactional
    public void hide(long id, int rowVersion, String reason, String detail, long adminUserId) {
        if (reason == null || !HIDE.contains(reason)) throw InquiryService.invalid("숨기는 까닭을 골라 주세요.");
        String text = detail == null || detail.isBlank() ? null : InquiryService.text(detail, 167, "상세 까닭");
        if ("OTHER".equals(reason) && text == null) throw InquiryService.invalid("기타는 까닭을 적어 주세요.");
        QuestionRow q = lock(id, rowVersion);
        if (q.hiddenAt != null) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "이미 숨긴 질문입니다.");
        q.hiddenReasonCd = reason;
        q.hiddenReasonCn = text;
        q.hiddenAt = inquiries.now();
        q.hiddenByAdminUserId = adminUserId;
        save(q);
    }

    /** 관리자가 숨긴 것만 되돌린다. 작성자가 지운 것은 되돌리지 않는다 */
    @Transactional
    public void show(long id, int rowVersion) {
        QuestionRow q = lock(id, rowVersion);
        if (q.hiddenAt == null || "WRITER_REQUEST".equals(q.hiddenReasonCd)) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "다시 보이게 할 수 없는 질문입니다.");
        q.hiddenReasonCd = null;
        q.hiddenReasonCn = null;
        q.hiddenAt = null;
        q.hiddenByAdminUserId = null;
        save(q);
    }

    @Transactional(readOnly = true)
    public AdminPage search(String state, String type, String styleNo, Integer page, Integer size) {
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.clamp(size, 1, 100);
        List<Map<String, Object>> rows = mapper.search(state, type, styleNo, Math.multiplyExact(p - 1, n), n);
        rows.forEach(QuestionService::flags);
        return new AdminPage(rows, mapper.countSearch(state, type, styleNo), p, n);
    }

    public record Detail(Map<String, Object> body, Long memberId, String hiddenReason) {}

    @Transactional(readOnly = true)
    public Detail detail(long id) {
        Map<String, Object> v = mapper.findAdminView(id);
        if (v == null) throw notFound();
        flags(v);
        QuestionRow q = mapper.find(id);
        return new Detail(v, q.memberId, q.hiddenReasonCd);
    }

    // ----------------------------------------------------------------

    private void retain(QuestionRow q, LocalDate base) {
        q.piiRetentionBaseDt = base;
        q.piiRetentionEndDt = base.plusMonths(policy.retentionMonths());
    }

    private static void put(QuestionRow q, Input in) {
        q.questionTypeCd = in.type();
        q.questionBodyCn = in.body().strip();
        q.secretYn = in.secret() ? "Y" : "N";
    }

    private void check(Input in) {
        if (in.type() == null || !TYPES.contains(in.type())) throw InquiryService.invalid("질문 유형을 골라 주세요.");
        InquiryService.text(in.body(), BODY_MAX, "질문");
        bannedWords.requireClean(BannedWordChecker.Use.QNA, in.body());
    }

    private QuestionRow own(long memberId, long id) {
        QuestionRow q = mapper.lock(id);
        if (q == null || q.memberId == null || q.memberId != memberId) throw notFound();
        return q;
    }

    private QuestionRow lock(long id, int rowVersion) {
        QuestionRow q = mapper.lock(id);
        if (q == null || q.piiArchivedAt != null) throw notFound();
        if (q.rowVer != rowVersion) throw conflict(id);
        return q;
    }

    private void save(QuestionRow q) {
        if (mapper.save(q) == 0) throw conflict(q.productQnaId);
    }

    private static Page page(List<Map<String, Object>> found, Integer total) {
        List<Map<String, Object>> rows = new ArrayList<>(found);
        String next = null;
        if (rows.size() > PAGE) {
            rows.removeLast();
            next = String.valueOf(rows.getLast().get("questionId"));
        }
        rows.forEach(QuestionService::flags);
        return new Page(rows, next, total);
    }

    private static void flags(Map<String, Object> r) {
        r.computeIfPresent("secret", (k, v) -> InquiryQueryService.yes(v));
        r.computeIfPresent("purchased", (k, v) -> InquiryQueryService.yes(v));
    }

    private static Long cursor(String c) {
        try {
            return c == null || c.isBlank() ? null : Long.valueOf(c);
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.INVALID_CURSOR, "목록 위치가 잘못됐습니다.");
        }
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.QUESTION_NOT_FOUND, "질문이 없습니다.");
    }

    private static RowVersionConflictException conflict(long id) {
        return new RowVersionConflictException("CLM_PRODUCT_QNA", id);
    }
}
