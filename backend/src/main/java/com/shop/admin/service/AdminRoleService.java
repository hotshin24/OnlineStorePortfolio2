package com.shop.admin.service;

import com.shop.admin.domain.AdminAccountRows.Hist;
import com.shop.admin.domain.AdminRoleRows.PermissionRow;
import com.shop.admin.domain.AdminRoleRows.ReviewTarget;
import com.shop.admin.domain.AdminRoleRows.RolePermission;
import com.shop.admin.domain.AdminRoleRows.RoleRow;
import com.shop.admin.mapper.AdminRoleMapper;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 역할 관리와 접근 권한 정기 점검 (관리자 AD-12 A·AD-19 A·AD-25 A, 구현 IM-445 A~IM-447 A).
 * <ul>
 *   <li>만들기: 코드 형식·UK·재사용 금지 값(ADMIN_ROLE_CD)이면 409, 이력 ROLE_CREATED.</li>
 *   <li>이름·설명 수정과 재개는 권한 변경 이력 유형이 없어 관리자 작업 로그(UPDATE, STATUS_CHANGE)에 남긴다. 컨트롤러가 커밋 뒤 쓴다.</li>
 *   <li>사용 중지: 회수되지 않은 보유자가 있으면 409, 이력 ROLE_STOPPED, 재개는 ROLE_RESUMED(AD-52 A). 역할 부여는 역할 행을 공유 잠금으로 읽어 중지와 차례가 맞는다.</li>
 *   <li>권한 표 저장: 역할 행 잠금 뒤 지금 행과 차이만 추가·삭제, 행마다 이력. 같은 메뉴 조회 없이 다른 동작 400, 사용 중지 역할 409,
 *       요청한 관리자가 그 역할을 효력 있게 가지면 409(AD-12 A).</li>
 *   <li>정기 점검: 대상은 회수되지 않은 역할 보유 줄과 개인정보 권한·차단 대상 권한 표시. 완료는 관리자 작업 로그 PERMISSION_REVIEW (컨트롤러).</li>
 * </ul>
 */
@Service
public class AdminRoleService {

    private static final Pattern ROLE_CD = Pattern.compile("^[A-Z][A-Z0-9_]{1,29}$");

    public record RoleDetail(RoleRow role, List<Long> permissionIds) {}

    public record PermissionsSaved(long adminRoleId, List<Long> permissionIds, List<Long> added, List<Long> removed) {}

    public record Review(List<ReviewTarget> targets, int adminCnt, int piiHolderCnt, int isolationHolderCnt,
                         LocalDateTime lastReviewedAt, LocalDate nextDueDt) {}

    private final AdminRoleMapper mapper;
    private final Clock clock;
    /** 접근 권한 정기 점검 주기는 ADMIN_POLICY PERMISSION_REVIEW_CYCLE (12개월, AD-25 A, 구현 IM-568 A) */
    private final com.shop.admin.AdminPolicy policy;

    public AdminRoleService(AdminRoleMapper mapper, Clock clock, com.shop.admin.AdminPolicy policy) {
        this.policy = policy;
        this.mapper = mapper;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ 조회

    public List<RoleRow> roles() {
        return mapper.findRoles(now());
    }

    public RoleDetail role(long adminRoleId) {
        RoleRow r = mapper.findRole(adminRoleId, now());
        if (r == null) throw notFound(adminRoleId);
        return new RoleDetail(r, mapper.findRolePermissionIds(adminRoleId));
    }

    public List<PermissionRow> permissions() {
        return mapper.findPermissions();
    }

    // ------------------------------------------------------------------ 역할 (IM-445 A)

    @Transactional
    public RoleRow create(long actorId, String roleCd, String roleNm, String roleDesc, String reasonCd, String reasonCn) {
        LocalDateTime now = now();
        String cd = roleCd == null ? null : roleCd.trim();
        if (cd == null || !ROLE_CD.matcher(cd).matches()) throw invalid("역할 코드는 영문 대문자로 시작하는 대문자·숫자·밑줄 2~30자입니다.");
        String nm = name(roleNm);
        String desc = desc(roleDesc);
        String reason = reasonCd == null ? "PERMISSION_STRUCTURE_CHANGED" : reasonCd;
        checkReason(reason, reasonCn);
        if (mapper.findRoleIdByCd(cd) != null || mapper.existsReservedRoleCd(cd))
            throw new BusinessException(ErrorCode.ADMIN_ROLE_DUPLICATE, "역할 코드 " + cd + "는 이미 쓰였거나 다시 쓸 수 없는 값입니다.");
        RoleRow r = new RoleRow();
        r.roleCd = cd;
        r.roleNm = nm;
        r.roleDesc = desc;
        r.useStatusChangedAt = now;
        mapper.insertRole(r);
        Hist h = hist("ROLE_CREATED", r.adminRoleId, null, actorId, reason, reasonCn, now);
        h.afterValueJson = AdminAccountService.json(map("ROLE_CD", cd, "ROLE_NM", nm, "USE_YN", "Y"));
        mapper.insertHist(h);
        r.useYn = "Y";
        r.holderCnt = 0;
        return r;
    }

    /** 이름·설명 수정. 바뀐 항목 이름을 돌려준다(작업 로그용). 바뀐 것이 없으면 400 */
    @Transactional
    public List<String> updateInfo(long adminRoleId, String roleNm, String roleDesc) {
        RoleRow r = locked(adminRoleId);
        String nm = roleNm == null ? r.roleNm : name(roleNm);
        String desc = roleDesc == null ? r.roleDesc : desc(roleDesc);
        List<String> changed = new ArrayList<>();
        if (!nm.equals(r.roleNm)) changed.add("ROLE_NM");
        if (!java.util.Objects.equals(desc, r.roleDesc)) changed.add("ROLE_DESC");
        if (changed.isEmpty()) throw invalid("바뀐 내용이 없습니다.");
        r.roleNm = nm;
        r.roleDesc = desc;
        mapper.updateRoleInfo(r);
        return changed;
    }

    @Transactional
    public RoleRow stop(long actorId, long adminRoleId, String reasonCd, String reasonCn) {
        LocalDateTime now = now();
        checkReason(reasonCd, reasonCn);
        RoleRow r = locked(adminRoleId);
        if (!"Y".equals(r.useYn)) throw state("이미 사용 중지된 역할입니다.");
        if (mapper.holdsEffectively(actorId, adminRoleId, now)) throw self();
        int holders = mapper.countOpenHolders(adminRoleId);
        if (holders > 0) throw new BusinessException(ErrorCode.ADMIN_ROLE_IN_USE, "회수되지 않은 보유자 " + holders + "명이 있어 사용 중지할 수 없습니다.");
        r.useYn = "N";
        r.useStatusChangedAt = now;
        mapper.updateRoleUse(r);
        Hist h = hist("ROLE_STOPPED", adminRoleId, null, actorId, reasonCd, reasonCn, now);
        h.beforeValueJson = AdminAccountService.json(map("USE_YN", "Y"));
        h.afterValueJson = AdminAccountService.json(map("USE_YN", "N"));
        mapper.insertHist(h);
        return r;
    }

    /** 재개: 권한 변경 이력 ROLE_RESUMED 1행 (관리자 AD-52 A). 사유를 주지 않으면 권한 구조 변경 */
    @Transactional
    public RoleRow resume(long actorId, long adminRoleId, String reasonCd, String reasonCn) {
        LocalDateTime now = now();
        String reason = reasonCd == null ? "PERMISSION_STRUCTURE_CHANGED" : reasonCd;
        checkReason(reason, reasonCn);
        RoleRow r = locked(adminRoleId);
        if ("Y".equals(r.useYn)) throw state("사용 중인 역할입니다.");
        r.useYn = "Y";
        r.useStatusChangedAt = now;
        mapper.updateRoleUse(r);
        Hist h = hist("ROLE_RESUMED", adminRoleId, null, actorId, reason, reasonCn, now);
        h.beforeValueJson = AdminAccountService.json(map("USE_YN", "N"));
        h.afterValueJson = AdminAccountService.json(map("USE_YN", "Y"));
        mapper.insertHist(h);
        return r;
    }

    // ------------------------------------------------------------------ 역할별 권한 (IM-446 A)

    @Transactional
    public PermissionsSaved savePermissions(long actorId, long adminRoleId, List<Long> permissionIds, String reasonCd, String reasonCn) {
        LocalDateTime now = now();
        if (permissionIds == null) throw invalid("권한 ID 목록이 필요합니다(빈 목록이면 모두 뺌).");
        String reason = reasonCd == null ? "PERMISSION_STRUCTURE_CHANGED" : reasonCd;
        checkReason(reason, reasonCn);
        RoleRow r = locked(adminRoleId);
        if (!"Y".equals(r.useYn)) throw state("사용 중지된 역할의 권한은 바꿀 수 없습니다.");
        if (mapper.holdsEffectively(actorId, adminRoleId, now)) throw self();
        Map<Long, PermissionRow> all = mapper.findPermissions().stream().collect(Collectors.toMap(p -> p.adminPermissionId, p -> p));
        TreeSet<Long> want = new TreeSet<>(permissionIds);
        for (Long id : want) if (!all.containsKey(id)) throw invalid("없는 권한 ID: " + id);
        Set<String> readMenus = want.stream().map(all::get).filter(p -> "READ".equals(p.permissionActionCd)).map(p -> p.menuCd).collect(Collectors.toSet());
        for (Long id : want) {
            PermissionRow p = all.get(id);
            if (!"READ".equals(p.permissionActionCd) && !readMenus.contains(p.menuCd))
                throw invalid(p.menuCd + "의 " + p.permissionActionCd + "를 주려면 같은 메뉴의 조회(READ)도 있어야 합니다.");
        }
        TreeSet<Long> have = new TreeSet<>(mapper.findRolePermissionIds(adminRoleId));
        List<Long> added = want.stream().filter(id -> !have.contains(id)).toList();
        List<Long> removed = have.stream().filter(id -> !want.contains(id)).toList();
        for (Long id : removed) {
            mapper.deleteRolePermission(adminRoleId, id);
            mapper.insertHist(hist("ROLE_PERMISSION_REMOVED", adminRoleId, id, actorId, reason, reasonCn, now));
        }
        for (Long id : added) {
            mapper.insertRolePermission(new RolePermission(adminRoleId, id));
            mapper.insertHist(hist("ROLE_PERMISSION_ADDED", adminRoleId, id, actorId, reason, reasonCn, now));
        }
        return new PermissionsSaved(adminRoleId, List.copyOf(want), added, removed);
    }

    // ------------------------------------------------------------------ 정기 점검 (IM-447 A)

    public Review review() {
        List<ReviewTarget> t = mapper.findReviewTargets(now());
        LocalDateTime last = mapper.findLastReviewAt();
        int admins = (int) t.stream().map(x -> x.adminUserId).distinct().count();
        int pii = (int) t.stream().filter(x -> x.piiPermission).map(x -> x.adminUserId).distinct().count();
        int iso = (int) t.stream().filter(x -> x.isolationPermission).map(x -> x.adminUserId).distinct().count();
        LocalDate due = last == null ? LocalDate.now(clock) : last.toLocalDate().plusMonths(policy.permissionReviewCycleMonths());
        return new Review(t, admins, pii, iso, last, due);
    }

    // ------------------------------------------------------------------ 도우미

    private RoleRow locked(long adminRoleId) {
        RoleRow r = mapper.lockRole(adminRoleId);
        if (r == null) throw notFound(adminRoleId);
        return r;
    }

    private Hist hist(String type, long adminRoleId, Long adminPermissionId, long actorId, String reasonCd, String reasonCn, LocalDateTime now) {
        Hist h = new Hist();
        h.accessRightChangeTypeCd = type;
        h.processedAt = now;
        h.adminRoleId = adminRoleId;
        h.adminPermissionId = adminPermissionId;
        h.accessRightChangeReasonCd = reasonCd;
        h.accessRightChangeReasonCn = reasonCn == null || reasonCn.isBlank() ? null : reasonCn.trim();
        h.processedByAdminUserId = actorId;
        return h;
    }

    private static void checkReason(String reasonCd, String reasonCn) {
        if (reasonCd == null || !AdminAccountService.MANUAL_REASONS.contains(reasonCd))
            throw invalid("권한 변경 사유는 " + new TreeSet<>(AdminAccountService.MANUAL_REASONS) + " 중 하나입니다.");
        if ("OTHER".equals(reasonCd) && (reasonCn == null || reasonCn.isBlank())) throw invalid("사유가 기타이면 상세 사유가 필요합니다.");
        if (reasonCn != null && reasonCn.length() > 334) throw invalid("상세 사유는 334자 이하입니다.");
    }

    private static String name(String s) {
        if (s == null || s.isBlank() || s.trim().length() > 34) throw invalid("역할 이름은 1~34자입니다.");
        return s.trim();
    }

    private static String desc(String s) {
        if (s == null || s.isBlank()) return null;
        if (s.trim().length() > 334) throw invalid("역할 설명은 334자 이하입니다.");
        return s.trim();
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static BusinessException invalid(String m) {
        return new BusinessException(ErrorCode.ADMIN_INPUT_INVALID, m);
    }

    private static BusinessException state(String m) {
        return new BusinessException(ErrorCode.ADMIN_ACCOUNT_STATE, m);
    }

    private static BusinessException notFound(long adminRoleId) {
        return new BusinessException(ErrorCode.ADMIN_ROLE_NOT_FOUND, "역할 " + adminRoleId + "이 없습니다.");
    }

    private static BusinessException self() {
        return new BusinessException(ErrorCode.ADMIN_SELF_CHANGE, "자기가 가진 역할은 바꿀 수 없습니다.");
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }
}
