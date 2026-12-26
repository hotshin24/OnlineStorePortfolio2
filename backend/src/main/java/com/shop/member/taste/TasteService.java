package com.shop.member.taste;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.history.DataChangeLog;
import com.shop.common.persistence.Audited;
import com.shop.common.persistence.LockConflictRetry;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberPolicy;
import com.shop.member.domain.ConsentRow;
import com.shop.member.mapper.ConsentMapper;
import com.shop.member.merge.MemberMergeListener;
import com.shop.member.service.MemberLockSupport;
import com.shop.member.service.MemberWithdrawalListener;
import com.shop.member.setting.MemberSettingService;
import com.shop.member.taste.TasteMapper.Calc;
import com.shop.member.taste.TasteMapper.Item;
import com.shop.member.taste.TasteMapper.Pick;
import com.shop.member.taste.TasteMapper.State;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * 회원 취향 점수 (C-404 B, IM-1572 A, C-407 A). 처음에는 꺼져 있고, 켠 회원만 구매 이력에서 계산한다. 동의하지 않은 회원의 점수는 계산하지도 읽지도 않는다.
 * <p>잠금: 회원(공유) → 개인 설정 행(배타). 켜기, 끄기, 처음부터 다시, 밤 계산이 모두 이 순서라 겹쳐도 하나씩 처리되고, 밤 계산은 잠근 뒤 아직 켜져 있는지 다시 본다.</p>
 * 점수는 상품을 보이는 순서에만 쓴다. 가격, 할인, 쿠폰을 정하는 코드는 이 표를 읽지 않는다(시험이 지킨다). 밖으로 보내지 않는다.
 */
@Service
public class TasteService implements MemberWithdrawalListener, MemberMergeListener {

    static final String CONSENT = "PURCHASE_PERSONALIZATION";
    static final int MAX_PICKS = 30;

    /** @param target 분류면 categoryId, pathKey, name / 컬러 계열이면 code, name */
    public record TasteItem(String dimension, Map<String, Object> target, String source, BigDecimal score, int orderCnt, int returnExcludedOrderCnt, LocalDateTime firstPurchasedAt) {}

    /** @param consentVersion 켤 때 보일 글의 버전. null이면 아직 글이 없어 켤 수 없다 */
    public record Taste(LocalDateTime enabledAt, LocalDateTime resetAt, String ruleVer, LocalDateTime calculatedAt, String consentVersion, List<TasteItem> items) {}

    private final TasteMapper mapper;
    private final MemberLockSupport locks;
    private final MemberSettingService settings;
    private final ConsentMapper consents;
    private final MemberPolicy policy;
    private final com.shop.common.code.CodeCache codes;
    private final DataChangeLog changes;
    private final Clock clock;
    private final TransactionTemplate tx;

    private final org.springframework.beans.factory.ObjectProvider<PersonalizationListener> derived;

    public TasteService(TasteMapper mapper, MemberLockSupport locks, MemberSettingService settings, ConsentMapper consents, MemberPolicy policy, com.shop.common.code.CodeCache codes,
                        DataChangeLog changes, org.springframework.beans.factory.ObjectProvider<PersonalizationListener> derived, Clock clock, PlatformTransactionManager tm) {
        this.derived = derived;
        this.mapper = mapper;
        this.locks = locks;
        this.settings = settings;
        this.consents = consents;
        this.policy = policy;
        this.codes = codes;
        this.changes = changes;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
    }

    // ---------------------------------------------------------------- 읽기

    /** 회원 자신의 화면. 꺼져 있어도 직접 고른 관심은 보인다 */
    public Taste mine(long memberId) {
        State st = mapper.findState(memberId);
        return view(st, mapper.findItems(memberId));
    }

    /** 상품 찾기와 스타일리스트가 부르는 하나뿐인 창구. 꺼져 있으면 점수 표를 읽지 않는다. 같은 대상이 둘이면 높은 것 하나만 준다 */
    public Taste forRanking(long memberId) {
        if (!isOn(memberId)) return view(null, List.of());   // 탈퇴를 신청하고 기다리는 동안에도 쓰지 않는다
        State st = mapper.findState(memberId);
        Set<List<Object>> seen = new java.util.HashSet<>();
        return view(st, mapper.findItems(memberId).stream().filter(i -> seen.add(java.util.Arrays.asList(i.categoryId, i.targetCd))).toList());   // 점수 높은 순이라 처음 것이 높은 것
    }

    private Taste view(State st, List<Item> rows) {
        Item c = rows.stream().filter(i -> i.scoreRuleVer != null).findFirst().orElse(null);
        return new Taste(st == null ? null : st.personalizationEnabledAt, st == null ? null : st.preferenceResetAt, c == null ? null : c.scoreRuleVer, c == null ? null : c.lastCalculatedAt,
                policy.termsVersions().get(CONSENT), rows.stream().map(TasteService::item).toList());
    }

    private static TasteItem item(Item i) {
        Map<String, Object> target = i.categoryId != null ? Map.of("categoryId", i.categoryId, "pathKey", i.categoryPathKeyVal, "name", i.categoryEnglishNm)
                : Map.of("code", i.targetCd, "name", Objects.requireNonNullElse(i.targetNm, i.targetCd));
        return new TasteItem(i.preferenceDimensionCd, target, i.preferenceSourceCd, i.preferenceScoreVal, i.purchaseOrderCnt, i.returnExcludedOrderCnt, i.firstPurchasedAt);
    }

    // ---------------------------------------------------------------- 켜기, 끄기, 처음부터 다시, 고르기

    /** @param termsVer 화면이 보여 준 글의 버전. 켤 때만. 그사이 글이 바뀌었으면 409 */
    public Taste personalize(long memberId, boolean on, String termsVer, String channel, String ip) {
        String current = policy.termsVersions().get(CONSENT);
        if (on && current == null) throw new BusinessException(ErrorCode.TASTE_NOT_OPEN, "Personalized picks aren't available yet.");
        if (on && !current.equals(termsVer)) throw new BusinessException(ErrorCode.TASTE_TERMS_CHANGED, "This information has been updated. Please read it again.");
        return change(memberId, (st, now) -> {
            if (on == (st.personalizationEnabledAt != null)) return;
            mapper.setEnabledAt(memberId, on ? now : null, new Audited() {});
            consent(memberId, on, on ? current : null, "MY_PAGE", channel, ip, now);
            if (on) calculate(memberId, st.preferenceResetAt, now);
            else clearDerived(memberId, now);
        });
    }

    /** 앞선 구매는 다시 켜도 세지 않는다. 직접 고른 관심은 남는다 */
    public Taste reset(long memberId) {
        return change(memberId, (st, now) -> {
            mapper.setResetAt(memberId, now, new Audited() {});
            clearDerived(memberId, now);
            changes.record("MBR_MEMBER_SETTING", memberId, Map.of("PREFERENCE_RESET_AT", new Object[] {st.preferenceResetAt == null ? null : st.preferenceResetAt.toString(), now.toString()}),
                    "SCREEN", null, null, now);
        });
    }

    /** 고른 것 전부를 보낸다. 개인화를 켜지 않아도 고를 수 있고, 그때는 화면에만 보인다 */
    public Taste pick(long memberId, List<Long> categoryIds, List<String> colors) {
        List<Long> cats = categoryIds == null ? List.of() : categoryIds.stream().distinct().toList();
        List<String> cols = colors == null ? List.of() : colors.stream().distinct().toList();
        if (cats.size() + cols.size() > MAX_PICKS || cats.contains(null) || cols.contains(null)) throw invalid();
        for (String c : cols) if (Set.of("MULTI", "NONE").contains(c) || !codes.selectable("COLOR_FAMILY", c)) throw invalid();
        return change(memberId, (st, now) -> {
            if (!cats.isEmpty() && mapper.findPickableCategories(memberId, cats).size() != cats.size()) throw invalid();
            mapper.deletePicksExcept(memberId, cats, cols);
            for (Long c : cats) put(memberId, "CATEGORY", c, null, now);
            for (String c : cols) put(memberId, "COLOR_FAMILY", null, c, now);
        });
    }

    private void put(long memberId, String dimension, Long categoryId, String target, LocalDateTime now) {
        Pick p = new Pick();
        p.memberId = memberId;
        p.dimension = dimension;
        p.categoryId = categoryId;
        p.targetCd = target;
        p.score = policy.preferenceSelectedScore();
        p.at = now;
        mapper.upsertPick(p);
    }

    private Taste change(long memberId, BiConsumer<State, LocalDateTime> work) {
        LockConflictRetry.run("취향 설정", () -> tx.executeWithoutResult(s -> ActorContext.runAs(Actor.member(memberId), () -> {
            locks.lockShared(memberId);
            if (!mapper.isActive(memberId)) throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "Your account isn't active.");
            State st = lock(memberId);
            work.accept(st, now());
        })));
        return mine(memberId);
    }

    /**
     * 구매 기록에서 무엇을 만들어 저장하기 바로 전에 부른다. 개인 설정 행을 잡으므로, true를 받은 트랜잭션이 끝날 때까지 회원은 끄지 못하고 기다린다.
     * 잠그는 차례는 회원(공유) → 개인 설정(배타)이다. 그 뒤에 자기 행을 잡는다.
     */
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public boolean lockIfOn(long memberId) {
        locks.lockShared(memberId);
        State st = mapper.lockState(memberId);
        return st != null && st.personalizationEnabledAt != null && mapper.isActive(memberId);
    }

    /** 지금 켜 둔 정상 회원인가. 화면을 읽을 때 쓴다. 잠그지 않으므로 무엇을 저장하기 전에는 {@link #lockIfOn}을 쓴다 */
    public boolean isOn(long memberId) {
        State st = mapper.findState(memberId);
        return st != null && st.personalizationEnabledAt != null && mapper.isActive(memberId);
    }

    /** 켜 둔 회원만, 번호 순으로. 잠그지 않으므로 저장하기 전에 {@link #lockIfOn}으로 다시 본다 */
    public List<Long> findOn(long afterMemberId, int limit) { return mapper.findOn(afterMemberId, limit); }

    /** 구매 기록에서 만든 것을 모두 지운다. 하나라도 못 지우면 끄기나 초기화도 되지 않는다 (C-408 A) */
    private void clearDerived(long memberId, LocalDateTime now) {
        mapper.deleteCalculated(memberId);
        derived.forEach(l -> l.onDerivedDataCleared(memberId, now));
    }

    private State lock(long memberId) {
        locks.lockShared(memberId);
        State st = mapper.lockState(memberId);
        if (st == null) {
            settings.create(memberId);
            st = mapper.lockState(memberId);
        }
        return st;
    }

    private void consent(long memberId, boolean agreed, String ver, String path, String channel, String ip, LocalDateTime now) {
        consents.findCurrent(memberId).stream().filter(r -> CONSENT.equals(r.getConsentItemCd())).forEach(r -> consents.retire(r.getConsentId(), new Audited() {}));
        consents.insert(new ConsentRow().setMemberId(memberId).setConsentItemCd(CONSENT).setAgreedYn(agreed ? "Y" : "N").setTermsVer(ver).setConsentChangedAt(now).setConsentPathCd(path)
                .setSalesChannelCd(channel).setRequestIp(ip));
    }

    // ---------------------------------------------------------------- 계산

    /** 한 회원을 처음부터 다시 계산한다. 그사이 껐으면 아무것도 하지 않는다. @return 계산했는가 */
    boolean recalculate(long memberId) {
        return Boolean.TRUE.equals(tx.execute(s -> {
            locks.lockShared(memberId);
            State st = mapper.lockState(memberId);
            if (st == null || st.personalizationEnabledAt == null) return false;
            calculate(memberId, st.preferenceResetAt, now());
            return true;
        }));
    }

    private void calculate(long memberId, LocalDateTime resetAt, LocalDateTime now) {
        LocalDateTime from = now.minusDays(policy.preferencePeriodDays());
        Calc c = new Calc();
        c.memberId = memberId;
        c.from = resetAt != null && resetAt.isAfter(from) ? resetAt : from;
        c.now = now;
        c.halfLifeDays = policy.preferenceHalfLifeDays();
        c.halfScoreOrders = policy.preferenceHalfScoreOrders();
        c.ruleVer = policy.preferenceRuleVer();
        mapper.deleteCalculated(memberId);
        mapper.insertCalculated(c);
    }

    // ---------------------------------------------------------------- 탈퇴와 병합

    @Override
    public void onWithdrawn(long memberId, LocalDateTime now) {
        mapper.deleteAll(memberId);
    }

    /** 두 계정이 모두 켠 때만 켜진 채로 둔다 (C-178과 같게). 한쪽이라도 동의하지 않은 구매로 점수를 만들지 않는다. 직접 고른 관심은 옮긴다 */
    @Override
    public Map<String, Object> onMerged(long s, long t, LocalDateTime now) {
        settings.create(t);
        State a = mapper.lockState(s), b = mapper.lockState(t);
        Map<String, Object> out = new HashMap<>();
        out.put("interests", mapper.movePicks(s, t, new Audited() {}));
        mapper.deleteAll(s);
        mapper.deleteCalculated(t);
        LocalDateTime other = a == null ? null : a.preferenceResetAt;
        if (other != null && (b.preferenceResetAt == null || other.isAfter(b.preferenceResetAt))) {
            mapper.setResetAt(t, other, new Audited() {});
            b.preferenceResetAt = other;
        }
        if (b.personalizationEnabledAt == null) return out;
        if (a != null && a.personalizationEnabledAt != null) {
            calculate(t, b.preferenceResetAt, now);
        } else {
            mapper.setEnabledAt(t, null, new Audited() {});
            consent(t, false, null, "MERGE", null, null, now);
            clearDerived(t, now);
        }
        return out;
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
    private static BusinessException invalid() { return new BusinessException(ErrorCode.INVALID_REQUEST, "Please check your choices."); }
}
