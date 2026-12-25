package com.shop.member.service;

import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberPolicy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

/**
 * 광고 메시지의 로그인 없는 수신거부 링크 (C-268 A, 알림 NT-37 A). 링크는 암호화한 값이라 회원 번호가 보이지 않고 고칠 수 없다.
 * 메일을 미리 여는 프로그램이 링크를 눌러도 거부되지 않도록, 여는 것은 화면이고 거부는 화면의 단추가 보낸다.
 */
@Service
public class UnsubscribeService {

    private static final String KIND = "UNSUB1", ITEM = "ADVERTISING_EMAIL";

    private final FieldCipher cipher;
    private final ConsentService consents;
    private final MemberPolicy policy;
    private final Clock clock;
    private final String url;

    public UnsubscribeService(FieldCipher cipher, ConsentService consents, MemberPolicy policy, Clock clock, @Value("${shop.member.unsubscribe.url:http://localhost:3001/unsubscribe}") String url) {
        this.cipher = cipher;
        this.consents = consents;
        this.policy = policy;
        this.clock = clock;
        this.url = url;
    }

    public String link(long memberId) {
        long until = clock.instant().plus(policy.unsubscribeLinkValidity()).getEpochSecond();
        return url + "#token=" + Base64.getUrlEncoder().withoutPadding().encodeToString(cipher.encrypt(KIND + "|" + memberId + "|" + ITEM + "|" + until));
    }

    /** 이미 거부했거나 정상 회원이 아니면 할 일이 없으므로 그대로 성공한다 */
    public void refuse(String token) {
        long memberId = open(token);
        try {
            ActorContext.runAs(Actor.member(memberId), () -> consents.refuseByLink(memberId, List.of(ITEM)));
        } catch (BusinessException e) {
            if (e.code() != ErrorCode.MEMBER_NOT_ACTIVE) throw e;
        }
    }

    private long open(String token) {
        try {
            if (token != null && token.length() <= 500) {
                String[] p = cipher.decryptToString(Base64.getUrlDecoder().decode(token)).split("\\|");
                if (p.length == 4 && p[0].equals(KIND) && p[2].equals(ITEM) && Instant.ofEpochSecond(Long.parseLong(p[3])).isAfter(clock.instant())) return Long.parseLong(p[1]);
            }
        } catch (RuntimeException e) {
            // 고친 값, 다른 용도의 암호문, 깨진 글자. 까닭을 나눠 알리지 않는다
        }
        throw new BusinessException(ErrorCode.UNSUBSCRIBE_LINK_INVALID, "This link has expired or isn't valid. You can turn off emails in your account.");
    }
}
