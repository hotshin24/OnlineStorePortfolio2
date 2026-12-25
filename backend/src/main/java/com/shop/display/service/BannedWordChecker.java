package com.shop.display.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.display.domain.BannedWords;
import com.shop.display.domain.BannedWords.Hit;
import com.shop.display.domain.BannedWords.Rule;
import com.shop.display.domain.DictionaryRow;
import com.shop.display.mapper.SearchDictionaryMapper;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

/**
 * 쓰는 중인 금칙어로 글을 본다. 승인하거나 그만 쓰면 바로 달라지도록 매번 읽는다(수십 행).
 * 상품평, 판매자 답글, 상품 Q&A는 저장하지 않고 걸린 말을 알려 준다. 1:1 문의는 막지 않고 상담원에게 표시만 한다 (IM-1422 A).
 */
@Service
public class BannedWordChecker {

    public enum Use { REVIEW, QNA, INQUIRY, SEARCH }

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final SearchDictionaryMapper mapper;

    public BannedWordChecker(SearchDictionaryMapper mapper) {
        this.mapper = mapper;
    }

    /** 상품평과 답글, 상품 Q&A를 저장하기 전에. 걸리면 400 BANNED_WORD_FOUND와 words(글에 적힌 말) */
    public void requireClean(Use use, String text) {
        if (use == Use.INQUIRY) throw new IllegalArgumentException("1:1 문의는 막지 않는다 (IM-1422 A)");
        List<Hit> hits = find(use, text);
        if (hits.isEmpty()) return;
        List<String> words = hits.stream().map(Hit::matched).distinct().toList();
        throw new BusinessException(ErrorCode.BANNED_WORD_FOUND, "쓸 수 없는 말이 있습니다: " + String.join(", ", words) + ". 이 말을 빼고 다시 저장해 주세요.", Map.of("words", words));
    }

    /** 1:1 문의 화면의 "거친 말이 있음"과 검색어 숨기기 */
    public List<Hit> find(Use use, String text) {
        return text == null || text.isBlank() ? List.of() : BannedWords.find(text, mapper.findActiveBlocked(use.name()).stream().map(BannedWordChecker::rule).toList());
    }

    static Rule rule(DictionaryRow r) {
        List<String> except = r.exceptionKeywordJson == null ? List.of() : List.of(JSON.readValue(r.exceptionKeywordJson, String[].class));
        return new Rule(r.searchDictionaryId == null ? 0 : r.searchDictionaryId, r.keywordVal, BannedWords.Method.valueOf(r.matchMethodCd), except);
    }
}
