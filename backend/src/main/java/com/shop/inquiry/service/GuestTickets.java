package com.shop.inquiry.service;

import com.shop.common.crypto.FieldCipher;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;

/**
 * 비회원 문의의 쿠키 내용. 서버 키로 암호화해 고치면 열리지 않는다.
 * 번호를 받겠다고 한 브라우저인지(SUBMIT, VIEW)와, 확인이 끝나 열어 준 문의 하나(ACCESS)를 담는다.
 * 맞는 문의가 없어 문자를 보내지 않은 때(rowId 0)에도 길이가 같게 자릿수를 맞춘다: 쿠키의 길이로 문의가 있는지 알 수 없다.
 */
@Component
public class GuestTickets {

    public enum Kind { SUBMIT, VIEW, ACCESS }

    /** @param codeId 화면이 아는 이름, rowId 인증번호 행(보내지 않았으면 0), phone 휴대폰 해시(16진수), inquiryId는 ACCESS에만 */
    public record Ticket(Kind kind, String codeId, long rowId, String phone, String inquiryNo, long inquiryId, LocalDateTime until) {}

    private static final String SEP = "\u001f";
    private final FieldCipher cipher;

    public GuestTickets(FieldCipher cipher) {
        this.cipher = cipher;
    }

    public String seal(Ticket t) {
        String plain = String.join(SEP, "gq1", String.format("%-6s", t.kind), t.codeId, String.format("%019d", t.rowId), String.format("%-64s", t.phone), String.format("%-16s", t.inquiryNo),
                String.format("%019d", t.inquiryId), String.format("%-29s", t.until));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(cipher.encrypt(plain));
    }

    /** 없거나 고쳤거나 종류가 다르거나 끝났으면 null */
    public Ticket open(String value, Kind kind, LocalDateTime now) {
        if (value == null || value.isBlank()) return null;
        try {
            String[] p = new String(cipher.decrypt(Base64.getUrlDecoder().decode(value)), StandardCharsets.UTF_8).split(SEP, -1);
            if (p.length != 8 || !"gq1".equals(p[0]) || !kind.name().equals(p[1].strip())) return null;
            Ticket t = new Ticket(kind, p[2], Long.parseLong(p[3]), p[4].strip(), p[5].strip(), Long.parseLong(p[6]), LocalDateTime.parse(p[7].strip()));
            return t.until.isAfter(now) ? t : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}
