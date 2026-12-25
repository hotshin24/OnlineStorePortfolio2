package com.shop.inquiry.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.inquiry.InquiryPolicy;
import com.shop.inquiry.domain.InquiryRows.*;
import com.shop.inquiry.domain.Evaluation;
import com.shop.inquiry.mapper.EvaluationMapper;
import com.shop.inquiry.mapper.InquiryMapper;
import com.shop.inquiry.mapper.InquiryMapper.Search;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/** 문의 조회. 고객에게는 내부 메모, 숨긴 글, 상담원 이름, 답변 목표를 주지 않는다 */
@Service
public class InquiryQueryService {

    private static final int PAGE = 20;
    private static final tools.jackson.databind.json.JsonMapper JSON = tools.jackson.databind.json.JsonMapper.builder().build();

    public record TypeView(String code, String name, String englishName, String group) {}
    public record GroupView(String code, String name, String englishName) {}
    public record Options(List<GroupView> groups, List<TypeView> types, int titleMax, int bodyMax, int photoMax, int photoMaxBytes, boolean pdfAllowed, int pdfPageMax, long requestMaxBytes, int reopenDays) {}
    public record Page(List<Map<String, Object>> items, String nextCursor) {}
    public record AdminPage(List<Map<String, Object>> items, int totalCnt, int page, int size) {}
    public record Detail(Map<String, Object> body, Long memberId) {}

    private final InquiryMapper mapper;
    private final InquiryPolicy policy;
    private final InquiryService inquiries;
    private final InquiryFiles files;
    private final EvaluationMapper evaluations;
    private final com.shop.display.service.BannedWordChecker bannedWords;

    public InquiryQueryService(InquiryMapper mapper, InquiryPolicy policy, InquiryService inquiries, InquiryFiles files, EvaluationMapper evaluations, com.shop.display.service.BannedWordChecker bannedWords) {
        this.bannedWords = bannedWords;
        this.mapper = mapper;
        this.policy = policy;
        this.inquiries = inquiries;
        this.files = files;
        this.evaluations = evaluations;
    }

    public Options options() {
        return new Options(policy.groups().stream().filter(g -> InquiryPolicy.open(g) && !InquiryService.RIGHTS_GROUP.equals(g.codeCd)).map(g -> new GroupView(g.codeCd, g.codeNm, g.codeEnglishNm)).toList(),
                policy.types().stream().filter(t -> t.open() && !InquiryService.RIGHTS_GROUP.equals(t.groupCd())).map(t -> new TypeView(t.code(), t.name(), t.englishName(), t.groupCd())).toList(),
                InquiryService.TITLE_MAX, InquiryService.BODY_MAX, policy.photoMax(), policy.photoMaxBytes(), files.pdfAllowed(), com.shop.common.pdf.PdfRenderer.MAX_PAGES, policy.requestMaxBytes(), policy.reopenDays());
    }

    // ---------------------------------------------------------------- 고객

    @Transactional(readOnly = true)
    public Page mine(long memberId, String cursor) {
        Long before = null;
        try {
            if (cursor != null && !cursor.isBlank()) before = Long.parseLong(cursor);
        } catch (NumberFormatException e) {
            throw new BusinessException(ErrorCode.INVALID_CURSOR, "목록 위치가 잘못됐습니다.");
        }
        List<Map<String, Object>> rows = new ArrayList<>(mapper.findOwnList(memberId, before, PAGE + 1));
        String next = null;
        if (rows.size() > PAGE) {
            rows.removeLast();
            next = String.valueOf(rows.getLast().get("inquiryId"));
        }
        rows.forEach(r -> {
            r.remove("inquiryId");
            r.put("unread", yes(r.get("unread")));
        });
        return new Page(rows, next);
    }

    /** waiting 답변을 기다리는 수, open 끝나지 않은 수, unread 읽지 않은 답변이 있는 수 */
    @Transactional(readOnly = true)
    public Map<String, Object> summary(long memberId) {
        return mapper.findOwnSummary(memberId);
    }

    public record Version(int version, String status) {}

    /** 열어 둔 화면이 몇 초마다 묻는 가벼운 확인. 새 글, 상태, 숨긴 글이 있으면 version이 바뀐다. 읽은 것으로 적지 않는다 */
    @Transactional(readOnly = true)
    public Version version(long memberId, String inquiryNo) {
        Inquiry q = inquiries.own(memberId, inquiryNo);
        return new Version(q.rowVer, q.inquiryStatusCd);
    }

    /** 여는 순간 답변을 읽은 것으로 적는다 */
    @Transactional
    public Map<String, Object> mineOne(long memberId, String inquiryNo) {
        Inquiry q = inquiries.own(memberId, inquiryNo);
        LocalDateTime now = inquiries.now();
        mapper.markRead(q.inquiryId, now);
        Map<String, Object> out = head(q);
        out.putAll(target(q.inquiryId, "orderNo", "orderItemNo", "claimNo", "styleNo", "productName", "parentInquiryNo"));
        LocalDateTime until = "ANSWERED".equals(q.inquiryStatusCd) ? q.answeredAt.plusDays(policy.reopenDays()) : null;
        out.put("replyUntil", until);
        out.put("canReply", !q.ended() && (until == null || now.isBefore(until)));
        out.put("canWithdraw", !q.ended() && q.firstRespondedAt == null);
        Evaluation e = evaluations.find(q.inquiryId);
        out.put("satisfaction", InquiryEvaluationService.satisfaction(e));   // 악성 표시는 고객에게 주지 않는다
        out.put("canRate", e != null && e.satisfactionDueAt != null && e.satisfactionSubmittedAt == null && now.isBefore(e.satisfactionDueAt));
        out.put("messages", messages(q, true));
        return out;
    }

    @Transactional(readOnly = true)
    public byte[] myFile(long memberId, String inquiryNo, long attachmentId) {
        Attachment a = mapper.findAttachment(inquiries.own(memberId, inquiryNo).inquiryId, attachmentId, true);
        if (a == null) throw InquiryService.notFound();
        return files.read(a);
    }

    // ---------------------------------------------------------------- 관리자

    @Transactional(readOnly = true)
    public AdminPage search(String status, String type, Long assigned, boolean unassigned, boolean overdue, boolean openOnly, boolean abuseOnly, String inquiryNo, String memberNo, String orderNo, java.time.LocalDate from,
                            java.time.LocalDate to, String sort, Integer page, Integer size) {
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.clamp(size, 1, 100);
        Search s = new Search(status, type, assigned, unassigned, overdue, openOnly, abuseOnly, inquiryNo, memberNo, orderNo, from, to == null ? null : to.plusDays(1), sort, inquiries.now(),
                Math.multiplyExact(p - 1, n), n);
        List<Map<String, Object>> rows = mapper.search(s);
        rows.forEach(r -> {
            r.put("autoCloseHeld", yes(r.get("autoCloseHeld")));
            r.put("overdue", yes(r.get("overdue")));
            r.put("abuse", yes(r.get("abuse")));
        });
        return new AdminPage(rows, mapper.countSearch(s), p, n);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> counts(long adminUserId) {
        return mapper.counts(adminUserId, inquiries.now());
    }

    public static boolean ended(Detail d) {
        return List.of("CLOSED", "WITHDRAWN").contains(d.body().get("status"));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> assignees() {
        return mapper.findAssignees(inquiries.now());
    }

    @Transactional(readOnly = true)
    public Detail detail(long id) {
        Inquiry q = InquiryAdminService.require(mapper.find(id));
        Map<String, Object> out = head(q);
        out.put("inquiryId", q.inquiryId);
        out.put("rowVersion", q.rowVer);
        out.put("kind", q.inquiryKindCd);
        out.putAll(target(id, "orderNo", "orderItemNo", "claimNo", "styleNo", "productName", "parentInquiryNo", "memberNo", "assignedAdminName"));
        out.put("requestChannel", q.requestChannelCd);
        out.put("salesChannel", q.salesChannelCd);
        out.put("dueAt", q.dueAt);
        out.put("firstRespondedAt", q.firstRespondedAt);
        out.put("assignedAdminUserId", q.assignedAdminUserId);
        out.put("assignedAt", q.assignedAt);
        out.put("autoCloseHoldReason", q.autoCloseHoldReasonCn);
        out.put("deliveryReport", report(q));
        Evaluation e = evaluations.find(id);
        out.put("satisfaction", InquiryEvaluationService.satisfaction(e));
        out.put("abuse", InquiryEvaluationService.abuse(e));
        out.put("messages", messages(q, false));
        out.put("history", mapper.findHistory(id));
        out.put("otherInquiries", mapper.findRelated(id, q.memberId));
        return new Detail(out, q.memberId);
    }

    @Transactional(readOnly = true)
    public Attachment file(long id, long attachmentId) {
        Attachment a = mapper.findAttachment(InquiryAdminService.require(mapper.find(id)).inquiryId, attachmentId, false);
        if (a == null) throw InquiryService.notFound();
        return a;
    }

    public byte[] read(Attachment a) {
        return files.read(a);
    }

    // ----------------------------------------------------------------

    private static Map<String, Object> head(Inquiry q) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("inquiryNo", q.inquiryNo);
        out.put("type", q.inquiryTypeCd);
        out.put("title", q.inquiryTitleNm);
        out.put("status", q.inquiryStatusCd);
        out.put("closeReason", q.closeReasonCd);
        out.put("receivedAt", q.receivedAt);
        out.put("answeredAt", q.answeredAt);
        out.put("closedAt", q.closedAt);
        return out;
    }

    private List<Map<String, Object>> messages(Inquiry q, boolean customer) {
        Map<Long, List<Map<String, Object>>> photos = new HashMap<>();
        for (Attachment a : mapper.findAttachments(q.inquiryId)) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("attachmentId", a.inquiryAttachmentId);
            p.put("name", a.originalFileNm);
            p.put("size", a.fileSizeByteVal);
            p.put("deleted", a.fileUrl == null);
            photos.computeIfAbsent(a.inquiryMessageId, k -> new ArrayList<>()).add(p);
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Message m : mapper.findMessages(q.inquiryId, customer)) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("messageId", m.inquiryMessageId);
            x.put("writer", m.writerTypeCd);
            x.put("body", m.messageBodyCn);
            x.put("event", m.systemEventCd);
            x.put("eventDetail", json(m.systemEventJson));
            x.put("correctedMessageId", m.correctedInquiryMessageId);
            x.put("sentAt", m.sentAt);
            x.put("photos", photos.getOrDefault(m.inquiryMessageId, List.of()));
            if (!customer) {
                // 1:1 문의는 막지 않고 상담원에게만 표시한다 (IM-1422 A)
                x.put("roughWords", "CUSTOMER".equals(m.writerTypeCd) ? bannedWords.find(com.shop.display.service.BannedWordChecker.Use.INQUIRY, m.messageBodyCn).stream().map(h -> h.matched()).distinct().toList() : List.of());
                x.put("memo", "N".equals(m.customerVisibleYn));
                x.put("adminName", m.adminUserNm);
                x.put("customerReadAt", m.customerReadAt);
                x.put("hiddenAt", m.hiddenAt);
                x.put("hiddenReason", m.hiddenReasonCn);
                x.put("hideable", !"SYSTEM".equals(m.writerTypeCd) && "Y".equals(m.customerVisibleYn) && m.hiddenAt == null);
            }
            out.add(x);
        }
        return out;
    }

    /** 저장은 주문 상품 ID로 하고 화면에는 번호와 이름을 준다 */
    private List<Map<String, Object>> report(Inquiry q) {
        if (q.deliveryReportJson == null || q.orderId == null) return null;
        List<Map<String, Object>> items = mapper.findReportItems(q.orderId), out = new ArrayList<>();
        for (tools.jackson.databind.JsonNode n : JSON.readTree(q.deliveryReportJson)) {
            Map<String, Object> x = new LinkedHashMap<>();
            items.stream().filter(i -> ((Number) i.get("id")).longValue() == n.get("orderItemId").asLong()).findFirst()
                    .ifPresent(i -> List.of("orderItemNo", "productName", "sizeName").forEach(k -> x.put(k, i.get(k))));
            x.put("kind", n.get("kind").asString());
            x.put("qty", n.get("qty").asInt());
            out.add(x);
        }
        return out;
    }

    private static Object json(String v) {
        return v == null ? null : JSON.readValue(v, Object.class);
    }

    static boolean yes(Object v) {
        return v instanceof Number n ? n.intValue() != 0 : Boolean.TRUE.equals(v);
    }
    /** 칸이 모두 비면 MyBatis는 빈 Map이 아니라 null을 준다: 아무것도 고르지 않은 비회원이나 탈퇴한 회원의 문의 (14번이 찾음) */
    private Map<String, Object> target(long id, String... keys) {
        Map<String, Object> t = mapper.findTargetView(id), out = new LinkedHashMap<>();
        for (String k : keys) out.put(k, t == null ? null : t.get(k));
        return out;
    }

}
