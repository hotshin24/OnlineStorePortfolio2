package com.shop.ai.search;

import com.shop.ai.search.SearchState.Kind;
import com.shop.ai.search.SearchState.Sort;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.KeyProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import javax.crypto.spec.SecretKeySpec;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 대화 상태와 화면이 들고 다니는 토큰 (AI-108 B, AI-110 A) */
class SearchStateTest {

    private static final SearchState S = SearchState.EMPTY.set(Kind.CATEGORY, List.of("TOP/KNIT"), true).set(Kind.SIZE, List.of("M"), true).set(Kind.MAX_PRICE, List.of("300000"), true);

    @Test
    @DisplayName("말하지 않은 조건은 남고, 예산은 이하와 미만 가운데 하나만, 대분류가 바뀌면 사이즈가 빠진다")
    void set() {
        assertThat(S.set(Kind.COLOR, List.of("BLACK", "NAVY"), false).values(Kind.MAX_PRICE)).containsExactly("300000");
        assertThat(S.set(Kind.PRICE_BELOW, List.of("200000"), true).has(Kind.MAX_PRICE)).isFalse();
        assertThat(S.set(Kind.MIN_PRICE, List.of("400000"), true).has(Kind.MAX_PRICE)).as("뒤집힌 범위는 새로 말한 쪽").isFalse();
        assertThat(S.set(Kind.CATEGORY, List.of("SHOES"), true).has(Kind.SIZE)).isFalse();
        assertThat(S.set(Kind.CATEGORY, List.of("TOP/SHIRT"), true).values(Kind.SIZE)).containsExactly("M");
        assertThat(S.set(Kind.CATEGORY, List.of("TOP", "BAG"), true).set(Kind.SIZE, List.of("M"), true).set(Kind.CATEGORY, List.of("TOP"), true).values(Kind.SIZE)).as("좁히면 사이즈가 남는다").containsExactly("M");
        for (Runnable bad : List.<Runnable>of(() -> S.set(Kind.COLOR, List.of("검정"), true), () -> S.set(Kind.GENDER, List.of("MALE", "FEMALE"), true), () -> S.set(Kind.SIZE, List.of("S", "M", "L", "XL"), true), () -> S.set(Kind.MAX_PRICE, List.of("1e9"), true)))
            assertThatThrownBy(bad::run).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("조건의 지문은 조건만 본다: 보인 상품과 정렬이 달라도 같고, 값이나 필수 여부가 다르면 다르다")
    void hash() {
        assertThat(S.show(List.of("MW26FWKN101")).sort(Sort.PRICE_ASC).conditionHash()).isEqualTo(S.conditionHash());
        assertThat(S.set(Kind.SIZE, List.of("M"), false).conditionHash()).isNotEqualTo(S.conditionHash());
        assertThat(S.remove(Kind.SIZE, null).conditionHash()).isNotEqualTo(S.conditionHash());
    }

    @Test
    @DisplayName("모델에 줄 한 줄: 조건과 방금 보인 차례")
    void describe() {
        assertThat(SearchState.EMPTY.describe()).isEmpty();
        assertThat(S.show(List.of("MW26FWKN101", "MW26FWKN102")).show(List.of("MW26FWKN103")).describe())
                .isEqualTo("[Current filters: CATEGORY=TOP/KNIT, SIZE=M, MAX_PRICE=300000. Products on screen in order: 1) MW26FWKN103]");
    }

    @Test
    @DisplayName("토큰: 본인의 같은 기기만, 끝나기 전에만, 고치면 거절. 열면 상태가 그대로다")
    void token() {
        KeyProvider keys = Mockito.mock(KeyProvider.class);
        Mockito.when(keys.currentEncryptionVersion()).thenReturn(1);
        Mockito.when(keys.encryptionKey(1)).thenReturn(new SecretKeySpec(new byte[32], "AES"));
        FieldCipher cipher = new FieldCipher(keys);
        SearchTokens tokens = new SearchTokens(cipher);
        LocalDateTime now = LocalDateTime.of(2026, 12, 24, 20, 0);
        SearchTokens.Owner me = new SearchTokens.Owner(1, 10);
        SearchTokens.Opened o = new SearchTokens.Opened("c", "r", now.plusMinutes(30), S.show(List.of("MW26FWKN101")).exclude(List.of("MW26FWKN102")));
        String t = tokens.seal(me, o);
        assertThat(tokens.open(me, t, now)).isEqualTo(o);
        byte[] raw = Base64.getUrlDecoder().decode(t);
        raw[raw.length - 1] ^= 1;
        String changed = Base64.getUrlEncoder().withoutPadding().encodeToString(raw), other = Base64.getUrlEncoder().withoutPadding().encodeToString(cipher.encrypt("{\"text\":\"다른 암호문\"}"));
        for (Runnable bad : List.<Runnable>of(() -> tokens.open(new SearchTokens.Owner(2, 10), t, now), () -> tokens.open(new SearchTokens.Owner(1, 11), t, now), () -> tokens.open(me, t, now.plusMinutes(30)),
                () -> tokens.open(me, changed, now), () -> tokens.open(me, other, now), () -> tokens.open(me, null, now), () -> tokens.open(me, "%%", now), () -> tokens.open(me, "", now)))
            assertThatThrownBy(bad::run).isInstanceOf(SearchTokens.Rejected.class);
    }

    @Test
    @DisplayName("HX-30: 출처를 적기 전의 답을 다시 열면 화면에도 출처가 없고, 그 토큰으로 이어 가도 생기지 않는다")
    void oldAnswerShown() {
        KeyProvider keys = Mockito.mock(KeyProvider.class);
        Mockito.when(keys.currentEncryptionVersion()).thenReturn(1);
        Mockito.when(keys.encryptionKey(1)).thenReturn(new SecretKeySpec(new byte[32], "AES"));
        SearchTokens tokens = new SearchTokens(new FieldCipher(keys));
        LocalDateTime now = LocalDateTime.of(2026, 12, 26, 6, 0);
        java.util.Map<String, Object> cond = new java.util.HashMap<>(java.util.Map.of("kind", "MAX_PRICE", "value", "300000", "must", true, "label", "Up to ₩300,000"));
        java.util.Map<String, Object> search = new java.util.HashMap<>(java.util.Map.of("conditions", List.of(cond), "relaxed", List.of(), "shown", List.of(), "last", List.of(), "excluded", List.of(), "sort", "MATCH"));
        new ProductSearchConversation(tokens).present(new com.shop.ai.tool.AiSubject.Member(1, 10), "c", "r", now.plusMinutes(30), new java.util.HashMap<>(java.util.Map.of("search", search)));
        assertThat(cond).containsEntry("source", null);
        SearchState back = tokens.open(new SearchTokens.Owner(1, 10), (String) search.get("stateToken"), now).state();
        assertThat(back.conditions()).singleElement().satisfies(c -> assertThat(c.source()).isNull());
    }
}
