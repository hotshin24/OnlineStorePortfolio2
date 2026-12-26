package com.shop.inquiry.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.history.StatusHistory;
import com.shop.common.time.BusinessCalendar;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.inquiry.InquiryPolicy;
import com.shop.inquiry.domain.InquiryRows.*;
import com.shop.inquiry.mapper.GuestInquiryMapper;
import com.shop.inquiry.domain.Evaluation;
import com.shop.inquiry.mapper.EvaluationMapper;
import com.shop.inquiry.mapper.InquiryMapper;
import com.shop.member.sanction.SanctionGuard;
import com.shop.member.sanction.SanctionRules;
import com.shop.member.service.MemberLockSupport;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 회원의 1:1 문의: 접수, 이어 묻기, 철회 (고객센터 확정표 4장).
 * 잠금 순서는 주문(공유) → 회원(공유) → 문의다. 답변과 탈퇴 확정도 회원을 문의보다 먼저 잡는다.
 */
@Service
public class InquiryService {

    static final String TABLE = "CLM_INQUIRY";
    /** 구현 상수: 같은 내용을 이 시간 안에 다시 보내면 새로 만들지 않고 처음 것을 돌려준다 */
    static final int RESEND_MINUTES = 10;
    static final int TITLE_MAX = 67, BODY_MAX = 5000;   // 본문 길이는 구현 상수
    private static final String SHORTAGE_TYPE = "DELIVERY_SHORTAGE_DAMAGE", AFTER_SERVICE = "AFTER_SERVICE";
    /** 개인정보와 권리침해: 법정 요구 행을 함께 만들어야 해서 따로 받는다 (LegalRequestService) */
    static final String RIGHTS_GROUP = "PRIVACY_RIGHTS";
    private static final Set<String> REPORT_KINDS = Set.of("SHORTAGE", "DAMAGE");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** 미수령·훼손 신고 한 줄 */
    public record Report(String orderItemNo, String kind, Integer qty) {}
    public record Input(String type, String title, String body, String orderNo, String orderItemNo, String claimNo, String styleNo, List<Report> deliveryReport, String parentInquiryNo) {}

    /** 다시 보낸 요청. 새로 저장한 사진을 되돌리려고 예외로 끝낸다 */
    private static class Resent extends RuntimeException {
        final String inquiryNo;
        Resent(String inquiryNo) {
            super(null, null, false, false);
            this.inquiryNo = inquiryNo;
        }
    }

    private final InquiryMapper mapper;
    private final GuestInquiryMapper guests;
    private final EvaluationMapper evaluations;
    private final InquiryPolicy policy;
    private final InquiryFiles files;
    private final MemberLockSupport memberLocks;
    private final SanctionGuard sanctions;
    private final StatusHistory history;
    private final BusinessCalendar calendar;
    private final TransactionTemplate tx;
    private final Clock clock;

    public InquiryService(InquiryMapper mapper, GuestInquiryMapper guests, EvaluationMapper evaluations, InquiryPolicy policy, InquiryFiles files, MemberLockSupport memberLocks, SanctionGuard sanctions, StatusHistory history, BusinessCalendar calendar,
                          PlatformTransactionManager tm, Clock clock) {
        this.mapper = mapper;
        this.guests = guests;
        this.evaluations = evaluations;
        this.policy = policy;
        this.files = files;
        this.memberLocks = memberLocks;
        this.sanctions = sanctions;
        this.history = history;
        this.calendar = calendar;
        this.tx = new TransactionTemplate(tm);
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 접수

    public String open(long memberId, Input in, List<MultipartFile> photos, SalesChannel channel) {
        InquiryPolicy.Type type = policy.type(in.type());
        if (type == null || !type.open() || RIGHTS_GROUP.equals(type.groupCd())) throw invalid("문의 유형을 골라 주세요.");
        String title = text(in.title(), TITLE_MAX, "제목"), body = text(in.body(), BODY_MAX, "내용");
        if (AFTER_SERVICE.equals(type.code()) && in.orderItemNo() == null && in.styleNo() == null) throw invalid("A/S는 상품을 골라 주세요.");
        requireWritable(memberId, type, in.orderNo() != null);   // 남의 주문이면 저장할 때 걸린다
        try {
            return create(memberId, in, type, title, body, photos, channel);
        } catch (Resent e) {
            return e.inquiryNo;
        }
    }

    private String create(long memberId, Input in, InquiryPolicy.Type type, String title, String body, List<MultipartFile> photos, SalesChannel channel) {
        return withFiles(photos, saved -> {
            LocalDateTime now = now();
            Inquiry q = new Inquiry();
            q.inquiryKindCd = AFTER_SERVICE.equals(type.code()) ? AFTER_SERVICE : "GENERAL";
            q.inquiryTypeCd = type.code();
            target(q, memberId, in, type.code());
            mapper.lockMember(memberId);   // 같은 회원의 접수를 한 줄로 세운다: 답이 끊겨 다시 보낸 요청이 두 건이 되지 않게
            requireWritable(memberId, type, q.orderId != null);
            if (in.parentInquiryNo() != null) q.parentInquiryId = own(memberId, in.parentInquiryNo()).inquiryId;
            for (Inquiry old : mapper.findRecent(memberId, type.code(), now.minusMinutes(RESEND_MINUTES)))
                if (title.equals(old.inquiryTitleNm) && sameTarget(old, q) && sameMessage(old.inquiryId, true, body, saved)) throw new Resent(old.inquiryNo);
            q.memberId = memberId;
            q.requestChannelCd = "CUSTOMER_SCREEN";
            q.salesChannelCd = channel.name();
            q.receivedAt = now;
            q.inquiryTitleNm = title;
            q.inquiryStatusCd = "RECEIVED";
            q.statusChangedAt = now;
            q.dueAt = due(type, now);
            q.lastMessageAt = now;
            q.lastMessageWriterTypeCd = "CUSTOMER";
            insert(q, now);
            history.record(TABLE, q.inquiryId, "INQUIRY_STATUS_CD", null, "RECEIVED", null, now);
            message(q.inquiryId, body, saved, now);
            return q.inquiryNo;
        });
    }

    private static boolean sameTarget(Inquiry a, Inquiry b) {
        return Objects.equals(a.orderId, b.orderId) && Objects.equals(a.orderItemId, b.orderItemId) && Objects.equals(a.claimId, b.claimId) && Objects.equals(a.styleId, b.styleId)
                && Objects.equals(a.parentInquiryId, b.parentInquiryId) && Objects.equals(tree(a.deliveryReportJson), tree(b.deliveryReportJson));
    }

    private static Object tree(String json) {
        return json == null ? null : JSON.readValue(json, Object.class);
    }

    /**
     * 첫 글(접수)이나 마지막 글(이어 묻기)이 방금 보낸 것과 같은가: 고객의 글이고, 내용이 같고, 사진의 수·이름·크기가 순서대로 같다.
     * 같은 사진은 다시 만들어도 크기가 같으므로 이름이 모두 image.jpg여도 다른 사진을 가려낸다.
     */
    private boolean sameMessage(long inquiryId, boolean first, String body, List<Attachment> saved) {
        List<Message> all = mapper.findMessages(inquiryId, true);
        if (all.isEmpty()) return false;
        Message m = first ? all.getFirst() : all.getLast();
        if (!"CUSTOMER".equals(m.writerTypeCd) || !body.equals(m.messageBodyCn)) return false;
        List<Attachment> old = mapper.findAttachments(inquiryId).stream().filter(a -> a.inquiryMessageId == m.inquiryMessageId.longValue()).toList();
        if (old.size() != saved.size()) return false;
        for (int i = 0; i < old.size(); i++)
            if (old.get(i).fileSizeByteVal != saved.get(i).fileSizeByteVal || !Objects.equals(old.get(i).originalFileNm, saved.get(i).originalFileNm)) return false;
        return true;
    }

    /** 고른 주문, 주문 상품, 클레임이 그 회원의 것인지. 남의 것이면 없는 것과 같이 답한다 */
    private void target(Inquiry q, long memberId, Input in, String type) {
        if (in.orderNo() == null) {
            if (in.orderItemNo() != null || in.claimNo() != null || (in.deliveryReport() != null && !in.deliveryReport().isEmpty())) throw invalid("주문을 먼저 골라 주세요.");
            if (SHORTAGE_TYPE.equals(type)) throw invalid("받지 못했거나 훼손된 주문을 골라 주세요.");
            if (in.styleNo() != null && (q.styleId = mapper.findStyle(in.styleNo())) == null) throw new BusinessException(ErrorCode.PRODUCT_NOT_FOUND, "상품이 없습니다.");
            return;
        }
        q.orderId = mapper.lockOrderShared(memberId, in.orderNo());
        if (q.orderId == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문이 없습니다.");
        if (in.orderItemNo() != null) {
            OrderTarget t = item(q.orderId, in.orderItemNo());
            q.orderItemId = t.orderItemId;
            q.styleId = t.styleId;
        }
        if (in.claimNo() != null && (q.claimId = mapper.findClaim(q.orderId, in.claimNo())) == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "그 주문의 반품 신청이 아닙니다.");
        if (!SHORTAGE_TYPE.equals(type)) return;
        if (in.deliveryReport() == null || in.deliveryReport().isEmpty() || in.deliveryReport().size() > 50) throw invalid("받지 못했거나 훼손된 상품과 수량을 적어 주세요.");
        List<Map<String, Object>> lines = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Map<String, Integer> sums = new HashMap<>();   // 한 상품의 미수령과 훼손을 더해 주문 수량까지
        for (Report r : in.deliveryReport()) {
            if (r.kind() == null || !REPORT_KINDS.contains(r.kind()) || r.qty() == null || r.orderItemNo() == null || !seen.add(r.orderItemNo() + ":" + r.kind())) throw invalid("신고 내용을 확인해 주세요.");
            OrderTarget t = item(q.orderId, r.orderItemNo());
            if (r.qty() < 1 || r.qty() > t.orderQty || sums.merge(r.orderItemNo(), r.qty(), Integer::sum) > t.orderQty) throw invalid("신고 수량이 주문 수량과 맞지 않습니다.");
            lines.add(Map.of("orderItemId", t.orderItemId, "kind", r.kind(), "qty", r.qty()));
        }
        q.deliveryReportJson = JSON.writeValueAsString(lines);
    }

    private OrderTarget item(long orderId, String orderItemNo) {
        OrderTarget t = mapper.findOrderItem(orderId, orderItemNo);
        if (t == null) throw new BusinessException(ErrorCode.ORDER_NOT_FOUND, "주문 상품이 없습니다.");
        return t;
    }

    /** 무작위 번호가 겹치면 다시 뽑는다 */
    void insert(Inquiry q, LocalDateTime now) {
        for (int i = 0; ; i++) {
            q.inquiryNo = "Q" + now.format(DateTimeFormatter.BASIC_ISO_DATE).substring(0, 8) + "-" + String.format("%06d", RANDOM.nextInt(1_000_000));
            try {
                mapper.insert(q);
                return;
            } catch (DuplicateKeyException e) {
                if (i == 9) throw e;
            }
        }
    }

    // ---------------------------------------------------------------- 이어 묻기, 철회

    /** 답변 뒤 이어 묻기 기간 안이면 같은 문의에 쓰고 처리 중으로 돌아간다. 끝난 문의에는 새 문의를 쓰게 한다 (CL-57 A) */
    public void reply(long memberId, String inquiryNo, String rawBody, List<MultipartFile> photos) {
        reply(new Caller(memberId, inquiryNo, 0), rawBody, photos);
    }

    /** 비회원: 휴대폰을 확인해 연 그 문의에만 (GuestTickets) */
    public void replyAsGuest(long inquiryId, String inquiryNo, String rawBody, List<MultipartFile> photos) {
        ActorContext.runAs(Actor.guest(inquiryNo), () -> reply(new Caller(null, inquiryNo, inquiryId), rawBody, photos));
    }

    private void reply(Caller who, String rawBody, List<MultipartFile> photos) {
        String body = text(rawBody, BODY_MAX, "내용");
        Inquiry seen = own(who);
        requireOpen(seen);
        requireWritable(who, seen);
        try {
            append(who, body, photos);
        } catch (Resent e) {
            // 앞선 요청이 이미 저장됐다
        }
    }

    private void append(Caller who, String body, List<MultipartFile> photos) {
        withFiles(photos, saved -> {
            LocalDateTime now = now();
            Inquiry q = lock(who);
            requireWritable(who, q);
            requireOpen(q);
            if (!q.lastMessageAt.isBefore(now.minusMinutes(RESEND_MINUTES)) && sameMessage(q.inquiryId, false, body, saved)) throw new Resent(q.inquiryNo);
            boolean answered = "ANSWERED".equals(q.inquiryStatusCd) || "WAITING_CUSTOMER".equals(q.inquiryStatusCd);
            message(q.inquiryId, body, saved, now);
            q.lastMessageAt = now;
            q.lastMessageWriterTypeCd = "CUSTOMER";
            if (answered) {
                if (!LegalRequestService.PRIVACY.equals(q.inquiryTypeCd)) q.dueAt = due(policy.type(q.inquiryTypeCd), now);
                else if (q.dueAt == null) q.dueAt = due(policy.type(q.inquiryTypeCd), q.receivedAt);
                change(q, "IN_PROGRESS", null, now);
            } else save(q);   // 이미 상담원 차례면 처음 정한 목표를 늦추지 않는다
            return null;
        });
    }

    /** 첫 답변을 받기 전에만 거둘 수 있다 */
    public void withdraw(long memberId, String inquiryNo) {
        withdraw(new Caller(memberId, inquiryNo, 0));
    }

    public void withdrawAsGuest(long inquiryId, String inquiryNo) {
        ActorContext.runAs(Actor.guest(inquiryNo), () -> withdraw(new Caller(null, inquiryNo, inquiryId)));
    }

    private void withdraw(Caller who) {
        tx.executeWithoutResult(s -> {
            LocalDateTime now = now();
            Inquiry q = lock(who);
            if ("WITHDRAWN".equals(q.inquiryStatusCd)) return;
            if (q.ended() || q.firstRespondedAt != null) throw new BusinessException(ErrorCode.INQUIRY_STATE_CONFLICT, "답변을 받은 문의는 철회할 수 없습니다.");
            end(q, "WITHDRAWN", null, null, now);
        });
    }

    // ---------------------------------------------------------------- 함께 쓰는 것 (답변과 배치도 씀)

    /** 부른 고객. 회원이면 그 회원의 문의 번호로, 비회원이면 확인하고 연 문의 하나(inquiryId)로만 찾는다 */
    private record Caller(Long memberId, String inquiryNo, long inquiryId) {}

    private Inquiry own(Caller who) {
        return who.memberId != null ? own(who.memberId, who.inquiryNo) : guest(who.inquiryId);
    }

    private void requireWritable(Caller who, Inquiry q) {
        if (who.memberId != null) requireWritable(who.memberId, policy.type(q.inquiryTypeCd), q.orderId != null);
    }

    /** 회원을 공유로 잡은 뒤 문의를 잠근다 */
    Inquiry lock(long memberId, String inquiryNo) {
        return lock(new Caller(memberId, inquiryNo, 0));
    }

    private Inquiry lock(Caller who) {
        long id = own(who).inquiryId;
        if (who.memberId != null) memberLocks.lockShared(who.memberId);
        Inquiry q = mapper.lock(id);
        if (q == null || !Objects.equals(q.memberId, who.memberId) || q.piiArchivedAt != null) throw notFound();
        return q;
    }

    /** 비회원의 문의. 회원의 문의와 보관한 문의는 없는 것과 같다 */
    Inquiry guest(long inquiryId) {
        Inquiry q = mapper.find(inquiryId);
        if (q == null || q.memberId != null || q.piiArchivedAt != null) throw notFound();
        return q;
    }

    Inquiry own(long memberId, String inquiryNo) {
        Inquiry q = inquiryNo == null ? null : mapper.findOwn(memberId, inquiryNo);
        if (q == null) throw notFound();
        return q;
    }

    private void requireOpen(Inquiry q) {
        if (q.ended()) throw new BusinessException(ErrorCode.INQUIRY_CLOSED, "끝난 문의입니다. 새 문의로 이어서 물어봐 주세요.", Map.of("inquiryNo", q.inquiryNo));
        if ("ANSWERED".equals(q.inquiryStatusCd) && !now().isBefore(q.answeredAt.plusDays(policy.reopenDays())))
            throw new BusinessException(ErrorCode.INQUIRY_CLOSED, "이어서 물을 수 있는 기간이 지났습니다. 새 문의로 물어봐 주세요.", Map.of("inquiryNo", q.inquiryNo));
    }

    void requireActive(long memberId) {
        if (!"ACTIVE".equals(mapper.findMemberStatus(memberId))) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "문의할 수 없는 회원 상태입니다.");
    }

    /**
     * 문의가 제한된 회원도 산 주문의 배송·취소·환불·반품·A/S, 회원 정보(제한에 대한 이의와 탈퇴), 개인정보와 권리침해는 언제나 묻는다 (CL-223 A).
     * 상품 문의와 그 밖의 문의만 막는다.
     * @param ownOrder 자기 주문을 골랐는가
     */
    static boolean alwaysOpen(InquiryPolicy.Type type, boolean ownOrder) {
        return "ACCOUNT".equals(type.code()) || "PRIVACY_RIGHTS".equals(type.groupCd())
                || ownOrder && (Set.of("DELIVERY", "ORDER_PAYMENT", "CLAIM").contains(type.groupCd()) || AFTER_SERVICE.equals(type.code()));
    }

    private void requireWritable(long memberId, InquiryPolicy.Type type, boolean ownOrder) {
        requireActive(memberId);
        if ((type == null || !alwaysOpen(type, ownOrder)) && sanctions.restricted(memberId, SanctionRules.Type.INQUIRY))
            throw new BusinessException(ErrorCode.INQUIRY_RESTRICTED, "문의 쓰기가 제한된 계정입니다. 산 주문을 고른 문의와 회원 정보 문의는 할 수 있습니다.");
    }

    /** 상품 Q&A는 언제나 제한 대상이다 */
    void requireWritable(long memberId) {
        requireWritable(memberId, null, false);
    }

    void message(long inquiryId, String body, List<Attachment> saved, LocalDateTime now) {
        Message m = new Message();
        m.inquiryId = inquiryId;
        m.writerTypeCd = "CUSTOMER";
        m.customerVisibleYn = "Y";
        m.messageBodyCn = body;
        m.sentAt = now;
        mapper.insertMessage(m);
        for (Attachment a : saved) {
            a.inquiryMessageId = m.inquiryMessageId;
            mapper.insertAttachment(a);
        }
    }

    /** 고객과 상담원에게 같은 문구로 보이는 안내. json에 개인정보를 넣지 않는다 */
    void systemMessage(long inquiryId, String event, Map<String, ?> json, LocalDateTime now) {
        Message m = new Message();
        m.inquiryId = inquiryId;
        m.writerTypeCd = "SYSTEM";
        m.customerVisibleYn = "Y";
        m.systemEventCd = event;
        m.systemEventJson = json == null ? null : JSON.writeValueAsString(json);
        m.sentAt = now;
        mapper.insertMessage(m);
    }

    void change(Inquiry q, String status, String reason, LocalDateTime now) {
        String before = q.inquiryStatusCd;
        q.inquiryStatusCd = status;
        q.statusChangedAt = now;
        if (!"RECEIVED".equals(status) && !"IN_PROGRESS".equals(status)) q.dueAt = null;
        save(q);
        history.record(TABLE, q.inquiryId, "INQUIRY_STATUS_CD", before, status, reason, now);
    }

    /** 끝낸다. 끝난 날부터 3년 보관한다 (CL-80 A) */
    void end(Inquiry q, String status, String closeReason, String note, LocalDateTime now) {
        q.closeReasonCd = closeReason;
        q.closedAt = now;
        retain(q, now.toLocalDate());
        change(q, status, note, now);
        guests.saveRetention(q.inquiryId, q.piiRetentionReasonCd, q.piiRetentionBaseDt, q.piiRetentionEndDt);   // 신청인이 없으면 0행
        // 만족도는 상담원이 답한 회원의 문의에만 묻는다. 개인정보 요구와 권리침해 신고는 상담이 아니다 (CL-224 A)
        if ("CLOSED".equals(status) && q.memberId != null && q.firstRespondedAt != null && !"PRIVACY_REQUEST".equals(q.inquiryKindCd) && !"RIGHTS_INFRINGEMENT".equals(q.inquiryKindCd)) {
            Evaluation e = new Evaluation();
            e.inquiryId = q.inquiryId;
            e.satisfactionDueAt = now.plusDays(policy.satisfactionDays());
            evaluations.ask(e);
        }
    }

    /** 탈퇴 확정이 닫은 것의 이력. 행은 보관 UPDATE가 함께 고친다 */
    void recordClosed(Inquiry q, String before) {
        history.record(TABLE, q.inquiryId, "INQUIRY_STATUS_CD", before, q.inquiryStatusCd, null, q.closedAt);
    }

    void retain(Inquiry q, LocalDate base) {
        q.piiRetentionReasonCd = "INQUIRY_RECORD";
        q.piiRetentionBaseDt = base;
        q.piiRetentionEndDt = base.plusMonths(policy.retentionMonths());
    }

    void save(Inquiry q) {
        if (mapper.save(q) == 0) throw new BusinessException(ErrorCode.ROW_VERSION_CONFLICT, "문의가 다른 처리에서 바뀌었습니다. 다시 불러와 주세요.");
        q.rowVer++;
        q.expectStatusCd = q.inquiryStatusCd;
    }

    /** 답변 목표: 받은 시각에 유형의 영업일을 더한다. 관리자가 유형을 끄더라도 이미 받은 문의의 목표는 정한다 */
    LocalDateTime due(InquiryPolicy.Type type, LocalDateTime from) {
        // CL-82 A: 개인정보 요구는 유형의 영업일 목표보다 법정 달력일 기한이 우선한다.
        if (type != null && LegalRequestService.PRIVACY.equals(type.code())) return from.plusDays(policy.privacyLegalDays());
        int days = type == null ? 1 : type.targetBusinessDays();
        return calendar.plus(from.toLocalDate(), days, BusinessCalendar.Kind.BUSINESS).atTime(from.toLocalTime());
    }

    /** 사진 검사와 저장은 트랜잭션 밖에서 하고, 저장이 되돌려지면 파일을 지운다 */
    <T> T withFiles(List<MultipartFile> photos, java.util.function.Function<List<Attachment>, T> work) {
        List<Attachment> saved = files.save(photos == null ? List.of() : photos);
        try {
            return tx.execute(s -> work.apply(saved));
        } catch (RuntimeException e) {
            files.discard(saved);
            throw e;
        }
    }

    static String text(String raw, int max, String name) {
        String t = raw == null ? "" : raw.strip();
        if (t.isEmpty()) throw invalid(name + "을 적어 주세요.");
        if (t.codePointCount(0, t.length()) > max) throw invalid(name + "은 " + max + "자까지입니다.");
        return t;
    }

    LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    static BusinessException notFound() {
        return new BusinessException(ErrorCode.INQUIRY_NOT_FOUND, "문의가 없습니다.");
    }

    static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.INQUIRY_INPUT_INVALID, message);
    }
}
