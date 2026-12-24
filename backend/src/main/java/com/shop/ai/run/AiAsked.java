package com.shop.ai.run;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * 저장하는 질문 (암호화하기 전의 글). 글로 쓴 질문은 그대로 두고, 단추나 고른 상품이 딸린 것만 제어문자로 시작하는 JSON이다.
 * 접수에서 제어문자가 든 질문을 받지 않으므로 고객이 글로 써서 "단추를 눌러 동의했다"를 흉내 낼 수 없다 (AI-104).
 *
 * @param text     화면과 모델에 보이는 글. 단추면 단추의 글자
 * @param choice   고른 단추: runNo, optionNo와 그때 서버가 읽은 단추 전체
 * @param selected 화면에서 고른 상품: skuId, styleNo, label
 */
record AiAsked(String text, JsonNode choice, JsonNode selected) {

    private static final char MARK = '\u0001';

    static AiAsked read(String saved) {
        if (saved.isEmpty() || saved.charAt(0) != MARK) return new AiAsked(saved, null, null);
        JsonNode n = AiRunStore.JSON.readTree(saved.substring(1));
        return new AiAsked(n.path("text").asString(""), n.get("choice"), n.get("selected"));
    }

    String write() {
        if (choice == null && selected == null) return text;
        ObjectNode n = AiRunStore.JSON.createObjectNode().put("text", text);
        if (choice != null) n.set("choice", choice);
        if (selected != null) n.set("selected", selected);
        return MARK + n.toString();
    }

    /** 모델에 줄 글 */
    String forModel() { return selected == null ? text : "[고른 상품 " + selected.path("label").asString("") + "]\n" + text; }

    static boolean clean(String question) { return question.chars().noneMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t'); }
}
