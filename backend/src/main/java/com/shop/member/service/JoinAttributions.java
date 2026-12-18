package com.shop.member.service;

import com.shop.member.MemberProperties;
import com.shop.member.domain.JoinAttributionRow;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 가입 유입 경로 값 다듬기 (구현 IM-758 A~IM-760 A, 회원 20-2 C·20-3 B).
 * 잘못된 값은 오류를 내지 않고 그 칸만 비운다(가입이 막히지 않게, IM-759 A).
 * <ul>
 *   <li>UTM: 앞뒤 공백 제거·소문자, 200자 넘으면 자름, 제어 문자나 {@code @}(이메일처럼 보이는 값)가 들면 버림</li>
 *   <li>유입 도메인: 주소든 호스트든 호스트만(포트·경로 뗌, 소문자, 255자), 우리 사이트 도메인이면 비움.
 *       정의서 설명대로 "UTM이 없는 자연 유입의 출처"라 가입 직전 UTM 출처가 있으면 저장하지 않는다 (반영 해석)</li>
 *   <li>OS: 고객 앱이 보낸 값이 IOS·ANDROID·WINDOWS·MACOS·OTHER 중 하나일 때만 (IM-760 A, 주문 생성과 같은 값)</li>
 * </ul>
 */
@Component
public class JoinAttributions {

    static final int UTM_MAX = 200, DOMAIN_MAX = 255;
    static final Set<String> OS = Set.of("IOS", "ANDROID", "WINDOWS", "MACOS", "OTHER");

    /** 고객 앱이 가입 요청 본문 attribution으로 보낸 값. 모두 비어도 된다 */
    public record Input(String firstVisitUtmSource, String firstVisitUtmMedium, String firstVisitUtmCampaign,
                        String joinUtmSource, String joinUtmMedium, String joinUtmCampaign, String referrer, String osCd) {}

    private final List<String> ownDomains;

    public JoinAttributions(MemberProperties props) {
        this.ownDomains = props.attribution() == null || props.attribution().ownDomains() == null ? List.of()
                : props.attribution().ownDomains().stream().map(d -> d.trim().toLowerCase(Locale.ROOT)).filter(d -> !d.isEmpty()).toList();
    }

    /** 다듬은 값을 행에 채운다. in이 없으면 아무것도 하지 않는다 */
    public void fill(JoinAttributionRow r, Input in) {
        if (in == null) return;
        r.firstVisitUtmSourceVal = utm(in.firstVisitUtmSource());
        r.firstVisitUtmMediumVal = utm(in.firstVisitUtmMedium());
        r.firstVisitUtmCampaignVal = utm(in.firstVisitUtmCampaign());
        r.joinUtmSourceVal = utm(in.joinUtmSource());
        r.joinUtmMediumVal = utm(in.joinUtmMedium());
        r.joinUtmCampaignVal = utm(in.joinUtmCampaign());
        r.referrerDomainVal = r.joinUtmSourceVal == null ? domain(in.referrer()) : null;
        r.joinOsCd = in.osCd() != null && OS.contains(in.osCd().trim().toUpperCase(Locale.ROOT)) ? in.osCd().trim().toUpperCase(Locale.ROOT) : null;
    }

    static String utm(String v) {
        if (v == null) return null;
        String s = v.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty() || s.indexOf('@') >= 0 || s.chars().anyMatch(Character::isISOControl)) return null;
        return s.length() > UTM_MAX ? s.substring(0, UTM_MAX) : s;
    }

    String domain(String v) {
        if (v == null) return null;
        String s = v.trim();
        if (s.isEmpty() || s.chars().anyMatch(Character::isISOControl) || s.indexOf('@') >= 0) return null;
        String host;
        try {
            host = URI.create(s.contains("://") ? s : "http://" + s).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (host == null) return null;
        host = host.toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) host = host.substring(0, host.length() - 1);
        if (host.isEmpty() || host.length() > DOMAIN_MAX) return null;
        for (String own : ownDomains) if (host.equals(own) || host.endsWith("." + own)) return null;
        return host;
    }
}
