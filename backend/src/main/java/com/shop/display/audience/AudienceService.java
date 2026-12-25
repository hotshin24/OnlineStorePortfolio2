package com.shop.display.audience;

import com.shop.common.code.PolicyValues;
import com.shop.common.code.PolicyKey;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.display.audience.Audience.Target;
import com.shop.display.audience.Audience.Viewer;
import com.shop.display.audience.AudienceMapper.TargetRow;
import com.shop.display.audience.AudienceMapper.ViewerRow;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.*;

/** 기획전의 노출 대상을 저장하고, 보는 사람에게 보여도 되는지 답한다. 가격과 할인은 여기서 다르게 하지 않는다 */
@Service
public class AudienceService {

    private static final int TARGET_MAX = 20, NEW_MEMBER_DAYS_MAX = 365;
    private static final Set<String> TYPES = Set.of("MEMBER_GRADE", "GUEST", "MEMBER", "NEW_MEMBER", "EMPLOYEE", "MEMBER_TAG");

    public record TargetInput(Boolean include, String type, Long gradeId, Long tagId, Integer newMemberDays, LocalDateTime startAt, LocalDateTime endAt, String reason) {}

    private final AudienceMapper mapper;
    private final PolicyValues policy;

    public AudienceService(AudienceMapper mapper, PolicyValues policy) {
        this.mapper = mapper;
        this.policy = policy;
    }

    // ---------------------------------------------------------------- 저장 (기획전 행을 잠근 트랜잭션 안에서)

    /** 통째로 바꾼다. 태그로 여는 기획전에는 전용 할인을 걸 수 없다 (2026-12-25 답: 태그로 가격을 다르게 하지 않는다) */
    @Transactional(propagation = Propagation.MANDATORY)
    public void replace(long exhibitionId, List<TargetInput> in, long adminUserId, LocalDateTime now) {
        List<TargetInput> list = in == null ? List.of() : in;
        if (list.size() > TARGET_MAX) throw invalid("노출 대상은 " + TARGET_MAX + "줄까지입니다.");
        mapper.deleteTargets(exhibitionId);
        for (TargetInput x : list) {
            TargetRow t = row(x);
            t.exhibitionId = exhibitionId;
            t.registeredByAdminUserId = adminUserId;
            try {
                mapper.insertTarget(t);
            } catch (DuplicateKeyException e) {
                throw invalid("같은 대상을 두 번 넣거나, 넣으면서 뺄 수 없습니다.");
            }
        }
        requireNoTagDiscount(exhibitionId, now);
    }

    /** 저장할 때와 승인할 때 본다 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireNoTagDiscount(long exhibitionId, LocalDateTime now) {
        if (mapper.findTargets(exhibitionId).stream().anyMatch(t -> "MEMBER_TAG".equals(t.audienceTypeCd)) && mapper.countDiscounts(exhibitionId, now) > 0)
            throw new BusinessException(ErrorCode.EXHIBITION_TAG_DISCOUNT, "할인 정책이 걸린 기획전은 회원 태그로 대상을 정할 수 없습니다.");
    }

    private TargetRow row(TargetInput x) {
        if (x == null || x.include() == null || x.type() == null || !TYPES.contains(x.type())) throw invalid("노출 대상을 확인해 주세요.");
        if ("MEMBER_GRADE".equals(x.type()) != (x.gradeId() != null) || "MEMBER_TAG".equals(x.type()) != (x.tagId() != null) || x.newMemberDays() != null && !"NEW_MEMBER".equals(x.type()))
            throw invalid("대상의 종류와 고른 값이 맞지 않습니다.");
        if (x.gradeId() != null && !mapper.gradeUsable(x.gradeId())) throw invalid("사용 중인 등급을 골라 주세요.");
        if (x.tagId() != null && !mapper.tagUsable(x.tagId())) throw invalid("사용 중인 태그를 골라 주세요. 응대 태그는 전시에 쓸 수 없습니다.");
        if (x.newMemberDays() != null && (x.newMemberDays() < 1 || x.newMemberDays() > NEW_MEMBER_DAYS_MAX)) throw invalid("신규 회원 기준은 1~" + NEW_MEMBER_DAYS_MAX + "일입니다.");
        if (x.startAt() != null && x.endAt() != null && !x.endAt().isAfter(x.startAt())) throw invalid("대상의 적용 종료는 시작보다 뒤여야 합니다.");
        String reason = x.reason() == null || x.reason().isBlank() ? null : x.reason().strip();
        if (!x.include() && reason == null) throw invalid("빼는 대상은 사유를 적어 주세요.");
        if (reason != null && reason.length() > 167) throw invalid("사유는 167자까지입니다.");
        TargetRow t = new TargetRow();
        t.inclusionTypeCd = x.include() ? "INCLUDE" : "EXCLUDE";
        t.audienceTypeCd = x.type();
        t.gradeId = x.gradeId();
        t.tagId = x.tagId();
        t.newMemberDayCnt = x.newMemberDays();
        t.applyStartAt = x.startAt();
        t.applyEndAt = x.endAt();
        t.targetReasonCn = reason;
        return t;
    }

    public List<TargetRow> targets(long exhibitionId) { return mapper.findTargets(exhibitionId); }

    /** 게시 버전에 함께 담을 사본. 공개 중인 기획전의 대상을 고쳐도 승인 전에는 고객에게 옛 대상이 그대로 쓰인다 */
    public static List<Map<String, Object>> content(List<TargetRow> rows) {
        return rows.stream().map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("include", "INCLUDE".equals(t.inclusionTypeCd));
            m.put("type", t.audienceTypeCd);
            m.put("gradeId", t.gradeId);
            m.put("tagId", t.tagId);
            m.put("newMemberDays", t.newMemberDayCnt);
            m.put("startAt", t.applyStartAt == null ? null : t.applyStartAt.toString());
            m.put("endAt", t.applyEndAt == null ? null : t.applyEndAt.toString());
            return m;
        }).toList();
    }

    // ---------------------------------------------------------------- 읽기

    /** 요청 하나 동안 쓰는 판단. 대상이 있는 기획전을 만났을 때만 회원을 읽는다. 다음 요청에는 다시 읽어, 동의를 거둔 것이 바로 반영된다 */
    public final class Gate {
        private final Long memberId;
        private final LocalDateTime now;
        private Viewer viewer;

        private Gate(Long memberId, LocalDateTime now) {
            this.memberId = memberId;
            this.now = now;
        }

        public boolean allows(JsonNode content) {
            JsonNode ts = content.get("targets");
            if (ts == null || ts.isNull() || ts.isEmpty()) return true;
            if (viewer == null) viewer = viewer(memberId, now);
            return Audience.visible(ts.valueStream().map(AudienceService::target).toList(), viewer, policy.number(PolicyKey.DISPLAY_NEW_MEMBER_DAYS), now);
        }
    }

    /** @param memberId 로그인하지 않았으면 null */
    public Gate gate(Long memberId, LocalDateTime now) { return new Gate(memberId, now); }

    private Viewer viewer(Long memberId, LocalDateTime now) {
        ViewerRow r = memberId == null ? null : mapper.findViewer(memberId);
        return r == null ? Viewer.GUEST : new Viewer(memberId, r.gradeId, r.joinedAt, r.employee, Set.copyOf(mapper.findUsableTagIds(memberId, now)));
    }

    private static Target target(JsonNode t) {
        return new Target(t.get("include").asBoolean(), t.get("type").asString(), number(t, "gradeId"), number(t, "tagId"), number(t, "newMemberDays") == null ? null : t.get("newMemberDays").asInt(), time(t, "startAt"),
                time(t, "endAt"));
    }

    private static Long number(JsonNode t, String k) { return t.get(k) == null || t.get(k).isNull() ? null : t.get(k).asLong(); }

    private static LocalDateTime time(JsonNode t, String k) { return t.get(k) == null || t.get(k).isNull() ? null : LocalDateTime.parse(t.get(k).asString()); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.INVALID_REQUEST, m); }
}
