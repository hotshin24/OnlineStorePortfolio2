package com.shop.promotion.service;

import com.shop.admin.service.ActionLogWriter;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.NamedLock;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.promotion.domain.PromotionRows.Policy;
import com.shop.promotion.mapper.CampaignMapper;
import com.shop.promotion.mapper.CampaignMapper.Campaign;
import com.shop.promotion.mapper.CampaignMapper.CampaignPolicy;
import com.shop.promotion.mapper.CampaignMapper.PolicyCampaign;
import com.shop.promotion.mapper.PromotionMapper;
import com.shop.promotion.rule.CouponRules;
import com.shop.promotion.rule.DiscountRules.Benefit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;

/** 캠페인: 여러 할인을 묶어 계획과 비용을 견준다 (확정설계 7장, PM-170 A). 할인 예산은 견주기만 하고 저장을 막지 않는다 */
@Service
public class CampaignService {

    private static final Set<String> TYPES = Set.of("SEASON_SALE", "NEW_ARRIVAL", "BRAND", "ANNIVERSARY", "CUSTOMER_RETENTION", "STOCK_CLEARANCE"), OPEN = Set.of("PLANNING", "CONFIRMED");

    private final CampaignMapper mapper;
    private final PromotionMapper policies;
    private final StatusHistory history;
    private final NamedLock names;
    private final ActionLogWriter actions;
    private final Clock clock;

    public CampaignService(CampaignMapper mapper, PromotionMapper policies, StatusHistory history, NamedLock names, ActionLogWriter actions, Clock clock) {
        this.mapper = mapper;
        this.policies = policies;
        this.history = history;
        this.names = names;
        this.actions = actions;
        this.clock = clock;
    }

    /** @param resultSummary 확정한 뒤부터 적을 수 있다 */
    public record CampaignInput(String name, String typeCd, LocalDateTime startAt, LocalDateTime endAt, Long discountBudgetAmt, Long advertisingBudgetAmt, Long targetSalesAmt,
                                Integer targetNewMemberCnt, String goal, String targetCustomer, String utmCampaign, Long responsibleAdminUserId, String resultSummary) {}

    /**
     * 계획한 할인 예산과의 비교 (7-1). 상한 없는 할인이 하나라도 있으면 합계가 예산 안이어도 넘는지 알 수 없다
     * @param verdictCd NO_BUDGET(할인 예산을 적지 않음), WITHIN, EXCEEDED, UNKNOWN
     */
    public record Compared(long budgetSumAmt, long computedSumAmt, long stoppedUsedSumAmt, long totalAmt, int uncappedCnt, List<String> uncappedNms, String verdictCd) {}

    public record Detail(Campaign campaign, List<CampaignPolicy> policies, Compared compared) {}

    public List<CampaignMapper.AdminOption> adminOptions() { return mapper.findAdminOptions(); }

    public List<Campaign> list(String status, LocalDateTime from, LocalDateTime to) { return mapper.findCampaigns(status, from, to); }

    public Detail detail(String no) {
        Campaign c = mapper.find(no);
        if (c == null) throw notFound();
        List<CampaignPolicy> rows = mapper.findPolicies(c.campaignId, now());
        return new Detail(c, rows, compare(c.discountBudgetAmt, rows));
    }

    static Compared compare(Long plan, List<CampaignPolicy> rows) {
        long budget = 0, computed = 0, stopped = 0;
        List<String> uncapped = new java.util.ArrayList<>();
        for (CampaignPolicy p : rows) {
            Benefit b = "FIXED_AMOUNT".equals(p.benefitMethodCd) ? new Benefit.Fixed(p.discountAmt) : "RATE".equals(p.benefitMethodCd) ? new Benefit.Rate(p.discountRt, p.maxDiscountAmt) : null;
            if (!"Y".equals(p.useYn)) {
                p.costBasisCd = "STOPPED_USED";
                p.costAmt = p.usedAmt;
                stopped += p.usedAmt;
            } else if (p.budgetAmt != null) {
                p.costBasisCd = "BUDGET";
                p.costAmt = p.budgetAmt;
                budget += p.budgetAmt;
            } else {
                OptionalLong c = b == null ? OptionalLong.empty() : CouponRules.maxCost(DiscountPolicyService.COUPON_TYPES.contains(p.discountPolicyTypeCd), null, p.maxIssueQty, b);
                p.costBasisCd = c.isPresent() ? "COMPUTED" : "UNCAPPED";
                p.costAmt = c.isPresent() ? c.getAsLong() : null;   // 0원으로 보이지 않게 비운다
                if (c.isPresent()) computed += c.getAsLong();
                else uncapped.add(p.managementNm);
            }
        }
        long total = budget + computed + stopped;
        String verdict = plan == null ? "NO_BUDGET" : total > plan ? "EXCEEDED" : uncapped.isEmpty() ? "WITHIN" : "UNKNOWN";
        return new Compared(budget, computed, stopped, total, uncapped.size(), uncapped, verdict);
    }

    @Transactional
    public Detail create(long adminId, CampaignInput in, String ip) {
        LocalDateTime now = now();
        Campaign c = fill(new Campaign(), in);
        if (in.resultSummary() != null && !in.resultSummary().isBlank()) throw invalid("결과 요약은 확정한 뒤에 적습니다.");
        c.statusChangedAt = now;
        String prefix = "CMP" + now.format(DateTimeFormatter.ofPattern("yyMM"));
        names.lock(List.of("PRM_CAMPAIGN_NO:" + prefix));
        int serial = mapper.findMaxSerial(prefix) + 1;
        if (serial > 9999) throw invalid("이번 달에 만들 수 있는 캠페인 번호를 모두 썼습니다.");
        c.campaignNo = prefix + String.format("%04d", serial);
        mapper.insert(c);
        return saved(adminId, "CREATE", c, ip);
    }

    @Transactional
    public Detail update(long adminId, String no, long seenRowVer, CampaignInput in, String ip) {
        Campaign c = lock(no, seenRowVer);
        if ("CANCELED".equals(c.campaignStatusCd)) throw state("취소한 캠페인은 고칠 수 없습니다.");
        if ("CLOSED".equals(c.campaignStatusCd)) {   // 끝난 캠페인은 결과 요약만. 계획을 고치면 성과를 견줄 기준이 바뀐다
            c.resultSummaryDesc = text(in.resultSummary(), 667, "결과 요약");
        } else {
            fill(c, in);
            c.resultSummaryDesc = text(in.resultSummary(), 667, "결과 요약");
            if (c.resultSummaryDesc != null && "PLANNING".equals(c.campaignStatusCd)) throw invalid("결과 요약은 확정한 뒤에 적습니다.");
        }
        RowVersions.requireUpdated(mapper.update(c), "PRM_CAMPAIGN", c.campaignId);
        return saved(adminId, "UPDATE", c, ip);
    }

    /** 기획 중 → 확정 → 종료, 기획 중·확정 → 취소(사유 필수). 되돌리지 않는다 */
    @Transactional
    public Detail changeStatus(long adminId, String no, long seenRowVer, String toStatus, String reason, String ip) {
        Campaign c = lock(no, seenRowVer);
        String from = c.campaignStatusCd;
        boolean ok = "CONFIRMED".equals(toStatus) && "PLANNING".equals(from) || "CLOSED".equals(toStatus) && "CONFIRMED".equals(from) || "CANCELED".equals(toStatus) && OPEN.contains(from);
        if (!ok) throw state("지금 상태에서 할 수 없는 처리입니다.");
        String memo = text(reason, 334, "사유");
        if ("CANCELED".equals(toStatus)) {
            if (memo == null) throw invalid("취소 사유를 적으세요.");
            if (mapper.findPolicies(c.campaignId, now()).stream().anyMatch(p -> "RUNNING".equals(p.displayStatusCd))) throw state("진행 중인 할인이 있습니다. 할인을 먼저 멈추거나 캠페인에서 빼세요.");
            c.cancelReasonDesc = memo;
        }
        c.campaignStatusCd = toStatus;
        c.statusChangedAt = now();
        RowVersions.requireUpdated(mapper.updateStatus(c), "PRM_CAMPAIGN", c.campaignId);
        history.record("PRM_CAMPAIGN", c.campaignId, "CAMPAIGN_STATUS_CD", from, toStatus, memo, c.statusChangedAt);
        return saved(adminId, "STATUS_CHANGE", c, ip);
    }

    /** 할인을 캠페인에 묶거나(campaignNo) 뺀다(null). 결재를 기다리는 할인은 결재한 뒤에. 잠금: 캠페인 → 정책 */
    @Transactional
    public void assign(long adminId, String policyNo, long seenRowVer, String campaignNo, String ip) {
        Long id = policies.findPolicyId(policyNo);
        if (id == null) throw new BusinessException(ErrorCode.DISCOUNT_POLICY_NOT_FOUND, "없는 할인 정책입니다.");
        Campaign c = campaignNo == null ? null : lock(campaignNo, null);
        if (c != null && !OPEN.contains(c.campaignStatusCd)) throw state("기획 중이거나 확정한 캠페인에만 묶을 수 있습니다.");
        Policy p = policies.lockPolicy(id);
        if (p.rowVer != seenRowVer) throw new RowVersionConflictException("PRM_DISCOUNT_POLICY", id);
        if (policies.lockPendingApproval(id) != null) throw state("결재를 기다리는 할인입니다. 결재가 끝난 뒤에 바꾸세요.");
        PolicyCampaign u = new PolicyCampaign();
        u.discountPolicyId = id;
        u.campaignId = c == null ? null : c.campaignId;
        u.rowVer = seenRowVer;
        if (java.util.Objects.equals(mapper.findCampaignIdOfPolicy(id), u.campaignId)) throw invalid("이미 그 캠페인입니다.");
        RowVersions.requireUpdated(mapper.updatePolicyCampaign(u), "PRM_DISCOUNT_POLICY", id);
        actions.write(adminId, "UPDATE", DiscountPolicyService.MENU, ip, "{\"campaignNo\":" + (c == null ? "null" : "\"" + c.campaignNo + "\"") + "}", now(), "PRM_DISCOUNT_POLICY", id);
    }

    // ---------------------------------------------------------------- 도우미

    private Campaign lock(String no, Long seenRowVer) {
        Campaign c = mapper.lock(no);
        if (c == null) throw notFound();
        if (seenRowVer != null && c.rowVer != seenRowVer) throw new RowVersionConflictException("PRM_CAMPAIGN", c.campaignId);
        return c;
    }

    private static Campaign fill(Campaign c, CampaignInput in) {
        c.campaignNm = text(in.name(), 100, "캠페인 이름");
        if (c.campaignNm == null) throw invalid("캠페인 이름을 적으세요.");
        if (in.typeCd() == null || !TYPES.contains(in.typeCd())) throw invalid("캠페인 유형이 올바르지 않습니다.");
        c.campaignTypeCd = in.typeCd();
        if (in.startAt() == null || in.endAt() == null || !in.endAt().isAfter(in.startAt())) throw invalid("끝나는 때는 시작보다 뒤여야 합니다.");
        c.campaignStartAt = in.startAt();
        c.campaignEndAt = in.endAt();
        c.discountBudgetAmt = positive(in.discountBudgetAmt(), "할인 예산");
        c.advertisingBudgetAmt = positive(in.advertisingBudgetAmt(), "광고비 예산");
        c.targetSalesAmt = positive(in.targetSalesAmt(), "목표 매출");
        if (in.targetNewMemberCnt() != null && in.targetNewMemberCnt() < 1) throw invalid("목표 신규 가입 수는 1부터입니다.");
        c.targetNewMemberCnt = in.targetNewMemberCnt();
        c.campaignGoalDesc = text(in.goal(), 334, "캠페인 목표");
        c.targetCustomerDesc = text(in.targetCustomer(), 334, "대상 고객");
        String utm = text(in.utmCampaign(), 200, "UTM 캠페인 값");
        if (utm != null && !utm.matches("[a-z0-9][a-z0-9_.-]*")) throw invalid("UTM 캠페인 값은 영어 소문자, 숫자, 밑줄, 점, 붙임표만 쓸 수 있습니다.");
        c.utmCampaignVal = utm;
        c.responsibleAdminUserId = in.responsibleAdminUserId();
        return c;
    }

    private Detail saved(long adminId, String action, Campaign c, String ip) {
        actions.write(adminId, action, DiscountPolicyService.MENU, ip, null, now(), "PRM_CAMPAIGN", c.campaignId);
        return detail(c.campaignNo);
    }

    private static Long positive(Long v, String label) {
        if (v != null && (v < 1 || v > 999_999_999_999_999L)) throw invalid(label + "은(는) 1원부터입니다.");
        return v;
    }

    private static String text(String v, int max, String label) {
        if (v == null || v.isBlank()) return null;
        if (v.strip().length() > max) throw invalid(label + "은(는) " + max + "자까지입니다.");
        return v.strip();
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static BusinessException notFound() { return new BusinessException(ErrorCode.CAMPAIGN_NOT_FOUND, "없는 캠페인입니다."); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.CAMPAIGN_INVALID, m); }

    private static BusinessException state(String m) { return new BusinessException(ErrorCode.CAMPAIGN_STATE, m); }
}
