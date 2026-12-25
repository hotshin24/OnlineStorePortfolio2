package com.shop.member.service;

import com.shop.common.persistence.Audited;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberPolicy;
import com.shop.member.domain.AccountRows.MemberState;
import com.shop.member.domain.ConsentItems;
import com.shop.member.domain.ConsentRow;
import com.shop.member.mapper.ConsentMapper;
import com.shop.member.mapper.MemberAccountMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 회원 동의 조회·변경 (마이페이지 Communication Preferences, 구현 IM-534 A~IM-537 A, 회원 동의 관리 조).
 * <ul>
 *   <li>바꿀 수 있는 항목은 가입 때 받은 선택 동의 8개 + 이용·제공 내역 통지 (IM-535 C, ConsentItems.EDITABLE)</li>
 *   <li>저장 한 번(Save preferences)에 바뀐 항목만 새 현재 행, 의사 표시 일시는 모두 같은 시각 (IM-536 A, C-301 A)</li>
 *   <li>회원 행을 잠근 뒤 현재 행을 다시 읽고, 이전 현재 행을 내리고 새 행을 넣는다 (동의 관리 조 2항, C-203). 화면에서 본 의사 표시 일시와 다르면 409</li>
 *   <li>야간 광고는 문자·앱 푸시 광고 중 하나가 동의일 때만 Y. 둘 다 N이면 같은 저장에서 야간도 N (IM-537 A, 이메일은 야간 예외)</li>
 *   <li>바뀐 광고 행이 있으면 같은 트랜잭션에서 처리 결과 통지 1건 (AdConsentNotices)</li>
 * </ul>
 */
@Service
public class ConsentService {

    private static final String BODY = "BODY_INFORMATION";

    /** @param termsVersion 지금 켜면 동의하게 될 글의 버전. 글이 없는 항목은 null */
    public record ConsentView(String item, boolean agreed, LocalDateTime changedAt, String termsVersion) {}

    /** 바꿀 항목 하나와 화면에서 본 의사 표시 일시 (없으면 확인하지 않음) */
    /** @param seenTermsVersion 화면이 보여 준 글의 버전. 가입 뒤에 따로 받는 동의를 켤 때는 반드시 있어야 한다 */
    public record Change(String item, boolean agreed, LocalDateTime seenChangedAt, String seenTermsVersion) {
        public Change(String item, boolean agreed, LocalDateTime seenChangedAt) { this(item, agreed, seenChangedAt, null); }
    }

    private final ConsentMapper consents;
    private final MemberAccountMapper members;
    private final AdConsentNotices notices;
    private final MemberPolicy props;
    private final Clock clock;
    private final ObjectProvider<ConsentChangeListener> listeners;
    private final List<BodyConsentListener> bodyListeners;

    private final org.springframework.beans.factory.ObjectProvider<AdEmailRefusalListener> refusals;

    public ConsentService(ConsentMapper consents, MemberAccountMapper members, AdConsentNotices notices, MemberPolicy props, Clock clock, List<BodyConsentListener> bodyListeners,
                          org.springframework.beans.factory.ObjectProvider<AdEmailRefusalListener> refusals,
                          ObjectProvider<ConsentChangeListener> listeners) {
        this.bodyListeners = bodyListeners;
        this.refusals = refusals;
        this.consents = consents;
        this.members = members;
        this.notices = notices;
        this.props = props;
        this.clock = clock;
        this.listeners = listeners;
    }

    @Transactional(readOnly = true)
    public List<ConsentView> list(long memberId) {
        return views(current(memberId));
    }

    @Transactional
    public List<ConsentView> change(long memberId, List<Change> changes, String salesChannelCd, String requestIp) {
        apply(memberId, changes, "MY_PAGE", salesChannelCd, requestIp);
        return views(current(memberId));
    }

    /** 지금 유효한 체형 정보 동의 행. 없으면 null */
    @Transactional(readOnly = true)
    public Long bodyConsentId(long memberId) {
        ConsentRow r = current(memberId).get(BODY);
        return r != null && "Y".equals(r.getAgreedYn()) ? r.getConsentId() : null;
    }

    /** 키나 평소 사이즈를 적는 화면에서 받은 동의. 회원 행을 배타로 잠그므로 부르는 쪽은 회원을 먼저 공유로 잠그지 않는다 */
    @Transactional
    public void agreeBody(long memberId, String salesChannelCd, String requestIp) {
        apply(memberId, List.of(new Change(BODY, true, null)), "REGISTRATION", salesChannelCd, requestIp);
    }

    /**
     * 고객센터가 고객 대신 광고 수신을 거부한다 (구현 IM-883 A). 동의는 대신 넣지 않는다. 경로 ADMIN_PROXY, 채널과 IP는 고객 것이 아니라 비운다.
     *
     * @return 이번에 거부로 바뀐 항목 (이미 거부면 빈 목록)
     */
    @Transactional
    public List<String> refuseAds(long memberId, java.util.Collection<String> items) {
        if (items == null || items.isEmpty() || !ConsentItems.ADS.containsAll(items))
            throw new BusinessException(ErrorCode.CONSENT_ITEM_INVALID, "광고 수신 항목만 대신 거부할 수 있습니다.");
        return apply(memberId, items.stream().distinct().map(i -> new Change(i, false, null)).toList(), "ADMIN_PROXY", null, null);
    }

    /** 광고 메시지의 수신거부 링크로 로그인 없이 거부한다 (C-268 A) */
    @Transactional
    public List<String> refuseByLink(long memberId, List<String> items) {
        if (!ConsentItems.ADS.containsAll(items)) throw new BusinessException(ErrorCode.CONSENT_ITEM_INVALID, "광고 수신 항목만 거부할 수 있습니다.");
        return apply(memberId, items.stream().map(i -> new Change(i, false, null)).toList(), "UNSUBSCRIBE_LINK", null, null);
    }

    private List<String> apply(long memberId, List<Change> changes, String pathCd, String salesChannelCd, String requestIp) {
        Set<String> seen = new HashSet<>();
        for (Change c : changes) {
            if (!ConsentItems.EDITABLE.contains(c.item()) || !seen.add(c.item()))
                throw new BusinessException(ErrorCode.CONSENT_ITEM_INVALID, "바꿀 수 없는 동의 항목이거나 두 번 있습니다: " + c.item());
        }
        MemberState m = members.lockMember(memberId);
        if (m == null || !"ACTIVE".equals(m.memberStatusCd))
            throw new BusinessException(ErrorCode.MEMBER_NOT_ACTIVE, "정상 회원만 동의를 바꿀 수 있습니다.");
        Map<String, ConsentRow> cur = current(memberId);
        Map<String, String> want = new LinkedHashMap<>();
        for (String item : ConsentItems.EDITABLE) want.put(item, cur.containsKey(item) ? cur.get(item).getAgreedYn() : "N");
        for (Change c : changes) {
            ConsentRow r = cur.get(c.item());
            if (c.seenChangedAt() != null && (r == null || !c.seenChangedAt().equals(r.getConsentChangedAt())))
                throw new BusinessException(ErrorCode.CONSENT_CHANGED, "다른 곳에서 동의를 바꿨습니다. 화면을 다시 불러오세요.");
            if (c.agreed() && closed(c.item()) && (r == null || !"Y".equals(r.getAgreedYn())))
                throw new BusinessException(ErrorCode.CONSENT_ITEM_INVALID, "지금은 받지 않는 동의 항목입니다: " + c.item());
            boolean turningOn = c.agreed() && (r == null || !"Y".equals(r.getAgreedYn()));
            if (turningOn && (c.seenTermsVersion() != null || ConsentItems.AFTER_JOIN.contains(c.item())) && !java.util.Objects.equals(c.seenTermsVersion(), terms(c.item())))
                throw new BusinessException(ErrorCode.CONSENT_TERMS_CHANGED, "동의 글이 바뀌었습니다. 새 글을 읽고 다시 골라 주세요.");
            want.put(c.item(), c.agreed() ? "Y" : "N");
        }
        if ("N".equals(want.get("ADVERTISING_SMS")) && "N".equals(want.get("ADVERTISING_PUSH"))) want.put("NIGHT_ADVERTISING", "N");   // IM-537 A

        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
        Audited audit = new Audited() {};
        List<AdConsentNotices.Changed> changed = new ArrayList<>();
        for (Map.Entry<String, String> e : want.entrySet()) {
            ConsentRow old = cur.get(e.getKey());
            String before = old == null ? null : old.getAgreedYn();
            if (e.getValue().equals(before == null ? "N" : before) && old != null) continue;
            if (old == null && "N".equals(e.getValue())) continue;   // 행이 없는 항목(가입 전 데이터)을 N으로 만들 일은 없음
            if (old != null) consents.retire(old.getConsentId(), audit);
            String item = e.getKey();
            boolean agreed = "Y".equals(e.getValue());
            ConsentRow row = new ConsentRow().setMemberId(memberId).setConsentItemCd(item).setAgreedYn(e.getValue())
                    .setTermsVer(agreed && ConsentItems.VERSIONED_OPTIONAL.contains(item) ? version(item) : null)
                    .setConsentChangedAt(now).setConsentPathCd(pathCd).setSalesChannelCd(salesChannelCd).setRequestIp(requestIp)
                    .setLastNoticeSentAt(old != null && ConsentItems.NOTICE_CARRIED.contains(item) ? old.getLastNoticeSentAt() : null);
            consents.insert(row);
            changed.add(new AdConsentNotices.Changed(row, before));
            if (BODY.equals(item) && !agreed) for (BodyConsentListener l : bodyListeners) l.onBodyConsentRevoked(memberId, now);
        }
        notices.request(memberId, changed);
        if (changed.stream().anyMatch(c -> "ADVERTISING_EMAIL".equals(c.row().getConsentItemCd()) && "N".equals(c.row().getAgreedYn()))) refusals.forEach(l -> l.onAdEmailRefused(memberId));
        changed.forEach(c -> listeners.orderedStream().forEach(l -> l.onConsentChanged(memberId, c.row().getConsentItemCd(), "Y".equals(c.row().getAgreedYn()), now)));
        return changed.stream().map(c -> c.row().getConsentItemCd()).toList();
    }

    private String terms(String item) {
        return !ConsentItems.VERSIONED_OPTIONAL.contains(item) || props.termsVersions() == null ? null : props.termsVersions().get(item);
    }

    private String version(String item) {
        String v = props.termsVersions() == null ? null : props.termsVersions().get(item);
        if (v == null || v.isBlank()) throw new IllegalStateException("동의 항목 문서 버전 설정이 없습니다: shop.member.terms-versions." + item);
        return v;
    }

    private Map<String, ConsentRow> current(long memberId) {
        Map<String, ConsentRow> m = new HashMap<>();
        for (ConsentRow r : consents.findCurrent(memberId)) m.put(r.getConsentItemCd(), r);
        return m;
    }

    /** 지금 새로 받지 않는 항목. 이미 동의한 회원은 볼 수 있고 거둘 수 있다 */
    private boolean closed(String item) {
        return ConsentItems.CLOSED.contains(item) || ConsentItems.AFTER_JOIN.contains(item) && (props.termsVersions() == null || props.termsVersions().getOrDefault(item, "").isBlank());
    }

    private List<ConsentView> views(Map<String, ConsentRow> cur) {
        List<ConsentView> out = new ArrayList<>();
        for (String item : ConsentItems.EDITABLE) {
            ConsentRow r = cur.get(item);
            if (closed(item) && (r == null || !"Y".equals(r.getAgreedYn()))) continue;
            out.add(new ConsentView(item, r != null && "Y".equals(r.getAgreedYn()), r == null ? null : r.getConsentChangedAt(), terms(item)));
        }
        return out;
    }
}
