package com.shop.inquiry.service;

import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inquiry.InquiryPolicy;
import com.shop.inquiry.mapper.FaqMapper;
import com.shop.inquiry.mapper.FaqMapper.Faq;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/** 자주 묻는 질문 (CL-76 A). 답변은 글자로만 다룬다: 화면은 HTML로 그리지 않는다 */
@Service
public class FaqService {

    private static final int QUESTION_MAX = 200, ANSWER_MAX = 5000;

    public record Input(String group, String question, String answer, Boolean use, Integer sort, Boolean top, Integer rowVersion) {}

    private final FaqMapper mapper;
    private final InquiryPolicy policy;
    private final InquiryService inquiries;

    public FaqService(FaqMapper mapper, InquiryPolicy policy, InquiryService inquiries) {
        this.mapper = mapper;
        this.policy = policy;
        this.inquiries = inquiries;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list() {
        return flags(mapper.findPublic());
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> all() {
        return flags(mapper.findAll());
    }

    @Transactional
    public long create(Input in, long adminUserId) {
        Faq f = row(in);
        f.writtenByAdminUserId = adminUserId;
        mapper.insert(f);
        return f.faqId;
    }

    @Transactional
    public void update(long id, Input in, long adminUserId) {
        Faq f = row(in);
        f.faqId = id;
        f.rowVer = version(in.rowVersion());
        f.lastEditedByAdminUserId = adminUserId;
        if (mapper.update(f) == 0) throw new RowVersionConflictException("CLM_FAQ", id);
    }

    @Transactional
    public void delete(long id, Integer rowVersion, long adminUserId) {
        if (mapper.delete(id, version(rowVersion), adminUserId, inquiries.now()) == 0) throw new RowVersionConflictException("CLM_FAQ", id);
    }

    @Transactional
    public void viewed(long id) {
        increase(id, "VIEW_CNT");
    }

    @Transactional
    public void feedback(long id, boolean helpful) {
        increase(id, helpful ? "HELPFUL_CNT" : "NOT_HELPFUL_CNT");
    }

    private void increase(long id, String column) {
        if (mapper.increase(id, column) == 0) throw new BusinessException(ErrorCode.FAQ_NOT_FOUND, "질문이 없습니다.");
    }

    private Faq row(Input in) {
        if (in.group() == null || policy.groups().stream().noneMatch(g -> g.codeCd.equals(in.group()))) throw InquiryService.invalid("분류를 골라 주세요.");
        if (in.sort() != null && (in.sort() < 0 || in.sort() > 9999)) throw InquiryService.invalid("순서는 0부터 9999까지입니다.");
        Faq f = new Faq();
        f.inquiryTypeGroupCd = in.group();
        f.faqQuestionCn = InquiryService.text(in.question(), QUESTION_MAX, "질문");
        f.faqAnswerCn = InquiryService.text(in.answer(), ANSWER_MAX, "답변");
        f.useYn = Boolean.FALSE.equals(in.use()) ? "N" : "Y";
        f.sortSn = in.sort() == null ? 0 : in.sort();
        f.topFixedYn = Boolean.TRUE.equals(in.top()) ? "Y" : "N";
        return f;
    }

    private static int version(Integer v) {
        if (v == null) throw InquiryService.invalid("화면을 다시 불러온 뒤 처리해 주세요.");
        return v;
    }

    private static List<Map<String, Object>> flags(List<Map<String, Object>> rows) {
        for (Map<String, Object> r : rows) for (String k : List.of("top", "use")) r.computeIfPresent(k, (x, v) -> InquiryQueryService.yes(v));
        return rows;
    }
}
