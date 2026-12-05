package com.shop.member.service;

import com.shop.common.crypto.FieldCipher;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Base64;

/** 가입 진행 쿠키 값 만들기·읽기. 값이 틀리거나 다른 키로 만든 것이면 null. */
@Component
public class JoinTicketCodec {

    private static final String SEP = "\u001f";
    private final FieldCipher cipher;

    public JoinTicketCodec(FieldCipher cipher) {
        this.cipher = cipher;
    }

    public String encode(JoinTicket t) {
        String plain = String.join(SEP, "v1", Long.toString(t.logId()), t.occurredAt().toString(), t.name(), t.birthDate().toString(),
                nz(t.genderCd()), t.foreigner() ? "Y" : "N", nz(t.mobilePhone()), nz(t.mobileCarrierCd()));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(cipher.encrypt(plain));
    }

    public JoinTicket decode(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            String[] p = cipher.decryptToString(Base64.getUrlDecoder().decode(value)).split(SEP, -1);
            if (p.length != 9 || !"v1".equals(p[0])) return null;
            return new JoinTicket(Long.parseLong(p[1]), LocalDateTime.parse(p[2]), p[3], LocalDate.parse(p[4]), en(p[5]),
                    "Y".equals(p[6]), en(p[7]), en(p[8]));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String nz(String s) { return s == null ? "" : s; }
    private static String en(String s) { return s.isEmpty() ? null : s; }
}
