package com.shop.ai.outfit;

import com.shop.ai.search.SearchAnswer.Choices;

import java.util.List;
import java.util.Map;

/** 코디 도구가 답 검사로 넘기는 것. 모델은 묶음 번호만 고른다. offer는 묶음이 없을 때 서버가 만든 단추 */
public record OutfitTurn(OutfitState state, Map<String, List<OutfitState.Item>> sets, Choices offer) {}
