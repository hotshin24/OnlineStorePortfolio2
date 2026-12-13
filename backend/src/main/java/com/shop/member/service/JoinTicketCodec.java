package com.shop.member.service;

import com.shop.common.crypto.FieldCipher;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Base64;

/**
 * 본인인증 결과 쿠키 값 만들기·읽기. 가입 진행 쿠키 SHOP_JOIN은 v1, 가입 밖 목적 쿠키 SHOP_IDV는 목적을 붙인 v2 (구현 IM-368 A).
 * 값이 틀리거나 다른 키로 만든 것이면 null.
 */
@Component
public class JoinTicketCodec {

    private static final String SEP = "\u001f";

    private final FieldCipher cipher;

    public JoinTicketCodec(FieldCipher cipher) {
        this.cipher = cipher;
    }

    public String encode(JoinTicket t) {
        return seal("v1" + SEP + fields(t));
    }

    public JoinTicket decode(String value) {
        String[] p = open(value);
        return p == null || !"v1".equals(p[0]) ? null : ticket(p, 1);
    }

    public String encode(IdentityTicket t) {
        return seal("v2" + SEP + t.purposeCd() + SEP + fields(t.result()));
    }

    public IdentityTicket decodeIdentity(String value) {
        String[] p = open(value);
        if (p == null || !"v2".equals(p[0]) || p.length != 10) return null;
        JoinTicket r = ticket(p, 2);
        return r == null ? null : new IdentityTicket(p[1], r);
    }

    private static String fields(JoinTicket t) {
        return String.join(SEP, Long.toString(t.logId()), t.occurredAt().toString(), nz(t.name()), t.birthDate() == null ? "" : t.birthDate().toString(),
                nz(t.genderCd()), t.foreigner() ? "Y" : "N", nz(t.mobilePhone()), nz(t.mobileCarrierCd()));
    }

    private static JoinTicket ticket(String[] p, int o) {
        try {
            if (p.length != o + 8) return null;
            return new JoinTicket(Long.parseLong(p[o]), LocalDateTime.parse(p[o + 1]), en(p[o + 2]), p[o + 3].isEmpty() ? null : LocalDate.parse(p[o + 3]),
                    en(p[o + 4]), "Y".equals(p[o + 5]), en(p[o + 6]), en(p[o + 7]));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String seal(String plain) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(cipher.encrypt(plain));
    }

    private String[] open(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return cipher.decryptToString(Base64.getUrlDecoder().decode(value)).split(SEP, -1);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String nz(String s) { return s == null ? "" : s; }

    private static String en(String s) { return s.isEmpty() ? null : s; }
}
