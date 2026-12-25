package com.shop.promotion.service;

import com.shop.admin.service.ActionLogWriter;
import com.shop.common.persistence.NamedLock;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.persistence.RowVersions;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.promotion.domain.PackRows.Item;
import com.shop.promotion.domain.PackRows.Pack;
import com.shop.promotion.domain.PromotionRows.Policy;
import com.shop.promotion.mapper.CouponPackMapper;
import com.shop.promotion.mapper.PromotionMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 쿠폰팩과 구성의 등록·확인·사용·교체·중지·삭제 (확정설계 12장, 13장).
 * 팩과 구성을 바꾸는 처리는 모두 팩 행을 배타로 잡고 시작하므로, 같은 팩의 두 저장은 줄을 선다
 */
@Service
public class CouponPackService {

    private static final Set<String> TYPES = Set.of("GRADE_MONTHLY", "JOIN", "FIRST_PURCHASE"), STOP_REASONS = Set.of("OPERATION_ENDED", "INPUT_ERROR", "OTHER"),
            ITEM_STOP_REASONS = Set.of("INPUT_ERROR", "POLICY_STOPPED", "BUDGET", "OTHER");

    private final CouponPackMapper mapper;
    private final PromotionMapper policies;
    private final NamedLock names;
    private final ActionLogWriter actions;
    private final Clock clock;

    public CouponPackService(CouponPackMapper mapper, PromotionMapper policies, NamedLock names, ActionLogWriter actions, Clock clock) {
        this.mapper = mapper;
        this.policies = policies;
        this.names = names;
        this.actions = actions;
        this.clock = clock;
    }

    public record PackInput(String typeCd, String managementNm, String customerDisplayNm, String desc, boolean issueNotification, Long responsibleAdminUserId) {}

    public record ItemInput(String policyNo, LocalDate applyStartDt, LocalDate applyEndDt, int issueQty, int issueDelayDayCnt, int sortSn) {}

    public record Detail(Pack pack, List<Item> items) {}

    public List<Pack> list(String typeCd, String useYn) { return mapper.findPacks(typeCd, useYn); }

    public Detail detail(String packNo) {
        Pack p = mapper.findPack(packNo);
        if (p == null) throw notFound();
        return new Detail(p, mapper.findItems(p.couponPackId));
    }

    @Transactional
    public Detail create(long adminId, PackInput in, String ip) {
        if (in.typeCd() == null || !TYPES.contains(in.typeCd())) throw invalid("쿠폰팩 유형이 올바르지 않습니다.");
        LocalDateTime now = now();
        Pack p = fill(new Pack(), in);
        p.couponPackTypeCd = in.typeCd();
        String prefix = "CPK" + now.format(DateTimeFormatter.ofPattern("yyMM"));
        names.lock(List.of("PRM_COUPON_PACK_NO:" + prefix));
        int serial = mapper.findMaxPackSerial(prefix) + 1;
        if (serial > 9999) throw invalid("이번 달에 만들 수 있는 쿠폰팩 번호를 모두 썼습니다.");
        p.couponPackNo = prefix + String.format("%04d", serial);
        mapper.insertPack(p);
        return saved(adminId, "CREATE", p, ip);
    }

    @Transactional
    public Detail update(long adminId, String packNo, long seenRowVer, PackInput in, String ip) {
        Pack p = lock(packNo, seenRowVer);
        if (in.typeCd() != null && !in.typeCd().equals(p.couponPackTypeCd)) throw invalid("쿠폰팩 유형은 바꿀 수 없습니다.");
        RowVersions.requireUpdated(mapper.updatePack(fill(p, in)), "PRM_COUPON_PACK", p.couponPackId);
        return saved(adminId, "UPDATE", p, ip);
    }

    /**
     * 사용 시작. 확인된 구성이 하나 이상 있어야 한다. 가입 팩과 첫 구매 팩은 사용 중인 것이 하나라, 이미 있으면 replacePackNo에 그 팩을 적어야
     * 같은 트랜잭션에서 옛 팩을 멈추고 새 팩을 켠다. 화면이 모르는 팩이 조용히 멈추는 일을 막는다
     */
    @Transactional
    public Detail start(long adminId, String packNo, long seenRowVer, String replacePackNo, String ip) {
        Pack seen = mapper.findPack(packNo);
        if (seen == null) throw notFound();
        boolean single = !"GRADE_MONTHLY".equals(seen.couponPackTypeCd);
        if (single) names.lock(List.of("PRM_COUPON_PACK_USE:" + seen.couponPackTypeCd));   // 두 팩을 함께 켜면 UK 오류 대신 줄을 선다
        Long active = single ? mapper.findActivePackId(seen.couponPackTypeCd) : null;
        List<Long> ids = new ArrayList<>(List.of(seen.couponPackId));
        if (active != null && active != seen.couponPackId.longValue()) ids.add(active);
        List<Pack> locked = mapper.lockPacks(ids);
        Pack p = locked.stream().filter(x -> x.couponPackId.equals(seen.couponPackId)).findFirst().orElseThrow(CouponPackService::notFound);
        same(p, seenRowVer);
        if ("Y".equals(p.useYn)) throw state("이미 사용 중인 쿠폰팩입니다.");
        LocalDate today = now().toLocalDate();
        if (mapper.findItems(p.couponPackId).stream().noneMatch(i -> i.verifiedAt != null && i.stoppedAt == null && (i.applyEndDt == null || !i.applyEndDt.isBefore(today))))
            throw state("다른 관리자가 확인한 구성이 하나 이상 있어야 사용할 수 있습니다.");
        Pack old = locked.stream().filter(x -> !x.couponPackId.equals(p.couponPackId) && "Y".equals(x.useYn)).findFirst().orElse(null);
        if (old != null) {
            if (!old.couponPackNo.equals(replacePackNo)) throw state("같은 유형의 쿠폰팩 " + old.couponPackNo + "이 사용 중입니다. 이 팩을 바꿀지 확인하세요.");
            use(old, "N", "REPLACED", p.couponPackNo + "로 바꿈");
            saved(adminId, "STATUS_CHANGE", old, ip);
        } else if (replacePackNo != null) throw state("바꿀 쿠폰팩이 더는 사용 중이 아닙니다. 다시 확인하세요.");
        use(p, "Y", null, null);
        return saved(adminId, "STATUS_CHANGE", p, ip);
    }

    @Transactional
    public Detail stop(long adminId, String packNo, long seenRowVer, String reasonCd, String detail, String ip) {
        if (reasonCd == null || !STOP_REASONS.contains(reasonCd)) throw invalid("중지 사유가 올바르지 않습니다.");
        if ("OTHER".equals(reasonCd) && (detail == null || detail.isBlank())) throw invalid("기타 사유는 내용을 적어야 합니다.");
        Pack p = lock(packNo, seenRowVer);
        if (!"Y".equals(p.useYn)) throw state("사용 중인 쿠폰팩이 아닙니다.");
        use(p, "N", reasonCd, detail == null || detail.isBlank() ? null : text(detail, 334, "중지 사유"));
        return saved(adminId, "STATUS_CHANGE", p, ip);
    }

    /** 한 번이라도 켰다가 멈춘 팩만 지운다. 회원 등급이 가리키는 팩은 지우지 못한다 */
    @Transactional
    public void delete(long adminId, String packNo, long seenRowVer, String ip) {
        Pack p = lock(packNo, seenRowVer);
        if (!"N".equals(p.useYn)) throw state("사용 중인 쿠폰팩은 먼저 멈춰야 합니다.");
        if (mapper.existsGradeOf(p.couponPackId)) throw state("회원 등급이 쓰는 쿠폰팩이라 지울 수 없습니다.");
        RowVersions.requireUpdated(mapper.deletePack(p), "PRM_COUPON_PACK", p.couponPackId);
        actions.write(adminId, "DELETE", DiscountPolicyService.MENU, ip, null, now(), "PRM_COUPON_PACK", p.couponPackId);
    }

    // ---------------------------------------------------------------- 구성

    @Transactional
    public Detail addItem(long adminId, String packNo, ItemInput in, String ip) {
        Pack p = lock(packNo, null);
        Item i = fill(new Item(), p, in, adminId);
        if (i.applyStartDt.isBefore(now().toLocalDate())) throw invalid("적용 시작은 오늘부터 고를 수 있습니다.");
        mapper.insertItem(i);
        return saved(adminId, "CREATE", p, i, ip);
    }

    /** 처음 발급하기 전에만. 고치면 확인이 풀리고 고친 사람이 등록자가 된다 */
    @Transactional
    public Detail updateItem(long adminId, String packNo, long itemId, long seenRowVer, ItemInput in, String ip) {
        Pack p = lock(packNo, null);
        Item old = item(p, itemId, seenRowVer);
        if (old.firstIssuedAt != null) throw state("이미 발급한 구성은 종료일을 앞당기거나 멈추는 것만 됩니다.");
        LocalDate wasStart = old.applyStartDt;
        Item i = fill(old, p, in, adminId);
        if (!i.applyStartDt.equals(wasStart) && i.applyStartDt.isBefore(now().toLocalDate())) throw invalid("적용 시작은 오늘부터 고를 수 있습니다.");
        RowVersions.requireUpdated(mapper.updateItem(i), "PRM_COUPON_PACK_ITEM", itemId);
        return saved(adminId, "UPDATE", p, i, ip);
    }

    /** 등록한 사람이 아닌 관리자가 화면에서 본 그 내용을 확인한다 (PM-184 A) */
    @Transactional
    public Detail verifyItem(long adminId, String packNo, long itemId, long seenRowVer, String ip) {
        Pack p = lock(packNo, null);
        Item i = item(p, itemId, seenRowVer);
        if (i.verifiedAt != null) throw state("이미 확인한 구성입니다.");
        if (i.registeredByAdminUserId == adminId) throw state("등록한 관리자는 확인할 수 없습니다. 다른 관리자가 확인해야 합니다.");
        i.verifiedByAdminUserId = adminId;
        i.verifiedAt = now();
        RowVersions.requireUpdated(mapper.verifyItem(i), "PRM_COUPON_PACK_ITEM", itemId);
        return saved(adminId, "STATUS_CHANGE", p, i, ip);
    }

    /** 발급을 시작한 구성의 종료일 앞당기기. 이미 지난 날로는 못 한다 */
    @Transactional
    public Detail shortenItem(long adminId, String packNo, long itemId, long seenRowVer, LocalDate endDt, String ip) {
        Pack p = lock(packNo, null);
        Item i = item(p, itemId, seenRowVer);
        if (i.firstIssuedAt == null) throw state("아직 발급하지 않은 구성은 내용을 고치세요.");
        if (endDt == null || endDt.isBefore(now().toLocalDate()) || endDt.isBefore(i.applyStartDt)) throw invalid("종료일은 오늘부터 고를 수 있습니다.");
        if (i.applyEndDt != null && !endDt.isBefore(i.applyEndDt)) throw invalid("종료일은 앞당길 수만 있습니다. 늘리려면 다음 날부터 시작하는 구성을 새로 넣으세요.");
        monthEnd(p, endDt);
        i.applyEndDt = endDt;
        RowVersions.requireUpdated(mapper.shortenItem(i), "PRM_COUPON_PACK_ITEM", itemId);
        return saved(adminId, "UPDATE", p, i, ip);
    }

    @Transactional
    public Detail stopItem(long adminId, String packNo, long itemId, long seenRowVer, String reasonCd, String ip) {
        if (reasonCd == null || !ITEM_STOP_REASONS.contains(reasonCd)) throw invalid("중지 사유가 올바르지 않습니다.");
        Pack p = lock(packNo, null);
        Item i = item(p, itemId, seenRowVer);
        i.stopReasonCd = reasonCd;
        i.stoppedAt = now();
        RowVersions.requireUpdated(mapper.stopItem(i), "PRM_COUPON_PACK_ITEM", itemId);
        return saved(adminId, "STATUS_CHANGE", p, i, ip);
    }

    // ---------------------------------------------------------------- 공통

    private Pack lock(String packNo, Long seenRowVer) {
        Pack seen = mapper.findPack(packNo);
        Pack p = seen == null ? null : mapper.lockPacks(List.of(seen.couponPackId)).stream().findFirst().orElse(null);
        if (p == null) throw notFound();
        if (seenRowVer != null) same(p, seenRowVer);
        return p;
    }

    private static void same(Pack p, long seenRowVer) {
        if (p.rowVer != seenRowVer) throw new RowVersionConflictException("PRM_COUPON_PACK", p.couponPackId);
    }

    private Item item(Pack p, long itemId, long seenRowVer) {
        Item i = mapper.findItems(p.couponPackId).stream().filter(x -> x.couponPackItemId == itemId).findFirst().orElseThrow(CouponPackService::notFound);
        if (i.rowVer != seenRowVer) throw new RowVersionConflictException("PRM_COUPON_PACK_ITEM", itemId);
        if (i.stoppedAt != null) throw state("이미 멈춘 구성입니다.");
        return i;
    }

    private static Pack fill(Pack p, PackInput in) {
        p.managementNm = text(in.managementNm(), 100, "관리 이름");
        p.customerDisplayNm = text(in.customerDisplayNm(), 50, "고객에게 보일 이름");
        p.couponPackDesc = in.desc() == null || in.desc().isBlank() ? null : text(in.desc(), 334, "설명");
        p.issueNotificationYn = in.issueNotification() ? "Y" : "N";
        p.responsibleAdminUserId = in.responsibleAdminUserId();
        return p;
    }

    private Item fill(Item i, Pack p, ItemInput in, long adminId) {
        Long policyId = in.policyNo() == null ? null : policies.findPolicyId(in.policyNo());
        Policy policy = policyId == null ? null : policies.lockPolicyShared(policyId);
        if (policy == null || policy.deletedAt != null) throw new BusinessException(ErrorCode.DISCOUNT_POLICY_NOT_FOUND, "없는 할인 정책입니다.");
        if (!DiscountPolicyService.COUPON_TYPES.contains(policy.discountPolicyTypeCd)) throw invalid("쿠폰만 쿠폰팩에 넣을 수 있습니다.");
        if (!"Y".equals(policy.useYn)) throw state("중지한 쿠폰은 쿠폰팩에 넣을 수 없습니다.");
        if (in.applyStartDt() == null) throw invalid("적용 시작 일자를 적으세요.");
        if (in.applyEndDt() != null && in.applyEndDt().isBefore(in.applyStartDt())) throw invalid("적용 종료는 시작보다 빠를 수 없습니다.");
        if (in.issueQty() < 1 || in.sortSn() < 1) throw invalid("장수와 순서는 1부터입니다.");
        if (in.issueDelayDayCnt() < 0 || in.issueDelayDayCnt() > 90) throw invalid("지연 일수는 0일부터 90일까지입니다.");
        if ("GRADE_MONTHLY".equals(p.couponPackTypeCd)) {
            if (in.issueDelayDayCnt() != 0) throw invalid("등급 월 쿠폰팩은 매월 1일에 주므로 지연 일수를 둘 수 없습니다.");
            if (in.applyStartDt().getDayOfMonth() != 1) throw invalid("등급 월 쿠폰팩은 1일부터 시작합니다.");
            monthEnd(p, in.applyEndDt());
        }
        // 1인 한도보다 많이 넣으면 한 장도 나가지 않는다
        if (policy.perMemberIssueLimitQty != null && in.issueQty() > policy.perMemberIssueLimitQty) throw invalid("한 사람이 받을 수 있는 장수보다 많습니다: " + policy.perMemberIssueLimitQty + "장");
        i.couponPackId = p.couponPackId;
        i.couponPackTypeCd = p.couponPackTypeCd;
        i.discountPolicyId = policyId;
        i.discountPolicyTypeCd = policy.discountPolicyTypeCd;
        i.applyStartDt = in.applyStartDt();
        i.applyEndDt = in.applyEndDt();
        i.issueQty = in.issueQty();
        i.issueDelayDayCnt = in.issueDelayDayCnt();
        i.sortSn = in.sortSn();
        i.registeredByAdminUserId = adminId;
        if (mapper.existsOverlap(i)) throw invalid("같은 쿠폰의 다른 구성과 기간이 겹칩니다. 먼저 그 구성의 종료일을 정하세요.");
        return i;
    }

    private static void monthEnd(Pack p, LocalDate d) {
        if (d != null && "GRADE_MONTHLY".equals(p.couponPackTypeCd) && d.getDayOfMonth() != d.lengthOfMonth()) throw invalid("등급 월 쿠폰팩은 말일에 끝납니다.");
    }

    private void use(Pack p, String yn, String reasonCd, String detail) {
        p.useYn = yn;
        p.stopReasonCd = reasonCd;
        p.stopDetailDesc = detail;
        p.stoppedAt = "N".equals(yn) ? now() : null;
        RowVersions.requireUpdated(mapper.updatePackUse(p), "PRM_COUPON_PACK", p.couponPackId);
    }

    private Detail saved(long adminId, String action, Pack p, String ip) {
        actions.write(adminId, action, DiscountPolicyService.MENU, ip, null, now(), "PRM_COUPON_PACK", p.couponPackId);
        return detail(p.couponPackNo);
    }

    private Detail saved(long adminId, String action, Pack p, Item i, String ip) {
        actions.write(adminId, action, DiscountPolicyService.MENU, ip, null, now(), "PRM_COUPON_PACK_ITEM", i.couponPackItemId);
        return detail(p.couponPackNo);
    }

    private static String text(String v, int max, String label) {
        if (v == null || v.isBlank()) throw invalid(label + "을(를) 적으세요.");
        if (v.strip().length() > max) throw invalid(label + "은(는) " + max + "자까지입니다.");
        return v.strip();
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }

    private static BusinessException notFound() { return new BusinessException(ErrorCode.COUPON_PACK_NOT_FOUND, "없는 쿠폰팩이나 구성입니다."); }

    private static BusinessException invalid(String m) { return new BusinessException(ErrorCode.COUPON_PACK_INVALID, m); }

    private static BusinessException state(String m) { return new BusinessException(ErrorCode.COUPON_PACK_STATE, m); }
}
