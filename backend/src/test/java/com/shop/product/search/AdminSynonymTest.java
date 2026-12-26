package com.shop.product.search;

import com.shop.display.domain.DictionaryRow;
import com.shop.display.mapper.SearchDictionaryMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** 관리자 사전과 고객 검색의 연결. DB 실행은 별도 통합 시험에서 확인한다. */
class AdminSynonymTest {
    @Test void activeSynonymUsesExistingConceptAndExpiresWithinMinute() {
        SearchDictionaryMapper mapper = mock(SearchDictionaryMapper.class);
        Clock clock = mock(Clock.class);
        DictionaryRow row = synonym("현장별칭", "[\"skirt\"]", false);
        when(mapper.search("SYNONYM", null, "ACTIVE", null, 0, Integer.MAX_VALUE)).thenReturn(List.of(row));
        when(clock.millis()).thenReturn(1000L);
        SearchDictionary dictionary = new SearchDictionary(mapper, clock);
        assertThat(dictionary.split("현장별칭")).containsExactly("현장별칭");
        assertThat(dictionary.of("현장별칭")).containsAll(dictionary.of("skirt"));
        assertThat(dictionary.of("skirt")).noneMatch(c -> c.names().contains("현장별칭"));
        when(mapper.search("SYNONYM", null, "ACTIVE", null, 0, Integer.MAX_VALUE)).thenReturn(List.of());
        when(clock.millis()).thenReturn(61000L);
        assertThat(dictionary.of("현장별칭")).isEmpty();
    }

    @Test void bidirectionalSynonymAlsoFindsUnknownTarget() {
        SearchDictionaryMapper mapper = mock(SearchDictionaryMapper.class);
        when(mapper.search("SYNONYM", null, "ACTIVE", null, 0, Integer.MAX_VALUE))
                .thenReturn(List.of(synonym("새별칭", "[\"새상품명\"]", true)));
        SearchDictionary dictionary = new SearchDictionary(mapper, Clock.systemUTC());
        assertThat(dictionary.of("새별칭")).anyMatch(c -> c.names().contains("새상품명"));
        assertThat(dictionary.of("새상품명")).anyMatch(c -> c.names().contains("새별칭"));
    }

    @Test void newlyRegisteredSynonymAppearsAfterRefresh() {
        SearchDictionaryMapper mapper = mock(SearchDictionaryMapper.class);
        Clock clock = mock(Clock.class);
        when(clock.millis()).thenReturn(1000L);
        when(mapper.search("SYNONYM", null, "ACTIVE", null, 0, Integer.MAX_VALUE)).thenReturn(List.of());
        SearchDictionary dictionary = new SearchDictionary(mapper, clock);
        assertThat(dictionary.of("현장별칭")).isEmpty();
        when(mapper.search("SYNONYM", null, "ACTIVE", null, 0, Integer.MAX_VALUE))
                .thenReturn(List.of(synonym("현장별칭", "[\"skirt\"]", false)));
        when(clock.millis()).thenReturn(31000L);
        assertThat(dictionary.of("현장별칭")).containsAll(dictionary.of("skirt"));
    }

    private static DictionaryRow synonym(String keyword, String targets, boolean both) {
        DictionaryRow row = new DictionaryRow();
        row.keywordVal = keyword;
        row.targetKeywordJson = targets;
        row.bidirectionalYn = both ? "Y" : "N";
        return row;
    }
}
