package com.shop.ai.search;

import com.shop.common.crypto.FieldCipher;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.Base64;

/**
 * 화면이 들고 다니는 상태 (AI-108 B). 서버만 풀 수 있고, 회원·기기·대화·바탕이 된 답·끝나는 시각이 함께 들어 있다.
 * 본인 확인에서 걸리면 까닭을 가르지 않는다.
 */
@Component
public class SearchTokens {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String TYPE = "PRODUCT_SEARCH_1";
    static final int MAX_LENGTH = 40_000;

    public record Owner(long memberId, long deviceId) {}

    /** @param runNo 이 상태의 바탕이 된 마지막 성공한 답 */
    public record Opened(String conversationNo, String runNo, LocalDateTime expiresAt, SearchState state) {}

    private record Body(String type, long memberId, long deviceId, String conversationNo, String runNo, LocalDateTime expiresAt, SearchState state) {}

    /** 남의 것, 고친 것, 끝난 것 */
    public static class Rejected extends RuntimeException {
        Rejected() { super("상태 토큰", null, false, false); }
    }

    private final FieldCipher cipher;

    public SearchTokens(FieldCipher cipher) { this.cipher = cipher; }

    public String seal(Owner o, Opened s) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(cipher.encrypt(JSON.writeValueAsString(
                new Body(TYPE, o.memberId, o.deviceId, s.conversationNo, s.runNo, s.expiresAt, s.state))));
    }

    public Opened open(Owner o, String token, LocalDateTime now) {
        Body b;
        try {
            if (token == null || token.length() > MAX_LENGTH) throw new Rejected();
            b = JSON.readValue(cipher.decryptToString(Base64.getUrlDecoder().decode(token)), Body.class);
        } catch (IllegalArgumentException | JacksonException e) {
            throw new Rejected();
        }
        if (!TYPE.equals(b.type) || b.memberId != o.memberId || b.deviceId != o.deviceId || !b.expiresAt.isAfter(now)) throw new Rejected();
        return new Opened(b.conversationNo, b.runNo, b.expiresAt, b.state);
    }
}
