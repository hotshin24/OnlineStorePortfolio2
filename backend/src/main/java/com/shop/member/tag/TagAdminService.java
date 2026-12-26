package com.shop.member.tag;

import com.shop.admin.web.AdminWorkLog;
import com.shop.common.history.DataChangeLog;
import com.shop.common.persistence.Audited;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberPolicy;
import com.shop.member.service.MemberLockSupport;
import com.shop.member.tag.TagAdminMapper.AssignmentRow;
import com.shop.member.tag.TagAdminMapper.ManualTag;
import com.shop.member.tag.TagAdminMapper.TagRow;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 회원 태그 만들기와 손으로 붙이기 (C-401 A, C-408 A).
 * 구매 관심은 조건으로만, 응대와 행사 참여는 손으로만 붙는다. 여러 회원에게 한꺼번에 붙이는 길은 두지 않는다.
 * 잠금 차례: 회원 → 태그 → 붙은 태그
 */
@Service
public class TagAdminService {

    static final String MENU = "MBR_TAG";
    private static final int VALID_DAYS_MAX = 3650;
    private static final Set<String> TYPES = Set.of("PURCHASE_INTEREST", "SERVICE", "CAMPAIGN");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** code와 type은 만들 때만 쓴다. rule은 구매 관심일 때만 */
    public record Input(String code, String name, String type, String desc, JsonNode rule, Integer defaultValidDays, Long responsibleAdminUserId, Long rowVersion) {}
    public record StopInput(String reason, Long rowVersion) {}
    public record AssignInput(Long tagId, String reason) {}

    private final TagAdminMapper mapper;
    private final MemberLockSupport memberLocks;
    private final MemberPolicy policy;
    private final DataChangeLog changes;
    private final AdminWorkLog workLog;
    private final Clock clock;

    public TagAdminService(TagAdminMapper mapper, MemberLockSupport memberLocks, MemberPolicy policy, DataChangeLog changes, AdminWorkLog workLog, Clock clock) {
        this.mapper = mapper;
        this.memberLocks = memberLocks;
        this.policy = policy;
        this.changes = changes;
        this.workLog = workLog;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- 태그

    @Transactional(readOnly = true)
    public List<TagRow> tags() { return mapper.findTags(null); }

    @Transactional(readOnly = true)
    public TagRow tag(long tagId) { return mapper.findTags(tagId).stream().findFirst().orElseThrow(TagAdminService::none); }

    @Transactional
    public long create(Input in, long adminUserId) {
        TagRow t = new TagRow();
        if (in.code() == null || !in.code().matches("[A-Z][A-Z0-9_]{1,49}")) throw bad("태그 코드는 영문 대문자로 시작하고 대문자, 숫자, 밑줄로 2~50자입니다.");
        if (in.type() == null || !TYPES.contains(in.type())) throw bad("태그 유형을 골라 주세요.");
        t.tagCd = in.code();
        t.tagTypeCd = in.type();
        t.tagAssignmentMethodCd = "PURCHASE_INTEREST".equals(in.type()) ? "RULE" : "MANUAL";
        fill(t, in);
        t.assignmentRuleVer = t.assignmentRuleJson == null ? 0 : 1;
        try {
            mapper.insertTag(t);
        } catch (DuplicateKeyException e) {
            throw new BusinessException(ErrorCode.MEMBER_TAG_CODE_DUPLICATE, "이미 있는 태그 코드입니다.");
        }
        workLog.together(adminUserId, MENU, "MBR_TAG", t.tagId, "회원 태그 만들기");
        return t.tagId;
    }

    @Transactional
    public void update(long tagId, Input in, long adminUserId) {
        TagRow t = lock(tagId, in.rowVersion());
        if (in.type() != null && !in.type().equals(t.tagTypeCd) || in.code() != null && !in.code().equals(t.tagCd)) throw bad("태그 코드와 유형은 만든 뒤에 바꿀 수 없습니다.");
        String before = t.assignmentRuleJson;
        fill(t, in);
        if (before != null && !JSON.readTree(before).equals(JSON.readTree(t.assignmentRuleJson))) {
            t.assignmentRuleVer++;
            changes.record("MBR_TAG", tagId, Map.of("ASSIGNMENT_RULE_JSON", new Object[]{before, t.assignmentRuleJson}), "SCREEN", null, null, now());
        }
        save(t);
        workLog.together(adminUserId, MENU, "MBR_TAG", tagId, "회원 태그 고치기");
    }

    /** 멈추면 새로 붙지 않고 읽는 곳에서도 바로 빠진다. 붙어 있던 것은 그날 밤 작업이 뗀다 */
    @Transactional
    public void stop(long tagId, StopInput in, long adminUserId) {
        TagRow t = lock(tagId, in.rowVersion());
        if ("N".equals(t.useYn)) throw changed();
        t.useYn = "N";
        t.stopReasonCn = text(in.reason(), 167, "사용 중지 사유");
        save(t);
        workLog.together(adminUserId, MENU, "MBR_TAG", tagId, "회원 태그 사용 중지");
    }

    @Transactional
    public void resume(long tagId, Long rowVersion, long adminUserId) {
        TagRow t = lock(tagId, rowVersion);
        if ("Y".equals(t.useYn)) throw changed();
        t.useYn = "Y";
        t.stopReasonCn = null;
        save(t);
        workLog.together(adminUserId, MENU, "MBR_TAG", tagId, "회원 태그 다시 사용");
    }

    private void fill(TagRow t, Input in) {
        t.tagNm = text(in.name(), 34, "태그 이름");
        t.tagDesc = text(in.desc(), 167, "용도 설명");
        if (in.defaultValidDays() != null && (in.defaultValidDays() < 1 || in.defaultValidDays() > VALID_DAYS_MAX)) throw bad("기본 유효 일수는 1~" + VALID_DAYS_MAX + "일입니다.");
        if ("CAMPAIGN".equals(t.tagTypeCd) && in.defaultValidDays() == null) throw bad("행사 참여 태그는 유효 일수가 필요합니다.");
        t.defaultValidDayCnt = in.defaultValidDays();
        if (in.responsibleAdminUserId() != null && !mapper.isActiveAdmin(in.responsibleAdminUserId())) throw bad("담당 관리자를 확인해 주세요.");
        t.responsibleAdminUserId = in.responsibleAdminUserId();
        boolean rule = "RULE".equals(t.tagAssignmentMethodCd);
        if (rule != (in.rule() != null && !in.rule().isNull())) throw bad(rule ? "구매 관심 태그는 조건이 필요합니다." : "조건은 구매 관심 태그에만 둘 수 있습니다.");
        t.assignmentRuleJson = rule ? checked(in.rule().toString()) : null;
    }

    private String checked(String json) {
        TagRule r;
        try {
            r = TagRule.parse(json);
        } catch (IllegalArgumentException e) {
            throw bad(e.getMessage());
        }
        if (r.days() > policy.tagRuleMaxDays()) throw bad("구매 기간은 " + policy.tagRuleMaxDays() + "일까지입니다.");
        if (r.categoryPath() != null && !mapper.categoryExists(r.categoryPath())) throw bad("없는 분류입니다: " + r.categoryPath());
        if (r.brandCd() != null && !mapper.brandExists(r.brandCd())) throw bad("없는 브랜드입니다: " + r.brandCd());
        if (r.seasonCd() != null && !mapper.seasonExists(r.seasonCd())) throw bad("없는 시즌입니다: " + r.seasonCd());
        return json;
    }

    private TagRow lock(long tagId, Long rowVersion) {
        TagRow t = mapper.lockTag(tagId);
        if (t == null) throw none();
        if (rowVersion == null || rowVersion != t.rowVer) throw changed();
        return t;
    }

    private void save(TagRow t) { RowVersions.requireUpdated(mapper.updateTag(t), "MBR_TAG", t.tagId); }

    // ---------------------------------------------------------------- 회원에게 붙은 태그

    /** 이름과 연락처가 없다. 회원번호로만 찾는다 */
    @Transactional(readOnly = true)
    public List<AssignmentRow> assignments(String memberNo) { return mapper.findAssignments(memberId(memberNo)); }

    public long memberId(String memberNo) {
        Long id = mapper.findMemberId(memberNo);
        if (id == null) throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND, "없는 회원번호입니다.");
        return id;
    }

    /** 응대와 행사 참여만. 붙였다고 기획전이 보이는 것은 아니다: 읽는 곳이 회원의 맞춤 기획전 동의를 따로 본다 */
    @Transactional
    public long assign(String memberNo, AssignInput in, long adminUserId) {
        String reason = text(in.reason(), 167, "붙이는 사유");
        if (in.tagId() == null) throw bad("태그를 골라 주세요.");
        long memberId = memberId(memberNo);
        memberLocks.lockShared(memberId);
        if (!mapper.isActiveMember(memberId)) throw new BusinessException(ErrorCode.MEMBER_TAG_NOT_ASSIGNABLE, "정상 회원에게만 태그를 붙일 수 있습니다.");
        TagRow t = mapper.lockTagShared(in.tagId());
        if (t == null) throw none();
        if (!"Y".equals(t.useYn)) throw new BusinessException(ErrorCode.MEMBER_TAG_NOT_ASSIGNABLE, "사용을 멈춘 태그입니다.");
        if (!"MANUAL".equals(t.tagAssignmentMethodCd)) throw new BusinessException(ErrorCode.MEMBER_TAG_NOT_ASSIGNABLE, "구매 관심 태그는 조건으로만 붙습니다. 손으로 붙일 수 없습니다.");
        LocalDateTime now = now();
        ManualTag m = new ManualTag();
        m.memberId = memberId;
        m.tagId = t.tagId;
        m.assignedAt = now;
        m.adminUserId = adminUserId;
        m.assignmentReasonCn = reason;
        m.validUntilAt = t.defaultValidDayCnt == null ? null : now.plusDays(t.defaultValidDayCnt);
        if (mapper.hasOpen(memberId, t.tagId)) throw already();
        try {
            mapper.insertManual(m);
        } catch (DuplicateKeyException e) {
            throw already();   // 두 관리자가 거의 함께 눌렀다
        }
        workLog.together(adminUserId, MENU, "MBR_MEMBER_TAG", m.memberTagId, "회원 태그 붙이기");
        return m.memberTagId;
    }

    /** 조건으로 붙은 것은 손으로 떼지 않는다: 다음 밤에 다시 붙어 뗀 뜻이 사라진다. 조건을 고치거나 태그를 멈춘다 */
    @Transactional
    public void release(String memberNo, long memberTagId, long adminUserId) {
        long memberId = memberId(memberNo);
        AssignmentRow a = mapper.lockAssignment(memberId, memberTagId);
        if (a == null) throw none();
        if (a.releasedAt != null) throw changed();
        if (!"MANUAL".equals(a.tagAssignmentMethodCd)) throw new BusinessException(ErrorCode.MEMBER_TAG_NOT_ASSIGNABLE, "조건으로 붙은 태그는 조건을 고치거나 태그를 멈춰 떼어 주세요.");
        mapper.releaseByAdmin(memberTagId, adminUserId, now(), new Audited() {});
        workLog.together(adminUserId, MENU, "MBR_MEMBER_TAG", memberTagId, "회원 태그 떼기");
    }

    // ---------------------------------------------------------------- 도우미

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static String text(String v, int max, String name) {
        String s = Objects.requireNonNullElse(v, "").strip();
        if (s.isEmpty() || s.length() > max) throw bad(name + "는 1~" + max + "자로 적어 주세요.");
        return s;
    }

    private static BusinessException bad(String m) { return new BusinessException(ErrorCode.INVALID_REQUEST, m); }
    private static BusinessException none() { return new BusinessException(ErrorCode.MEMBER_TAG_NOT_FOUND, "없는 태그입니다."); }
    private static BusinessException changed() { return new BusinessException(ErrorCode.MASTER_CHANGED, "그사이 바뀌었습니다. 화면을 다시 불러오세요."); }
    private static BusinessException already() { return new BusinessException(ErrorCode.MEMBER_TAG_ALREADY_ASSIGNED, "이미 붙어 있는 태그입니다."); }
}
