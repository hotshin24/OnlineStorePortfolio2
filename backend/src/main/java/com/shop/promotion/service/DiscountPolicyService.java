package com.shop.promotion.service;

import com.shop.admin.service.ActionLogWriter;
import com.shop.common.history.DataChangeLog;
import com.shop.common.persistence.NamedLock;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.service.MemberLockSupport;
import com.shop.promotion.PromotionPolicy;
import com.shop.promotion.domain.PromotionRows.Approval;
import com.shop.promotion.domain.PromotionRows.Coupon;
import com.shop.promotion.domain.PromotionRows.Policy;
import com.shop.promotion.domain.PromotionRows.Target;
import com.shop.promotion.mapper.PromotionMapper;
import com.shop.promotion.mapper.PromotionMapper.PolicySearch;
import com.shop.promotion.rule.CouponRules;
import com.shop.promotion.rule.DiscountRules.Benefit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;

/**
 * 쿠폰 할인 정책의 등록·시작 전 수정·결재·중지 (확정설계_마케팅전시.md 1~4장, 8-1). 쿠폰 3종만 다룬다.
 * 결재가 필요한 정책은 저장이 곧 결재 요청이다: 결재 필요 ⇔ 결재 상태 있음(CK)이라 "저장만 하고 요청 전"인 상태가 없다.
 */
@Service
public class DiscountPolicyService {

    /** 회원 쿠폰의 지급(WRITE)과 회수(APPROVE)는 할인 정책과 권한이 다르다 (AD-61 A) */
    static final String MENU = "PRM_DISCOUNT_POLICY", COUPON_MENU = "PRM_MEMBER_COUPON";
    static final Set<String> COUPON_TYPES = Set.of("PRODUCT_COUPON", "CART_COUPON", "DELIVERY_FEE_COUPON");
    private static final Set<String> STOP_REASONS = Set.of("PLANNED_END", "INPUT_ERROR", "OTHER");
    private static final Set<String> REJECTION_REASONS = Set.of("DISCOUNT_TOO_HIGH", "COST_TOO_HIGH", "TARGET_INAPPROPRIATE", "INSUFFICIENT_BASIS", "OTHER");
    private static final int REVOKE_CHUNK = 500;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final MemberLockSupport members;
    private final PromotionMapper mapper;
    private final PromotionPolicy limits;
    private final NamedLock names;
    private final DataChangeLog changes;
    private final ActionLogWriter actions;
    private final CouponRecorder recorder;
    private final DiscountBudgetService budget;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final boolean paymentMethodOpen;
    private final com.shop.freebie.FreebieMapper freebieItems;

    @org.springframework.beans.factory.annotation.Autowired
    public DiscountPolicyService(MemberLockSupport members, PromotionMapper mapper, PromotionPolicy limits, NamedLock names, DataChangeLog changes, ActionLogWriter actions,
                                 CouponRecorder recorder, DiscountBudgetService budget, TransactionTemplate tx, Clock clock,
                                 @Value("${shop.order.payment-method-discount-enabled:false}") boolean paymentMethodOpen, com.shop.freebie.FreebieMapper freebieItems) {
        this.freebieItems = freebieItems;
        this.members = members;
        this.mapper = mapper;
        this.limits = limits;
        this.names = names;
        this.changes = changes;
        this.actions = actions;
        this.recorder = recorder;
        this.budget = budget;
        this.tx = tx;
        this.clock = clock;
        this.paymentMethodOpen = paymentMethodOpen;
    }

    public DiscountPolicyService(MemberLockSupport members, PromotionMapper mapper, PromotionPolicy limits, NamedLock names, DataChangeLog changes, ActionLogWriter actions,
                                 CouponRecorder recorder, DiscountBudgetService budget, TransactionTemplate tx, Clock clock, boolean paymentMethodOpen) {
        this(members, mapper, limits, names, changes, actions, recorder, budget, tx, clock, paymentMethodOpen, null);
    }

    /** 언제나 만들 수 있는 유형. 결제 수단 할인은 주문과 결제가 쓰는 스위치가 켜졌을 때만(PYC-254 A), 사은품과 적립은 그 표가 생긴 뒤에 연다 */
    static final Set<String> OPEN_TYPES = Set.of("PRODUCT_COUPON", "CART_COUPON", "DELIVERY_FEE_COUPON", "INSTANT_DISCOUNT", "BUNDLE_DISCOUNT", "FREEBIE");
    static final String GROUP = "BUNDLE_GROUP", BUNDLE = "BUNDLE_DISCOUNT", PAYMENT_METHOD = "PAYMENT_METHOD_DISCOUNT";
    /** 1차에 결제할 수 있는 수단만. DB는 원클릭과 휴대폰도 받지만 그 결제가 아직 없어 지켜지지 않는 조건이 된다 (PYC-228 A) */
    private static final Set<String> CONDITION_METHODS = Set.of("CARD", "EASY_PAY");
    private static final Set<String> CARD_COMPANIES = Set.of("SHINHAN", "SAMSUNG", "KB_KOOKMIN", "HYUNDAI", "LOTTE", "HANA", "WOORI", "BC", "NH_NONGHYUP");
    private static final Set<String> EASY_PAYS = Set.of("NAVER_PAY", "KAKAO_PAY", "TOSS_PAY", "PAYCO", "SAMSUNG_PAY", "APPLE_PAY");

    /**
     * 대상 한 줄. targetId는 유형에 맞는 표의 ID.
     * 함께 구매는 묶음마다 BUNDLE_GROUP 한 줄(targetId = 묶음 번호, 이름, 최소 수량)을 두고, 포함하는 상품 줄에 그 bundleGroupNo를 적는다
     */
    public record TargetInput(String targetTypeCd, String inclusionTypeCd, long targetId, String exclusionReasonCd, Integer bundleGroupNo, String bundleGroupNm,
                              Integer bundleMinQty) {
        public TargetInput(String targetTypeCd, String inclusionTypeCd, long targetId, String exclusionReasonCd) {
            this(targetTypeCd, inclusionTypeCd, targetId, exclusionReasonCd, null, null, null);
        }
    }

    /**
     * @param requestReason 결재가 필요할 때 꼭 적는 요청 사유
     * @param conditionPaymentMethodCd 결제 수단 할인에만. 카드사는 카드일 때, 간편결제사는 간편결제일 때만 적고 비우면 아무거나
     */
    public record PolicyInput(String typeCd, String managementNm, String customerDisplayNm, String noticeDesc, String benefitMethodCd, Long discountAmt,
                              BigDecimal discountRt, Long maxDiscountAmt, long minPurchaseAmt, LocalDateTime startAt, LocalDateTime endAt,
                              boolean gradeStackable, boolean employeeStackable, Integer newMemberJoinDayCnt, boolean firstPurchaseOnly, boolean employeeExcluded,
                              boolean rejoinRestrictionApplied, String usagePeriodMethodCd, LocalDateTime usageEndAt, Integer usageDayCnt, String issueMethodCd,
                              String publicCouponCd, Integer maxIssueQty, Integer perMemberLimitQty, String perMemberLimitPeriodCd, Long budgetAmt,
                              List<TargetInput> targets, String requestReason, String conditionPaymentMethodCd, String conditionCardCompanyCd, String conditionEasyPayProviderCd,
                              Long freebieItemId, Long substituteFreebieItemId, Integer freebieQty) {
        public PolicyInput(String typeCd, String managementNm, String customerDisplayNm, String noticeDesc, String benefitMethodCd, Long discountAmt,
                           BigDecimal discountRt, Long maxDiscountAmt, long minPurchaseAmt, LocalDateTime startAt, LocalDateTime endAt,
                           boolean gradeStackable, boolean employeeStackable, Integer newMemberJoinDayCnt, boolean firstPurchaseOnly, boolean employeeExcluded,
                           boolean rejoinRestrictionApplied, String usagePeriodMethodCd, LocalDateTime usageEndAt, Integer usageDayCnt, String issueMethodCd,
                           String publicCouponCd, Integer maxIssueQty, Integer perMemberLimitQty, String perMemberLimitPeriodCd, Long budgetAmt,
                           List<TargetInput> targets, String requestReason, String conditionPaymentMethodCd, String conditionCardCompanyCd, String conditionEasyPayProviderCd) {
            this(typeCd, managementNm, customerDisplayNm, noticeDesc, benefitMethodCd, discountAmt, discountRt, maxDiscountAmt, minPurchaseAmt, startAt, endAt,
                 gradeStackable, employeeStackable, newMemberJoinDayCnt, firstPurchaseOnly, employeeExcluded, rejoinRestrictionApplied, usagePeriodMethodCd,
                 usageEndAt, usageDayCnt, issueMethodCd, publicCouponCd, maxIssueQty, perMemberLimitQty, perMemberLimitPeriodCd, budgetAmt, targets, requestReason,
                 conditionPaymentMethodCd, conditionCardCompanyCd, conditionEasyPayProviderCd, null, null, null);
        }
        public PolicyInput(String typeCd, String managementNm, String customerDisplayNm, String noticeDesc, String benefitMethodCd, Long discountAmt,
                           BigDecimal discountRt, Long maxDiscountAmt, long minPurchaseAmt, LocalDateTime startAt, LocalDateTime endAt,
                           boolean gradeStackable, boolean employeeStackable, Integer newMemberJoinDayCnt, boolean firstPurchaseOnly, boolean employeeExcluded,
                           boolean rejoinRestrictionApplied, String usagePeriodMethodCd, LocalDateTime usageEndAt, Integer usageDayCnt, String issueMethodCd,
                           String publicCouponCd, Integer maxIssueQty, Integer perMemberLimitQty, String perMemberLimitPeriodCd, Long budgetAmt,
                           List<TargetInput> targets, String requestReason) {
            this(typeCd, managementNm, customerDisplayNm, noticeDesc, benefitMethodCd, discountAmt, discountRt, maxDiscountAmt, minPurchaseAmt, startAt, endAt, gradeStackable, employeeStackable,
                    newMemberJoinDayCnt, firstPurchaseOnly, employeeExcluded, rejoinRestrictionApplied, usagePeriodMethodCd, usageEndAt, usageDayCnt, issueMethodCd, publicCouponCd, maxIssueQty,
                    perMemberLimitQty, perMemberLimitPeriodCd, budgetAmt, targets, requestReason, null, null, null);
        }
    }

    /** @param availableCouponCnt 지금 중지하며 회수하면 회수될 쿠폰 수 */
    public record Detail(Policy policy, List<Target> targets, List<Approval> approvals, int availableCouponCnt) {}

    /** 결재를 기다리는 요청이 담은 대상. 지금 대상(targets)과 견주도록 코드와 이름을 붙인다 (22번 화면의 "승인하면" 표) */
    public record PendingTarget(String targetTypeCd, String inclusionTypeCd, long targetId, String targetCode, String targetNm, String exclusionReasonCd,
                                Integer bundleGroupNo, String bundleGroupNm, Integer bundleMinQty) {}

    /** @param pendingTargets 대기 중인 결재가 없으면 빈 목록. @param actions 권한이 있는 행위마다 null(지금 할 수 있음) 또는 막힌 까닭 */
    public record AdminDetail(Policy policy, List<Target> targets, List<Approval> approvals, int availableCouponCnt, List<PendingTarget> pendingTargets,
                              Map<String, String> actions) {}

    public AdminDetail withActions(Detail d, long adminId, List<String> permissions) {
        LocalDateTime now = now();
        Policy p = d.policy();
        Approval pending = d.approvals().stream().filter(a -> "PENDING".equals(a.approvalStatusCd)).findFirst().orElse(null);
        Set<Long> involved = pending == null ? Set.of() : mapper.findInvolvedAdmins(p.discountPolicyId);
        Map<String, String> m = new LinkedHashMap<>();
        if (permissions.contains(MENU + ":WRITE")) {
            m.put("update", updateBlocked(p, now));
            m.put("change", changeBlocked(p, pending, now));
            m.put("revokeRequest", decideBlocked(p, pending, adminId, "REVOKED", involved, now));
            m.put("stop", stopBlocked(p));
            if (permissions.contains(COUPON_MENU + ":APPROVE")) m.put("stopAndRevoke", COUPON_TYPES.contains(p.discountPolicyTypeCd) ? stopBlocked(p) : "쿠폰이 아닌 할인에는 회수할 쿠폰이 없습니다.");
        }
        if (permissions.contains(COUPON_MENU + ":WRITE")) m.put("grant", CouponIssueService.isOpen(p, now) ? null : "지금 발급할 수 있는 정책이 아닙니다.");
        if (permissions.contains(MENU + ":APPROVE")) {
            m.put("approve", decideBlocked(p, pending, adminId, "APPROVED", involved, now));
            m.put("reject", decideBlocked(p, pending, adminId, "REJECTED", involved, now));
        }
        return new AdminDetail(p, d.targets(), d.approvals(), d.availableCouponCnt(), pendingTargets(pending), m);
    }

    private List<PendingTarget> pendingTargets(Approval pending) {
        if (pending == null || pending.targetJson == null) return List.of();
        List<TargetInput> in = List.of(JSON.readValue(pending.targetJson, TargetInput[].class));
        List<TargetInput> named = in.stream().filter(t -> !GROUP.equals(t.targetTypeCd())).toList();   // 묶음 줄은 이름이 요청 안에 있다
        Map<String, PromotionMapper.TargetName> names = new HashMap<>();
        if (!named.isEmpty()) for (PromotionMapper.TargetName n : mapper.findTargetNames(named)) names.put(n.targetTypeCd() + ":" + n.targetId(), n);
        return in.stream().map(t -> {
            PromotionMapper.TargetName n = names.get(t.targetTypeCd() + ":" + t.targetId());
            return new PendingTarget(t.targetTypeCd(), t.inclusionTypeCd(), t.targetId(), n == null ? null : n.targetCode(), n == null ? null : n.targetNm(),
                    t.exclusionReasonCd(), t.bundleGroupNo(), t.bundleGroupNm(), t.bundleMinQty());
        }).toList();
    }

    private static String updateBlocked(Policy p, LocalDateTime now) {
        if ("PENDING".equals(p.approvalStatusCd)) return "결재 대기 중인 정책은 고칠 수 없습니다. 요청을 회수한 뒤 고치세요.";
        if (!"Y".equals(p.useYn)) return "중지한 정책은 고칠 수 없습니다.";
        return !now.isBefore(p.policyStartAt) || p.issuedQty > 0 ? "시작했거나 이미 발급한 정책은 고칠 수 없습니다." : null;
    }

    /**
     * @param involved 마지막 승인 뒤(승인받은 적이 없으면 처음부터) 결재를 요청했거나 할인을 넓힌 관리자. 작은 수정을 여러 번 나눠 키웠어도 모두 든다.
     *                 자기가 넓힌 조건을 자기가 승인하는 길을 막는다 (AD-62 A)
     */
    private static String decideBlocked(Policy p, Approval a, long adminId, String status, Set<Long> involved, LocalDateTime now) {
        if (a == null) return "결재 대기 중인 요청이 없습니다.";
        boolean mine = a.requestedByAdminUserId == adminId;
        if ("REVOKED".equals(status) != mine) return mine ? "자신이 요청한 결재는 스스로 결정할 수 없습니다." : "요청한 관리자만 회수할 수 있습니다.";
        if ("REVOKED".equals(status)) return null;
        // 요청자가 아니어도 정책을 등록한 관리자면 결정하지 못한다 (AD-59 A). 다른 담당자를 시켜 다시 요청하는 우회를 막는다
        if (p.registeredByAdminUserId == adminId) return "자신이 등록한 정책은 스스로 결정할 수 없습니다.";
        if (involved.contains(adminId)) return "마지막 승인 뒤에 이 할인을 넓히거나 결재를 요청한 관리자는 스스로 결정할 수 없습니다.";
        if ("REJECTED".equals(status)) return null;
        if (!"Y".equals(p.useYn)) return "중지한 할인은 승인할 수 없습니다.";
        if (a.requestedPolicyRowVer != p.rowVer) return "결재를 요청한 뒤 정책이 바뀌었습니다. 회수하고 다시 요청하세요.";
        return now.isBefore(p.policyEndAt) ? null : "기간이 끝난 정책은 승인할 수 없습니다.";
    }

    /** 회수하기로 하고 중지했는데 사용 가능 쿠폰이 남았으면 이어서 할 수 있다 */
    private static String stopBlocked(Policy p) {
        if (!"Y".equals(p.useYn)) return "Y".equals(p.issuedCouponRevokedYn) ? null : "이미 중지한 정책입니다.";
        return "PENDING".equals(p.approvalStatusCd) ? "결재 대기 중인 정책입니다. 요청을 먼저 회수하세요." : null;
    }

    /** 저장 전 확인. 비용을 계산할 수 없으면 maxDiscountCostAmt가 비고 costBasisCd가 까닭이다 */
    public record Checked(boolean approvalRequired, String approvalTriggerCd, String costBasisCd, Long maxDiscountCostAmt) {}

    public record Page(int page, int size, long totalCnt, List<Policy> items) {}

    public record Stopped(String policyNo, int revokedCnt) {}

    public Page list(PolicySearch q, int page, int size) {
        int s = Math.clamp(size, 1, 100), p = Math.max(page, 1);
        LocalDateTime now = now();
        return new Page(p, s, mapper.countPolicies(q, now), mapper.findPolicies(q, now, s, (p - 1) * s));
    }

    /** 저장하지 않고 입력과 결재 필요 여부만 본다 */
    public Checked check(PolicyInput in) {
        Judged j = judge(fill(new Policy(), in, now()));
        return new Checked(j.required, j.trigger, j.basis, j.cost);
    }

    @Transactional(readOnly = true)
    public Detail detail(String policyNo) {
        long id = id(policyNo);
        LocalDateTime now = now();
        return new Detail(mapper.findPolicy(id, now), mapper.findTargets(id, now), mapper.findApprovals(id), mapper.countAvailable(id));
    }

    @Transactional
    public Detail create(long adminId, PolicyInput in, String ip) {
        LocalDateTime now = now();
        Policy p = fill(new Policy(), in, now);
        p.registeredByAdminUserId = adminId;
        Judged j = judge(p);
        requireReason(j, in.requestReason());
        p.approvalRequiredYn = yn(j.required);
        p.approvalStatusCd = j.required ? "PENDING" : null;
        String prefix = "PRM" + now.format(DateTimeFormatter.ofPattern("yyMM"));
        names.lock(List.of("PRM_POLICY_NO:" + prefix));
        int serial = mapper.findMaxPolicySerial(prefix) + 1;
        if (serial > 9999) throw new BusinessException(ErrorCode.DISCOUNT_POLICY_INVALID, "이번 달에 만들 수 있는 정책 번호를 모두 썼습니다.");
        p.discountPolicyNo = prefix + String.format("%04d", serial);
        mapper.insertPolicy(p);
        mapper.insertRule(p);
        insertTargets(p, in.targets(), p.policyStartAt);
        if (j.required) request(p, j, adminId, in.targets(), in.requestReason(), "INITIAL_START", now, 0);
        log(adminId, "CREATE", p, ip, now);
        return detail(p.discountPolicyNo);
    }

    /** 시작 전 수정. 결재 대기 중이면 먼저 회수한다. 마지막으로 승인받은 값보다 커진 곳이 없으면 승인을 그대로 둔다 (8-1) */
    @Transactional
    public Detail update(long adminId, String policyNo, long seenRowVer, PolicyInput in, String ip) {
        LocalDateTime now = now();
        Policy old = lock(policyNo, seenRowVer);
        allow(updateBlocked(old, now));
        List<Target> oldTargets = mapper.findTargets(old.discountPolicyId, now);
        Policy p = fill(new Policy(), in, now);
        if (!p.discountPolicyTypeCd.equals(old.discountPolicyTypeCd)) throw invalid("할인 종류는 바꿀 수 없습니다.");
        p.discountPolicyId = old.discountPolicyId;
        p.discountPolicyNo = old.discountPolicyNo;
        p.rowVer = old.rowVer;
        Judged j = judge(p);
        Approval approved = mapper.findLastApproved(p.discountPolicyId);
        boolean approvedBefore = approved != null;
        boolean sameTerms = terms(old, inputs(oldTargets)).equals(terms(p, in.targets()));
        boolean keep = "APPROVED".equals(old.approvalStatusCd) && !enlarged(approved, p, in.targets());
        // 줄인 뒤 다른 조건을 키웠는데 어느 한도도 넘지 않으면 결재 필요 사유로 고를 값이 없다. 저장을 거절한다 (8-1)
        if (approvedBefore && !keep && !j.required) throw state("결재받은 조건보다 커진 곳이 있지만 결재 사유를 고를 수 없습니다. 이 정책을 중지하고 새로 만드세요.");
        boolean ask = !keep && j.required;
        if (ask) requireReason(j, in.requestReason());
        p.approvalRequiredYn = yn(keep || ask);
        p.approvalStatusCd = keep ? "APPROVED" : ask ? "PENDING" : null;
        RowVersions.requireUpdated(mapper.updatePolicy(p), "PRM_DISCOUNT_POLICY", p.discountPolicyId);
        if (mapper.updateRule(p) == 0) throw state("이미 발급한 정책은 고칠 수 없습니다.");
        if (!sameTerms) {
            mapper.deleteTargets(p.discountPolicyId);
            mapper.deleteBundleGroups(p.discountPolicyId);
            insertTargets(p, in.targets(), p.policyStartAt);
        }
        if (ask) request(p, j, adminId, in.targets(), in.requestReason(), approvedBefore ? "CHANGE_BEFORE_START" : "INITIAL_START", now, old.rowVer + 1);
        recordChanges(old, p, now);
        logUpdate(adminId, p, enlarged(snapshot(old, inputs(oldTargets)), p, in.targets()), ip, now);
        return detail(policyNo);
    }

    /** 시작 뒤에 고칠 수 있는 것 (PM-37 A, PM-169 A). 바꾸지 않을 칸에도 지금 값을 보낸다. targets가 null이면 대상은 그대로. requestReason은 결재가 필요할 때 */
    public record RunningInput(String managementNm, String customerDisplayNm, String noticeDesc, LocalDateTime endAt, Integer maxIssueQty, Long budgetAmt,
                               List<TargetInput> targets, String requestReason) {}

    /**
     * 시작 뒤 수정: 이름과 유의 사항, 종료 일시, 총 발급 수 늘리기, 예산, 상품 대상 추가·제외. 할인 내용과 회원 조건은 바꾸지 못한다.
     * 결재가 필요하면 바꿀 조건을 결재 이력에만 적고 정책은 그대로 둔다 (PM-198 A). 기다리는 동안은 이미 승인된 조건과 기간만 적용되고,
     * 원래 종료일이 지나면 할인은 끝나며 승인할 수 없다. 승인하는 트랜잭션에서 그 조건을 옮긴다
     */
    @Transactional
    public Detail change(long adminId, String policyNo, long seenRowVer, RunningInput in, String ip) {
        LocalDateTime now = now();
        Policy old = lock(policyNo, seenRowVer);
        allow(changeBlocked(old, mapper.lockPendingApproval(old.discountPolicyId), now));
        Policy p = mapper.findPolicy(old.discountPolicyId, now);
        p.managementNm = required(in.managementNm(), 100, "관리 이름");
        p.customerDisplayNm = required(in.customerDisplayNm(), 50, "고객 표시 이름");
        p.noticeDesc = text(in.noticeDesc(), 667, "유의 사항");
        if (in.endAt() == null || !in.endAt().isAfter(now)) throw invalid("끝나는 때는 지금보다 뒤여야 합니다. 바로 끝내려면 중지하세요.");
        if (p.usageEndAt != null && in.endAt().isAfter(p.usageEndAt)) throw invalid("쿠폰의 사용 종료보다 늦게까지 발급할 수 없습니다.");
        p.policyEndAt = in.endAt();
        p.maxIssueQty = positive(in.maxIssueQty(), "총 발급 수");
        if (p.maxIssueQty != null && (old.maxIssueQty == null || p.maxIssueQty < old.maxIssueQty)) throw invalid("시작한 뒤에는 총 발급 수를 늘리기만 할 수 있습니다.");
        if ((in.budgetAmt() == null) != (old.budgetAmt == null)) throw invalid("시작한 뒤에는 예산을 새로 만들거나 없앨 수 없습니다.");
        p.budgetAmt = in.budgetAmt();
        List<Target> rows = mapper.findTargets(p.discountPolicyId, now);
        List<TargetInput> before = inputs(rows), after = in.targets() == null ? before : checked(p.discountPolicyTypeCd, in.targets());
        List<TargetInput> added = after.stream().filter(t -> !before.contains(t)).toList(), removed = before.stream().filter(t -> !after.contains(t)).toList();
        if (java.util.stream.Stream.concat(added.stream(), removed.stream()).anyMatch(t -> "MEMBER_GRADE".equals(t.targetTypeCd())))
            throw invalid("시작한 뒤에는 회원 등급 조건을 바꿀 수 없습니다.");
        if (java.util.stream.Stream.concat(added.stream(), removed.stream()).anyMatch(t -> GROUP.equals(t.targetTypeCd())))
            throw invalid("시작한 뒤에는 상품 묶음의 이름과 최소 수량, 번호를 바꿀 수 없습니다.");

        Judged j = judge(p);
        boolean approved = "APPROVED".equals(old.approvalStatusCd);
        boolean beyond = approved && enlarged(mapper.findLastApproved(p.discountPolicyId), p, after);
        if (beyond && !j.required) throw state("결재받은 조건보다 커진 곳이 있지만 결재 사유를 고를 수 없습니다. 이 정책을 중지하고 새로 만드세요.");
        if (approved ? beyond : j.required) {
            // 이름은 결재 이력에 남지 않으므로 함께 바꾸면 결정하는 사람이 알 수 없다
            if (!Objects.equals(old.managementNm, p.managementNm) || !Objects.equals(old.customerDisplayNm, p.customerDisplayNm) || !Objects.equals(old.noticeDesc, p.noticeDesc))
                throw invalid("결재가 필요한 변경입니다. 이름과 유의 사항은 따로 저장하세요.");
            requireReason(j, in.requestReason());
            request(p, j, adminId, after, in.requestReason(), AFTER_START, now, old.rowVer);
            log(adminId, "UPDATE", p, ip, now);
            return detail(policyNo);
        }
        apply(adminId, old, p, rows, after, enlarged(snapshot(old, before), p, after), ip, now);
        return detail(policyNo);
    }

    private static final String AFTER_START = "CHANGE_AFTER_START";

    /** 시작한 정책에 새 조건을 옮긴다. 바로 저장할 때와 승인할 때가 같은 길을 쓴다 */
    private void apply(long adminId, Policy old, Policy p, List<Target> rows, List<TargetInput> after, boolean enlarged, String ip, LocalDateTime now) {
        List<TargetInput> before = inputs(rows);
        if (p.budgetAmt != null) budget.resize(p.discountPolicyId, p.budgetAmt, now);
        RowVersions.requireUpdated(mapper.updatePolicy(p), "PRM_DISCOUNT_POLICY", p.discountPolicyId);
        mapper.updateMaxIssue(p);
        for (int i = 0; i < rows.size(); i++) {
            if (after.contains(before.get(i))) continue;
            rows.get(i).targetApplyEndAt = now;
            RowVersions.requireUpdated(mapper.closeTarget(rows.get(i)), "PRM_DISCOUNT_POLICY_TARGET", rows.get(i).discountPolicyTargetId);
        }
        insertTargets(p, after.stream().filter(t -> !before.contains(t)).toList(), now);
        recordChanges(old, p, now);
        logUpdate(adminId, p, enlarged, ip, now);
    }

    private static String changeBlocked(Policy p, Approval pending, LocalDateTime now) {
        if (!"Y".equals(p.useYn)) return "중지한 정책은 고칠 수 없습니다.";
        if (!now.isAfter(p.policyStartAt)) return "아직 시작하지 않은 정책입니다.";
        if (!now.isBefore(p.policyEndAt)) return "기간이 끝난 정책은 고칠 수 없습니다.";
        if (pending != null) return "결재를 기다리는 변경이 있습니다. 결정이 나거나 요청을 회수한 뒤 고치세요.";
        return p.approvalStatusCd == null || "APPROVED".equals(p.approvalStatusCd) ? null : "승인되지 않은 정책은 고칠 수 없습니다.";
    }

    /** 승인. 요청자는 결정할 수 없고, 요청 뒤 정책이 바뀌었으면 거절한다 (PM-38 A) */
    @Transactional
    public Detail approve(long adminId, String policyNo, long seenRowVer, String comment, String ip) {
        return decide(adminId, policyNo, seenRowVer, "APPROVED", null, comment, ip);
    }

    /** 반려는 사유 코드와 설명을 모두 적는다 (PM-187 B) */
    @Transactional
    public Detail reject(long adminId, String policyNo, long seenRowVer, String reasonCd, String comment, String ip) {
        if (!REJECTION_REASONS.contains(String.valueOf(reasonCd))) throw invalid("반려 사유를 고르세요.");
        required(comment, 334, "반려 설명");
        return decide(adminId, policyNo, seenRowVer, "REJECTED", reasonCd, comment, ip);
    }

    @Transactional
    public Detail revokeRequest(long adminId, String policyNo, long seenRowVer, String ip) {
        return decide(adminId, policyNo, seenRowVer, "REVOKED", null, null, ip);
    }

    private Detail decide(long adminId, String policyNo, long seenRowVer, String status, String rejectionReasonCd, String comment, String ip) {
        LocalDateTime now = now();
        Policy p = lock(policyNo, seenRowVer);
        Approval a = mapper.lockPendingApproval(p.discountPolicyId);
        allow(decideBlocked(p, a, adminId, status, mapper.findInvolvedAdmins(p.discountPolicyId), now));
        a.approvalStatusCd = status;
        a.decidedByAdminUserId = adminId;
        a.decidedAt = now;
        a.rejectionReasonCd = rejectionReasonCd;
        a.decisionCommentDesc = text(comment, 334, "결정 의견");
        RowVersions.requireUpdated(mapper.decideApproval(a), "PRM_DISCOUNT_POLICY_APPROVAL_HIST", a.discountPolicyApprovalHistId);
        if (AFTER_START.equals(a.approvalRequestTypeCd)) {
            if ("APPROVED".equals(status)) applyRequested(adminId, p, a, ip, now);   // 반려하거나 회수하면 정책은 그대로다
        } else {
            p.approvalStatusCd = status;
            RowVersions.requireUpdated(mapper.updateApprovalStatus(p), "PRM_DISCOUNT_POLICY", p.discountPolicyId);
        }
        log(adminId, "STATUS_CHANGE", p, ip, now);
        return detail(policyNo);
    }

    /** 승인된 시작 뒤 변경을 정책에 옮긴다. 기다리는 동안 예산을 더 썼거나 새 종료일이 지났으면 여기서 거절된다 */
    @SuppressWarnings("unchecked")
    private void applyRequested(long adminId, Policy old, Approval a, String ip, LocalDateTime now) {
        if (!a.policyEndAt.isAfter(now)) throw state("요청한 종료 일시가 이미 지났습니다. 반려하고 다시 요청하게 하세요.");
        Policy p = mapper.findPolicy(old.discountPolicyId, now);
        p.policyEndAt = a.policyEndAt;
        p.budgetAmt = a.budgetAmt;
        Long max = num(((Map<String, String>) JSON.readValue(a.ruleJson, Map.class)).get("maxIssueQty"));
        p.maxIssueQty = max == null ? null : Math.toIntExact(max);
        p.approvalRequiredYn = "Y";
        p.approvalStatusCd = "APPROVED";
        // 넓혔다는 표시는 요청한 관리자의 것이다. 승인한 관리자를 다음 결재에서 막지 않는다
        apply(adminId, old, p, mapper.findTargets(p.discountPolicyId, now), List.of(JSON.readValue(a.targetJson, TargetInput[].class)), false, ip, now);
    }

    /**
     * 중지 2단계: ① 중지와 회수 여부를 커밋해 새 발급을 막고 ② 사용 가능 쿠폰을 묶음마다 커밋하며 회수한다.
     * ②가 중간에 끊겼으면 같은 요청을 다시 보낸다. 이미 회수하기로 하고 중지한 정책이면 ②만 이어서 한다.
     */
    public Stopped stop(long adminId, String policyNo, long seenRowVer, String reasonCd, String detail, boolean revokeIssued, String ip) {
        if (!STOP_REASONS.contains(String.valueOf(reasonCd))) throw invalid("중지 사유를 고르세요.");
        String memo = text(detail, 334, "중지 상세");
        long id = Objects.requireNonNull(tx.execute(s -> {
            LocalDateTime now = now();
            Policy p = mapper.lockPolicy(id(policyNo));
            if (!"Y".equals(p.useYn)) {
                if (revokeIssued && "Y".equals(p.issuedCouponRevokedYn)) return p.discountPolicyId;
            }
            allow("Y".equals(p.useYn) ? stopBlocked(p) : "이미 중지한 정책입니다.");
            RowVersions.requireUpdated(p.rowVer == seenRowVer ? 1 : 0, "PRM_DISCOUNT_POLICY", p.discountPolicyId);
            if (revokeIssued && !COUPON_TYPES.contains(p.discountPolicyTypeCd)) throw invalid("쿠폰이 아닌 할인에는 회수할 쿠폰이 없습니다.");
            p.stopReasonCd = reasonCd;
            p.stopDetailDesc = memo;
            p.stoppedAt = now;
            p.issuedCouponRevokedYn = yn(revokeIssued);
            RowVersions.requireUpdated(mapper.stopPolicy(p), "PRM_DISCOUNT_POLICY", p.discountPolicyId);
            changes.record("PRM_DISCOUNT_POLICY", p.discountPolicyId, Map.of("USE_YN", new Object[]{"Y", "N"}), "SCREEN", null, memo, now);
            log(adminId, "STATUS_CHANGE", p, ip, now);
            return p.discountPolicyId;
        }));
        int total = 0;
        while (revokeIssued) {
            Chunk n = Objects.requireNonNull(tx.execute(s -> revokeChunk(id, adminId)));
            total += n.revoked;
            if (n.found < REVOKE_CHUNK) break;
        }
        return new Stopped(policyNo, total);
    }

    private record Chunk(int found, int revoked) {}

    private Chunk revokeChunk(long policyId, long adminId) {
        LocalDateTime now = now();
        List<Long> ids = mapper.findAvailableCouponIds(policyId, REVOKE_CHUNK);
        // 상태를 바꾸면 회원 행도 공유로 잠긴다. 회원 → 정책 → 쿠폰 순으로 잡아 주문과 엇갈리지 않게 한다 (D23-28)
        if (!ids.isEmpty()) members.lockShared(mapper.findCouponsByIds(ids).stream().map(c -> c.memberId).toList());
        mapper.lockPolicyShared(policyId);
        int revoked = 0;
        for (Coupon c : ids.isEmpty() ? List.<Coupon>of() : mapper.lockCouponsByIds(ids)) {
            if (!"AVAILABLE".equals(c.couponStatusCd)) continue;   // 읽은 뒤 만료되거나 한 장 회수됨
            c.revocationReasonCd = "POLICY_STOPPED";
            c.statusChangedAt = now;
            RowVersions.requireUpdated(mapper.revokeCoupon(c), "PRM_MEMBER_COUPON", c.memberCouponId);
            recorder.record(c, "REVOKED", "POLICY_STOPPED", "AVAILABLE", "REVOKED", c.rowVer + 1, adminId, null, "REVOKED_COUPON_CNT", now);
            revoked++;
        }
        return new Chunk(ids.size(), revoked);
    }

    // ---------------------------------------------------------------- 결재 판정 (PM-171 A)

    private record Judged(boolean required, String trigger, String basis, Long cost, BigDecimal rateLimit, long costLimit) {}

    private Judged judge(Policy p) {
        BigDecimal rateLimit = limits.approvalDiscountRtLimit().orElseThrow(DiscountPolicyService::undecided);
        long costLimit = limits.approvalBudgetAmtLimit().orElseThrow(DiscountPolicyService::undecided);
        // 무료배송 1장의 최대 할인액(기본 배송비)은 주문 쪽 값이라 주문에 쓰는 기능과 함께 잇는다. 그전에는 계산할 수 없다고 보고 결재를 받는다
        Benefit b = switch (String.valueOf(p.benefitMethodCd)) {
            case "FIXED_AMOUNT" -> new Benefit.Fixed(p.discountAmt);
            case "RATE" -> new Benefit.Rate(p.discountRt, p.maxDiscountAmt);
            default -> null;
        };
        OptionalLong cost = b != null ? CouponRules.maxCost(COUPON_TYPES.contains(p.discountPolicyTypeCd), p.budgetAmt, p.maxIssueQty, b)
                : p.budgetAmt != null ? OptionalLong.of(p.budgetAmt) : OptionalLong.empty();
        boolean rateOver = b instanceof Benefit.Rate r && r.rate().compareTo(rateLimit) > 0;
        boolean costOver = cost.isPresent() && cost.getAsLong() > costLimit;
        String trigger = cost.isEmpty() ? (rateOver ? "RATE_EXCEEDED_COST_NOT_CALCULABLE" : "COST_NOT_CALCULABLE")
                : rateOver && costOver ? "RATE_COST_EXCEEDED" : rateOver ? "RATE_EXCEEDED" : costOver ? "COST_EXCEEDED" : null;
        String basis = p.budgetAmt != null ? "BUDGET_AMOUNT" : !COUPON_TYPES.contains(p.discountPolicyTypeCd) ? "NO_BUDGET" : p.maxIssueQty == null ? "NO_ISSUE_LIMIT" : cost.isEmpty() ? "NO_MAX_DISCOUNT" : "ISSUE_LIMIT";
        return new Judged(trigger != null, trigger, basis, cost.isPresent() ? cost.getAsLong() : null, rateLimit, costLimit);
    }

    /** 결재 이력에 남기거나 앞뒤를 견줄 때 쓰는 조건 사본 */
    private static Approval snapshot(Policy p, List<TargetInput> targets) {
        Approval a = new Approval();
        a.discountRt = p.discountRt;
        a.discountAmt = p.discountAmt;
        a.maxDiscountAmt = p.maxDiscountAmt;
        a.budgetAmt = p.budgetAmt;
        a.policyStartAt = p.policyStartAt;
        a.policyEndAt = p.policyEndAt;
        a.targetJson = JSON.writeValueAsString(targets == null ? List.of() : targets);
        a.ruleJson = JSON.writeValueAsString(rule(p));
        return a;
    }

    private void request(Policy p, Judged j, long adminId, List<TargetInput> targets, String reason, String typeCd, LocalDateTime now, long rowVer) {
        Approval a = snapshot(p, targets);
        a.discountPolicyId = p.discountPolicyId;
        a.approvalRoundSn = mapper.findLastRound(p.discountPolicyId) + 1;
        a.approvalRequestTypeCd = typeCd;
        a.approvalTriggerCd = j.trigger;
        a.requestedByAdminUserId = adminId;
        a.requestedAt = now;
        a.requestReasonDesc = text(reason, 334, "결재 요청 사유");
        a.requestedPolicyRowVer = rowVer;
        a.approvalLimitDiscountRt = j.rateLimit;
        a.approvalLimitBudgetAmt = j.costLimit;
        a.discountCostBasisCd = j.basis;
        a.maxDiscountCostAmt = j.cost;
        mapper.insertApproval(a);
    }

    // ---------------------------------------------------------------- 입력

    private Policy fill(Policy p, PolicyInput in, LocalDateTime now) {
        boolean payment = PAYMENT_METHOD.equals(in.typeCd());
        if (payment && !paymentMethodOpen) throw invalid("결제 수단 할인은 아직 열지 않았습니다.");
        if (!payment && (in.typeCd() == null || !OPEN_TYPES.contains(in.typeCd()))) throw invalid("지원하는 할인 정책 유형을 고르세요.");
        String method = blankToNull(in.conditionPaymentMethodCd()), card = blankToNull(in.conditionCardCompanyCd()), easy = blankToNull(in.conditionEasyPayProviderCd());
        if (!payment && (method != null || card != null || easy != null)) throw invalid("결제 수단 조건은 결제 수단 할인에만 적습니다.");
        if (payment && !CONDITION_METHODS.contains(String.valueOf(method))) throw invalid("결제 수단은 카드와 간편결제 중에서 고르세요.");
        if (card != null && (!"CARD".equals(method) || !CARD_COMPANIES.contains(card))) throw invalid("카드사는 카드일 때만, 목록에서 고릅니다.");
        if (easy != null && (!"EASY_PAY".equals(method) || !EASY_PAYS.contains(easy))) throw invalid("간편결제사는 간편결제일 때만, 목록에서 고릅니다.");
        p.conditionPaymentMethodCd = method;
        p.conditionCardCompanyCd = card;
        p.conditionEasyPayProviderCd = easy;
        boolean coupon = COUPON_TYPES.contains(in.typeCd());
        if (in.startAt() == null || in.endAt() == null || !in.endAt().isAfter(in.startAt())) throw invalid("끝나는 때는 시작보다 뒤여야 합니다.");
        if (!in.startAt().isAfter(now)) throw invalid("시작은 지금보다 뒤여야 합니다.");
        if (in.minPurchaseAmt() < 0) throw invalid("최소 구매 금액은 0원 이상입니다.");
        // 임직원 여부를 담는 회원 자격 표가 아직 없다. 저장만 되고 지켜지지 않는 조건을 만들지 않는다
        if (in.employeeExcluded()) throw invalid("임직원 제외 조건은 회원 자격 정보가 생긴 뒤에 쓸 수 있습니다.");
        p.discountPolicyTypeCd = in.typeCd();
        p.managementNm = required(in.managementNm(), 100, "관리 이름");
        p.customerDisplayNm = required(in.customerDisplayNm(), 50, "고객 표시 이름");
        p.noticeDesc = text(in.noticeDesc(), 667, "유의 사항");
        p.benefitMethodCd = in.benefitMethodCd();
        p.discountAmt = in.discountAmt();
        p.discountRt = in.discountRt();
        p.maxDiscountAmt = in.maxDiscountAmt();
        boolean noAmt = p.discountAmt == null, noRt = p.discountRt == null, noMax = p.maxDiscountAmt == null;
        boolean ok = switch (String.valueOf(p.benefitMethodCd)) {
            case "FIXED_AMOUNT" -> !noAmt && p.discountAmt >= 1 && noRt && noMax;
            case "RATE" -> !noRt && noAmt && p.discountRt.stripTrailingZeros().scale() <= 1 && p.discountRt.compareTo(new BigDecimal("0.1")) >= 0
                    && p.discountRt.compareTo(BigDecimal.valueOf(100)) <= 0 && (noMax || p.maxDiscountAmt >= 1);
            case "null" -> "FREEBIE".equals(in.typeCd()) && noAmt && noRt && noMax;
            case "FREE_SHIPPING" -> "DELIVERY_FEE_COUPON".equals(in.typeCd()) && noAmt && noRt && noMax;
            default -> false;
        };
        if (!ok) throw invalid("할인 방식과 금액이 맞지 않습니다.");
        p.minPurchaseAmt = in.minPurchaseAmt();
        p.policyStartAt = in.startAt();
        p.policyEndAt = in.endAt();
        p.gradeDiscountStackableYn = yn(in.gradeStackable());
        p.employeeDiscountStackableYn = yn(in.employeeStackable());
        p.newMemberJoinDayCnt = positive(in.newMemberJoinDayCnt(), "가입 일수");
        p.firstPurchaseOnlyYn = yn(in.firstPurchaseOnly());
        p.employeeExcludedYn = "N";
        p.rejoinRestrictionAppliedYn = yn(in.rejoinRestrictionApplied());
        p.usagePeriodMethodCd = in.usagePeriodMethodCd();
        p.usageEndAt = in.usageEndAt();
        p.usageDayCnt = positive(in.usageDayCnt(), "사용 일수");
        boolean fixed = "FIXED_END".equals(p.usagePeriodMethodCd) && p.usageEndAt != null && p.usageDayCnt == null && !p.usageEndAt.isBefore(p.policyEndAt);
        boolean days = "DAYS_AFTER_ISSUE".equals(p.usagePeriodMethodCd) && p.usageDayCnt != null && p.usageEndAt == null;
        if (coupon && !fixed && !days) throw invalid("사용 기간이 맞지 않습니다. 고정 종료는 발급이 끝나는 때와 같거나 뒤여야 합니다.");
        p.defaultIssueMethodCd = in.issueMethodCd();
        if (coupon && !Set.of("AUTO", "DOWNLOAD", "CODE_ENTRY", "ADMIN_GRANT").contains(String.valueOf(p.defaultIssueMethodCd))) throw invalid("발급 방법을 고르세요.");
        p.publicCouponCd = in.publicCouponCd() == null || in.publicCouponCd().isBlank() ? null : CouponIssueService.normalize(in.publicCouponCd());
        if ("CODE_ENTRY".equals(p.defaultIssueMethodCd) != (p.publicCouponCd != null)) throw invalid("쿠폰 코드는 코드 입력 방식에만 적습니다.");
        if (p.publicCouponCd != null && !p.publicCouponCd.matches("[A-Z0-9]{4,30}")) throw invalid("쿠폰 코드는 영문 대문자와 숫자 4~30자입니다.");
        p.maxIssueQty = positive(in.maxIssueQty(), "총 발급 수");
        p.perMemberIssueLimitQty = positive(in.perMemberLimitQty(), "1인 발급 수");
        p.perMemberLimitPeriodCd = in.perMemberLimitPeriodCd();
        if ((p.perMemberIssueLimitQty == null) != (p.perMemberLimitPeriodCd == null)
                || p.perMemberLimitPeriodCd != null && !Set.of("ALL", "YEAR", "MONTH").contains(p.perMemberLimitPeriodCd)) throw invalid("1인 발급 수와 기간은 함께 적습니다.");
        if (!coupon && java.util.stream.Stream.of(p.usagePeriodMethodCd, p.usageEndAt, p.usageDayCnt, p.defaultIssueMethodCd, p.publicCouponCd, p.maxIssueQty,
                p.perMemberIssueLimitQty).anyMatch(Objects::nonNull)) throw invalid("사용 기간과 발급 방법, 발급 수는 쿠폰에만 적습니다.");
        if (in.budgetAmt() != null && in.budgetAmt() < 1) throw invalid("예산은 1원 이상입니다.");
        p.budgetAmt = in.budgetAmt();
        p.budgetExhaustionBaseAmt = in.budgetAmt() == null ? null : 1L;
        p.freebieItemId = in.freebieItemId(); p.substituteFreebieItemId = in.substituteFreebieItemId(); p.freebieQty = in.freebieQty();
        if ("FREEBIE".equals(in.typeCd())) {
            if (p.benefitMethodCd != null || p.freebieItemId == null || p.freebieQty == null || p.freebieQty < 1
                    || Objects.equals(p.freebieItemId, p.substituteFreebieItemId)) throw invalid("사은품과 증정 수량, 서로 다른 대체 사은품을 확인하세요.");
            if (p.noticeDesc == null || !p.noticeDesc.contains("소진 시 종료")) throw invalid("사은품 유의 사항에 지급 조건과 소진 시 종료 안내를 적으세요.");
            var item = activeFreebie(p.freebieItemId);
            if (p.substituteFreebieItemId != null) activeFreebie(p.substituteFreebieItemId);
            p.budgetExhaustionBaseAmt = p.budgetAmt == null ? null : Math.max(1L, Math.multiplyExact(item.freebieValueAmt, p.freebieQty));
        } else if (p.freebieItemId != null || p.substituteFreebieItemId != null || p.freebieQty != null) throw invalid("사은품 조건은 사은품 행사에만 적습니다.");
        checked(in.typeCd(), in.targets());
        return p;
    }

    private com.shop.freebie.FreebieRows.Item activeFreebie(long id) {
        var item = freebieItems.shareItem(id);
        if (item == null || !"Y".equals(item.useYn)) throw invalid("사용 중인 사은품을 고르세요.");
        return item;
    }

    private static List<TargetInput> checked(String typeCd, List<TargetInput> targets) {
        List<TargetInput> all = targets == null ? List.of() : targets;
        for (TargetInput t : all) {
            if (!Set.of("STYLE", "STYLE_COLOR", "CATEGORY", "BRAND", "SEASON", "MEMBER_GRADE", GROUP).contains(String.valueOf(t.targetTypeCd()))) throw invalid("대상 유형이 맞지 않습니다.");
            if (!"EXCLUDE".equals(t.inclusionTypeCd()) && !"INCLUDE".equals(t.inclusionTypeCd())) throw invalid("포함과 제외 중에서 고르세요.");
            if ("EXCLUDE".equals(t.inclusionTypeCd()) != (t.exclusionReasonCd() != null)) throw invalid("제외하는 대상에는 사유를 적습니다.");
        }
        if (all.stream().map(DiscountPolicyService::key).distinct().count() != all.size()) throw invalid("같은 대상을 두 번 넣었습니다.");
        List<TargetInput> groups = all.stream().filter(t -> GROUP.equals(t.targetTypeCd())).toList();
        boolean bundle = BUNDLE.equals(typeCd);
        if (bundle ? groups.size() < 2 : !groups.isEmpty()) throw invalid(bundle ? "함께 구매 할인은 상품 묶음이 둘 이상이어야 합니다." : "상품 묶음은 함께 구매 할인에만 둡니다.");
        for (TargetInput g : groups)
            if (g.targetId() < 1 || g.targetId() > 100 || !"INCLUDE".equals(g.inclusionTypeCd()) || g.bundleMinQty() == null || g.bundleMinQty() < 1 || g.bundleGroupNo() != null
                    || g.bundleGroupNm() == null || g.bundleGroupNm().isBlank() || g.bundleGroupNm().length() > 30) throw invalid("상품 묶음의 번호, 이름(30자), 최소 수량을 적으세요.");
        Set<Long> defined = groups.stream().map(TargetInput::targetId).collect(java.util.stream.Collectors.toSet()), used = new java.util.HashSet<>();
        for (TargetInput t : all) {
            if (GROUP.equals(t.targetTypeCd())) continue;
            if (t.bundleGroupNm() != null || t.bundleMinQty() != null) throw invalid("묶음 이름과 최소 수량은 묶음 줄에만 적습니다.");
            boolean product = bundle && "INCLUDE".equals(t.inclusionTypeCd()) && !"MEMBER_GRADE".equals(t.targetTypeCd());
            if (product != (t.bundleGroupNo() != null) || product && !defined.contains(t.bundleGroupNo().longValue())) throw invalid("함께 구매의 상품마다 속한 묶음을 고르세요.");
            if (product) used.add(t.bundleGroupNo().longValue());
        }
        if (!used.equals(defined)) throw invalid("상품이 없는 묶음이 있습니다.");
        return all;
    }

    private static String key(TargetInput t) { return t.targetTypeCd() + ":" + t.targetId(); }

    private void insertTargets(Policy p, List<TargetInput> targets, LocalDateTime from) {
        // 상품 줄이 가리킬 묶음 정의를 먼저 넣는다
        for (TargetInput in : (targets == null ? List.<TargetInput>of() : targets).stream().sorted(java.util.Comparator.comparing(x -> !GROUP.equals(x.targetTypeCd()))).toList()) {
            Target t = new Target();
            t.discountPolicyId = p.discountPolicyId;
            t.targetTypeCd = in.targetTypeCd();
            t.inclusionTypeCd = in.inclusionTypeCd();
            t.exclusionReasonCd = in.exclusionReasonCd();
            t.bundleGroupNo = in.bundleGroupNo();
            t.bundleGroupNm = in.bundleGroupNm() == null ? null : in.bundleGroupNm().strip();
            t.bundleMinQty = in.bundleMinQty();
            t.targetApplyStartAt = from;
            switch (in.targetTypeCd()) {
                case "STYLE" -> t.styleId = in.targetId();
                case "STYLE_COLOR" -> t.styleColorId = in.targetId();
                case "CATEGORY" -> t.categoryId = in.targetId();
                case "BRAND" -> t.brandId = in.targetId();
                case "SEASON" -> t.seasonId = in.targetId();
                case GROUP -> t.definedBundleGroupNo = Math.toIntExact(in.targetId());
                default -> t.gradeId = in.targetId();
            }
            mapper.insertTarget(t);
        }
    }

    private static List<TargetInput> inputs(List<Target> rows) {
        return rows.stream().map(t -> new TargetInput(t.targetTypeCd, t.inclusionTypeCd,
                java.util.stream.Stream.of(t.styleId, t.styleColorId, t.categoryId, t.brandId, t.seasonId, t.gradeId,
                        t.definedBundleGroupNo == null ? null : Long.valueOf(t.definedBundleGroupNo)).filter(Objects::nonNull).findFirst().orElseThrow(),
                t.exclusionReasonCd, t.bundleGroupNo, t.bundleGroupNm, t.bundleMinQty)).toList();
    }

    /**
     * 마지막으로 승인받은 회차보다 하나라도 커졌는가 (8-1). 크고 작음을 말할 수 없는 것(할인·사용 기간·발급 방식, 코드)은 달라지면 커진 것으로 본다.
     */
    @SuppressWarnings("unchecked")
    private static boolean enlarged(Approval a, Policy p, List<TargetInput> targets) {
        if (a == null) return true;
        Map<String, String> was = JSON.readValue(a.ruleJson, Map.class), now = rule(p);
        for (String k : List.of("benefitMethodCd", "usagePeriodMethodCd", "defaultIssueMethodCd", "publicCouponCd", "perMemberLimitPeriodCd",
                "conditionPaymentMethodCd", "conditionCardCompanyCd", "conditionEasyPayProviderCd", "freebieItemId", "substituteFreebieItemId", "freebieQty"))
            if (!Objects.equals(was.get(k), now.get(k))) return true;
        for (String k : List.of("firstPurchaseOnlyYn", "rejoinRestrictionAppliedYn")) if ("Y".equals(was.get(k)) && "N".equals(now.get(k))) return true;
        for (String k : List.of("gradeDiscountStackableYn", "employeeDiscountStackableYn")) if ("N".equals(was.get(k)) && "Y".equals(now.get(k))) return true;
        if (Long.parseLong(now.get("minPurchaseAmt")) < Long.parseLong(was.get("minPurchaseAmt"))) return true;
        for (String k : List.of("maxIssueQty", "perMemberIssueLimitQty", "newMemberJoinDayCnt", "usageDayCnt")) if (looser(num(was.get(k)), num(now.get(k)))) return true;
        if (now.containsKey("usageEndAt") && p.usageEndAt.isAfter(LocalDateTime.parse(was.get("usageEndAt")))) return true;
        if (p.discountAmt != null && p.discountAmt > a.discountAmt || p.discountRt != null && p.discountRt.compareTo(a.discountRt) > 0) return true;
        if (looser(a.maxDiscountAmt, p.maxDiscountAmt) || looser(a.budgetAmt, p.budgetAmt)) return true;
        if (p.policyStartAt.isBefore(a.policyStartAt) || p.policyEndAt.isAfter(a.policyEndAt)) return true;
        List<TargetInput> before = List.of(JSON.readValue(a.targetJson, TargetInput[].class));
        return widened(before, targets == null ? List.of() : targets);
    }

    /**
     * 할인받는 상품이나 회원이 늘 수 있는가. 늘지 않는다고 말할 수 있는 것은 제외를 더한 것과, 포함 대상이 있는데 일부를 뺀 것뿐이다.
     * 한 유형의 포함 대상을 모두 빼면 그 조건이 사라지므로 늘어난 것으로 본다
     */
    static boolean widened(List<TargetInput> was, List<TargetInput> now) {
        java.util.function.BiFunction<List<TargetInput>, String, Set<String>> keys = (l, kind) -> l.stream().filter(t -> kind.equals(t.inclusionTypeCd()))
                .map(DiscountPolicyService::key).collect(java.util.stream.Collectors.toSet());
        // 묶음의 구성이나 최소 수량이 달라지면 크고 작음을 말할 수 없다. 상품이 다른 묶음으로 옮겨도 그렇다
        java.util.function.Function<List<TargetInput>, Map<String, String>> bundles = l -> l.stream().filter(t -> GROUP.equals(t.targetTypeCd()) || t.bundleGroupNo() != null)
                .collect(java.util.stream.Collectors.toMap(DiscountPolicyService::key, t -> t.bundleGroupNo() + "/" + t.bundleMinQty()));
        Map<String, String> bundlesWas = bundles.apply(was), bundlesNow = bundles.apply(now);
        if (!bundlesWas.entrySet().containsAll(bundlesNow.entrySet())
                || bundlesWas.keySet().stream().anyMatch(k -> k.startsWith(GROUP) && !bundlesNow.containsKey(k))) return true;
        if (!keys.apply(now, "EXCLUDE").containsAll(keys.apply(was, "EXCLUDE"))) return true;
        for (boolean grade : new boolean[]{true, false}) {
            java.util.function.Predicate<TargetInput> axis = t -> "MEMBER_GRADE".equals(t.targetTypeCd()) == grade && "INCLUDE".equals(t.inclusionTypeCd());
            List<TargetInput> a = was.stream().filter(axis).toList(), b = now.stream().filter(axis).toList();
            if (a.isEmpty()) continue;   // 전체가 대상이었으면 포함 대상을 더해도 줄기만 한다
            if (!keys.apply(a, "INCLUDE").containsAll(keys.apply(b, "INCLUDE"))) return true;
            Set<String> left = b.stream().map(TargetInput::targetTypeCd).collect(java.util.stream.Collectors.toSet());
            if (a.stream().anyMatch(t -> !left.contains(t.targetTypeCd()))) return true;
        }
        return false;
    }

    /** 상한이 커졌거나 없어졌는가. null은 상한 없음 */
    private static boolean looser(Long was, Long now) {
        return was != null && (now == null || now > was);
    }

    private static Long num(String v) { return v == null ? null : Long.valueOf(v); }

    /** 따로 칸이 있는 할인율, 금액, 예산, 기간을 뺀 규칙 */
    private static Map<String, String> rule(Policy p) {
        Map<String, String> r = terms(p, List.of());
        for (String k : List.of("discountRt", "discountAmt", "maxDiscountAmt", "budgetAmt", "policyStartAt", "policyEndAt")) r.remove(k);
        return r;
    }

    /** 혜택의 조건 (이름과 유의 사항을 뺀 나머지) */
    private static Map<String, String> terms(Policy p, List<TargetInput> targets) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("freebieItemId", p.freebieItemId);
        m.put("substituteFreebieItemId", p.substituteFreebieItemId);
        m.put("freebieQty", p.freebieQty);
        m.put("benefitMethodCd", p.benefitMethodCd);
        m.put("discountAmt", p.discountAmt);
        m.put("discountRt", p.discountRt == null ? null : p.discountRt.stripTrailingZeros().toPlainString());
        m.put("maxDiscountAmt", p.maxDiscountAmt);
        m.put("minPurchaseAmt", p.minPurchaseAmt);
        m.put("policyStartAt", p.policyStartAt);
        m.put("policyEndAt", p.policyEndAt);
        m.put("gradeDiscountStackableYn", p.gradeDiscountStackableYn);
        m.put("employeeDiscountStackableYn", p.employeeDiscountStackableYn);
        m.put("newMemberJoinDayCnt", p.newMemberJoinDayCnt);
        m.put("firstPurchaseOnlyYn", p.firstPurchaseOnlyYn);
        m.put("rejoinRestrictionAppliedYn", p.rejoinRestrictionAppliedYn);
        m.put("usagePeriodMethodCd", p.usagePeriodMethodCd);
        m.put("usageEndAt", p.usageEndAt);
        m.put("usageDayCnt", p.usageDayCnt);
        m.put("defaultIssueMethodCd", p.defaultIssueMethodCd);
        m.put("publicCouponCd", p.publicCouponCd);
        m.put("maxIssueQty", p.maxIssueQty);
        m.put("perMemberIssueLimitQty", p.perMemberIssueLimitQty);
        m.put("perMemberLimitPeriodCd", p.perMemberLimitPeriodCd);
        m.put("budgetAmt", p.budgetAmt);
        m.put("conditionPaymentMethodCd", p.conditionPaymentMethodCd);
        m.put("conditionCardCompanyCd", p.conditionCardCompanyCd);
        m.put("conditionEasyPayProviderCd", p.conditionEasyPayProviderCd);
        List<String> ts = new ArrayList<>();
        for (TargetInput t : targets == null ? List.<TargetInput>of() : targets) ts.add(t.toString());
        if (!ts.isEmpty()) m.put("targets", ts.stream().sorted().toList());
        Map<String, String> out = new LinkedHashMap<>();
        m.forEach((k, v) -> { if (v != null) out.put(k, v.toString()); });
        return out;
    }

    private void recordChanges(Policy a, Policy b, LocalDateTime now) {
        Map<String, Object[]> d = new LinkedHashMap<>(), r = new LinkedHashMap<>();
        diff(d, "POLICY_END_AT", a.policyEndAt, b.policyEndAt);
        diff(d, "CUSTOMER_DISPLAY_NM", a.customerDisplayNm, b.customerDisplayNm);
        diff(d, "NOTICE_DESC", a.noticeDesc, b.noticeDesc);
        diff(r, "MAX_ISSUE_QTY", a.maxIssueQty, b.maxIssueQty);
        diff(r, "BUDGET_AMT", a.budgetAmt, b.budgetAmt);
        if (!d.isEmpty()) changes.record("PRM_DISCOUNT_POLICY", b.discountPolicyId, d, "SCREEN", null, null, now);
        if (!r.isEmpty()) changes.record("PRM_DISCOUNT_POLICY_RULE", b.discountPolicyId, r, "SCREEN", null, null, now);
    }

    private static void diff(Map<String, Object[]> m, String col, Object a, Object b) {
        if (!Objects.equals(a, b)) m.put(col, new Object[]{a == null ? null : a.toString(), b == null ? null : b.toString()});
    }

    // ---------------------------------------------------------------- 도우미

    private Policy lock(String policyNo, long seenRowVer) {
        Policy p = mapper.lockPolicy(id(policyNo));
        RowVersions.requireUpdated(p.rowVer == seenRowVer ? 1 : 0, "PRM_DISCOUNT_POLICY", p.discountPolicyId);
        return p;
    }

    long id(String policyNo) {
        Long id = mapper.findPolicyId(policyNo);
        if (id == null) throw new BusinessException(ErrorCode.DISCOUNT_POLICY_NOT_FOUND, "없는 할인 정책입니다.");
        return id;
    }

    private void log(long adminId, String action, Policy p, String ip, LocalDateTime now) {
        actions.write(adminId, action, MENU, ip, null, now, "PRM_DISCOUNT_POLICY", p.discountPolicyId);
    }

    /**
     * 수정 기록. 바로 앞 조건보다 넓혔으면 표시를 남기고, 승인할 때 그 관리자를 막는다 (AD-62 A).
     * 작업 로그는 따로 커밋되므로 저장이 되돌려지면 표시만 남을 수 있다. 그때는 더 막는 쪽이라 놓치는 일은 없다
     */
    private void logUpdate(long adminId, Policy p, boolean enlarged, String ip, LocalDateTime now) {
        actions.write(adminId, "UPDATE", MENU, ip, enlarged ? "{\"enlarged\":true}" : null, now, "PRM_DISCOUNT_POLICY", p.discountPolicyId);
    }

    private static void requireReason(Judged j, String reason) {
        if (j.required && (reason == null || reason.isBlank())) throw new BusinessException(ErrorCode.DISCOUNT_POLICY_INVALID,
                "결재가 필요한 정책입니다. 결재 요청 사유를 적으세요.", Map.of("approvalTriggerCd", j.trigger));
    }

    private static String required(String v, int max, String name) {
        String t = text(v, max, name);
        if (t == null) throw invalid(name + "을 적으세요.");
        return t;
    }

    private static String blankToNull(String v) { return v == null || v.isBlank() ? null : v; }

    private static String text(String v, int max, String name) {
        if (v == null || v.isBlank()) return null;
        String t = v.strip();
        if (t.length() > max) throw invalid(name + "은 " + max + "자까지입니다.");
        return t;
    }

    private static Integer positive(Integer v, String name) {
        if (v != null && v < 1) throw invalid(name + "는 1 이상입니다.");
        return v;
    }

    private static void allow(String blocked) {
        if (blocked != null) throw state(blocked);
    }

    private static String yn(boolean b) { return b ? "Y" : "N"; }

    private static BusinessException undecided() {
        return new BusinessException(ErrorCode.DISCOUNT_APPROVAL_LIMIT_UNDECIDED, "할인 결재 기준값이 아직 정해지지 않아 정책을 저장할 수 없습니다.");
    }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.DISCOUNT_POLICY_INVALID, m); }

    private static BusinessException state(String m) { return new BusinessException(ErrorCode.DISCOUNT_POLICY_STATE, m); }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
}
