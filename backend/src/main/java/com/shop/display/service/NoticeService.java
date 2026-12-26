package com.shop.display.service;

import com.shop.display.domain.DisplayRows.*;
import com.shop.display.mapper.DisplayMapper;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.BusinessException;
import com.shop.system.service.PiiBreachService;
import com.shop.display.service.ExhibitionService.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 관리자의 공지. 본문은 글자다. 유출 공지는 30일 동안 내리지 못한다 (SY-44 A) */
@Service
public class NoticeService {

    private static final Kind KIND = Kind.NOTICE;
    private static final String BREACH = "PII_BREACH";
    private static final Set<String> TYPES = Set.of("GENERAL", "EVENT_RESULT", BREACH, "REVIEW_POLICY", "TERMS_CHANGE");
    private static final int BODY_MAX = 20_000;   // 구현 상수. TEXT에 한글로도 든다

    public record Input(Integer rowVersion, String type, String title, String body, Boolean topFixed, LocalDateTime startAt, LocalDateTime endAt, String incidentNo) {}

    private final DisplayMapper mapper;
    private final DisplayFlowService flow;
    private final PiiBreachService breaches;

    public NoticeService(DisplayMapper mapper, DisplayFlowService flow, PiiBreachService breaches) {
        this.mapper = mapper;
        this.flow = flow;
        this.breaches = breaches;
    }

    @Transactional
    public long create(Input in, long adminUserId) {
        if (in.type() == null || !TYPES.contains(in.type())) throw DisplayFlowService.invalid("공지 유형을 골라 주세요.");
        Notice n = row(in, in.type());
        requireIncident(n.piiBreachIncidentNo, false);
        n.writtenByAdminUserId = adminUserId;
        mapper.insertNotice(n);
        flow.logWrite(KIND, n.noticeId, adminUserId, DisplayFlowService.CREATED);
        return n.noticeId;
    }

    @Transactional
    public void update(long id, Input in, long adminUserId) {
        Flow f = flow.lock(KIND, id, in.rowVersion());
        DisplayFlowService.requireEditable(f);
        if (in.type() != null && !in.type().equals(f.typeCd)) throw DisplayFlowService.invalid("유형은 만든 뒤 바꿀 수 없습니다.");
        Notice n = row(in, f.typeCd);
        requireIncident(n.piiBreachIncidentNo, false);
        if (!n.postStartAt.equals(f.startAt) && flow.visible(KIND, id)) throw DisplayFlowService.invalid("보이는 동안에는 시작 시각을 바꿀 수 없습니다.");
        n.noticeId = id;
        mapper.updateNotice(n);
        f.startAt = n.postStartAt;
        f.endAt = n.postEndAt;
        flow.saved(KIND, f, adminUserId, flow.now());
    }

    /** 유출 공지는 "개인정보 유출 대응"에 등록된 사고에만 쓴다. 고객의 모든 쪽 위에 띠가 뜨기 때문이다 */
    private List<Map<String, Object>> requireIncident(String incidentNo, boolean mustBeOpen) {
        if (incidentNo == null) return List.of();
        List<Map<String, Object>> steps;
        try {
            steps = breaches.detail(incidentNo).steps();
        } catch (BusinessException e) {
            if (e.code() != ErrorCode.AUDIT_LOG_NOT_FOUND) throw e;
            throw DisplayFlowService.invalid("등록되지 않은 유출 사고 번호입니다. 개인정보 유출 대응에서 먼저 등록해 주세요.");
        }
        if (steps.stream().noneMatch(s -> "DETECTED".equals(s.get("step"))))
            throw DisplayFlowService.invalid("등록되지 않은 유출 사고 번호입니다. 개인정보 유출 대응에서 먼저 등록해 주세요.");
        if (mustBeOpen && steps.stream().anyMatch(s -> "CLOSED".equals(s.get("step")))) throw DisplayFlowService.state("이미 끝난 사고입니다.");
        return steps;
    }

    private static Notice row(Input in, String type) {
        Notice n = new Notice();
        n.noticeTypeCd = type;
        n.noticeTitleNm = DisplayFlowService.text(in.title(), 100, "제목");
        n.noticeBodyCn = DisplayFlowService.text(in.body(), BODY_MAX, "본문");
        if (in.startAt() == null) throw DisplayFlowService.invalid("시작 시각을 정해 주세요.");
        DisplayFlowService.period(in.startAt(), in.endAt(), "게시 기간");
        n.postStartAt = in.startAt();
        n.postEndAt = in.endAt();
        n.topFixedYn = Boolean.TRUE.equals(in.topFixed()) ? "Y" : "N";
        if (BREACH.equals(type)) {
            if (in.incidentNo() == null || !in.incidentNo().matches("PIB\\d{8}-\\d{2}")) throw DisplayFlowService.invalid("유출 사고 번호를 적어 주세요.");
            if (in.endAt() == null || in.endAt().isBefore(in.startAt().plusDays(30))) throw DisplayFlowService.invalid("유출 공지는 30일 이상 게시해야 합니다.");
            if ("N".equals(n.topFixedYn)) throw DisplayFlowService.invalid("유출 공지는 맨 위에 고정해야 합니다.");
            n.piiBreachIncidentNo = in.incidentNo();
        } else if (in.incidentNo() != null) throw DisplayFlowService.invalid("사고 번호는 유출 공지에만 적습니다.");
        return n;
    }

    @Transactional
    public void requestReview(long id, Integer rowVersion, long adminUserId) {
        flow.requestReview(KIND, flow.lock(KIND, id, rowVersion), adminUserId, flow.now());
    }

    @Transactional
    public void approve(long id, Integer rowVersion, String reason, String detail, long adminUserId) {
        Flow f = flow.lock(KIND, id, rowVersion);
        String incidentNo = mapper.findNotice(id).piiBreachIncidentNo;
        List<Map<String, Object>> steps = requireIncident(incidentNo, !flow.visible(KIND, id));   // 이미 보이는 공지는 끝난 사고여도 바로잡을 수 있다
        if (steps.stream().anyMatch(s -> "DETECTED".equals(s.get("step")) && ((Number) s.get("adminUserId")).longValue() == adminUserId))
            throw new BusinessException(ErrorCode.DISPLAY_SAME_ADMIN, "직접 등록한 유출 사고의 공지는 다른 관리자가 승인합니다.");
        flow.approve(KIND, f, adminUserId, content(id), reason, detail, flow.now());
    }

    @Transactional
    public void reject(long id, Integer rowVersion, String reason) {
        flow.reject(KIND, flow.lock(KIND, id, rowVersion), reason, flow.now());
    }

    @Transactional
    public void unschedule(long id, Integer rowVersion) {
        flow.unschedule(KIND, flow.lock(KIND, id, rowVersion), flow.now());
    }

    @Transactional
    public void emergencyHide(long id, Integer rowVersion, String reason) {
        flow.emergencyHide(KIND, flow.lock(KIND, id, rowVersion), reason, flow.now());
    }

    @Transactional
    public void revoke(long id, Integer rowVersion, String reason) {
        flow.revoke(KIND, flow.lock(KIND, id, rowVersion), reason, flow.now());
    }

    @Transactional
    public void delete(long id, Integer rowVersion, long adminUserId) {
        flow.delete(KIND, flow.lock(KIND, id, rowVersion), adminUserId, flow.now());
    }

    Map<String, Object> content(long id) {
        Notice n = require(id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("type", n.noticeTypeCd);
        out.put("title", n.noticeTitleNm);
        out.put("body", n.noticeBodyCn);
        out.put("topFixed", "Y".equals(n.topFixedYn));
        out.put("startAt", n.postStartAt.toString());
        out.put("endAt", n.postEndAt == null ? null : n.postEndAt.toString());
        return out;
    }

    private Notice require(long id) {
        Notice n = mapper.findNotice(id);
        if (n == null) throw DisplayFlowService.notFound(KIND);
        return n;
    }

    @Transactional(readOnly = true)
    public Page search(String status, String type, String keyword, Integer page, Integer size) {
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.clamp(size, 1, 100);
        List<Map<String, Object>> rows = mapper.search(KIND, status, type, keyword, Math.multiplyExact(p - 1, n), n);
        for (Map<String, Object> r : rows) for (String k : List.of("visible", "topFixed")) r.put(k, DisplayQueryService.yes(r.get(k)));
        return new Page(rows, mapper.countSearch(KIND, status, type, keyword), p, n);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(long id, long adminUserId, List<String> permissions) {
        Notice n = require(id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("noticeId", id);
        out.put("type", n.noticeTypeCd);
        out.put("title", n.noticeTitleNm);
        out.put("body", n.noticeBodyCn);
        out.put("topFixed", "Y".equals(n.topFixedYn));
        out.put("incidentNo", n.piiBreachIncidentNo);
        out.put("changedItems", flow.changedItems(KIND, id, content(id)));
        out.putAll(flow.head(KIND, mapper.findFlow(KIND, id), adminUserId, permissions));
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> versions(long id) {
        return flow.versions(KIND, id);
    }
}
