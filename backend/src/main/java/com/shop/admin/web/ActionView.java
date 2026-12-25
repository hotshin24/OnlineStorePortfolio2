package com.shop.admin.web;

import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/** 상세 화면의 단추 하나를 켤지와 그 까닭. 화면이 짐작하지 않게 서버가 알려 주는 것이고, 처리할 때 같은 조건을 다시 본다 */
public record ActionView(String action, boolean allowed, String reason, String message) {

    private static final Map<String, String> MESSAGES = Map.of("NO_PERMISSION", "이 처리를 할 권한이 없습니다.", "STATE", "지금 상태에서는 할 수 없습니다.",
            "SAME_ADMIN", "자기가 쓴 내용은 다른 관리자가 승인합니다.", "KEEP_30_DAYS", "개인정보 유출 공지는 30일 동안 내릴 수 없습니다.", "WRITER_DELETED", "작성자가 지운 글입니다.");

    /** 막는 까닭 가운데 첫 번째. 모두 null이면 할 수 있다 */
    public static ActionView of(String action, String... blocks) {
        String reason = Stream.of(blocks).filter(Objects::nonNull).findFirst().orElse(null);
        return new ActionView(action, reason == null, reason, reason == null ? null : MESSAGES.get(reason));
    }
}
