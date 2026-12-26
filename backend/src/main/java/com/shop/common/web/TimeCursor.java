package com.shop.common.web;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Base64;

/** 새 것부터 보는 목록의 커서 (일시, 번호). 같은 일시가 여럿이어도 빠지거나 겹치지 않는다 */
public record TimeCursor(LocalDateTime at, long id) {

    public String encode() { return Base64.getUrlEncoder().withoutPadding().encodeToString((at + "|" + id).getBytes(StandardCharsets.UTF_8)); }

    /** 비었으면 null(첫 쪽), 틀리면 400 */
    public static TimeCursor decode(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            String[] p = new String(Base64.getUrlDecoder().decode(s), StandardCharsets.UTF_8).split("\\|", -1);
            if (p.length != 2) throw new IllegalArgumentException();
            return new TimeCursor(LocalDateTime.parse(p[0]), Long.parseLong(p[1]));
        } catch (RuntimeException e) {
            throw new BusinessException(ErrorCode.INVALID_CURSOR, "목록 커서가 올바르지 않습니다. 처음부터 다시 불러오세요.");
        }
    }
}
