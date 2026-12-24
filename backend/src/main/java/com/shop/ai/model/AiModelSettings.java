package com.shop.ai.model;

import com.shop.ai.model.anthropic.AnthropicModelClient;

/**
 * 어떤 모델을 쓰는가 (유료 호출 잠금, 인계 12-3). 기본은 OFF라 아무것도 정하지 않은 환경에서는 가짜 답도 유료 호출도 없다.
 * 실제 모델은 mode, paidEnabled, 키 셋이 모두 있어야 만들어진다. 하나라도 빠지면 앱이 뜨지 않는다.
 *
 * @param paidEnabled 유료 호출을 켜는 따로 둔 스위치. 환경마다 기본 꺼짐
 * @param apiKey      환경 변수 SHOP_AI_ANTHROPIC_API_KEY. 다른 곳에 옮겨 적거나 출력하지 않는다
 * @param fakeScript  가짜 모델이 정해 준 대로 답할 때 읽을 파일(서버 설정으로만). FAKE가 아니면 쓰지 않는다
 */
public record AiModelSettings(Mode mode, boolean paidEnabled, String apiKey, String baseUrl, String fakeScript) {

    public enum Mode { OFF, FAKE, ANTHROPIC }

    /** OFF면 null: 에이전트를 내놓지 않고 접수도 받지 않는다 */
    public AiModelClient open() {
        return switch (mode == null ? Mode.OFF : mode) {
            case OFF -> null;
            case FAKE -> new DemoAiModelClient(fakeScript);
            case ANTHROPIC -> {
                if (!paidEnabled) throw new IllegalStateException("유료 모델 호출이 꺼져 있습니다 (shop.ai.model.paid-enabled)");
                yield AnthropicModelClient.create(apiKey, baseUrl);
            }
        };
    }

    @Override
    public String toString() { return "AiModelSettings[" + mode + ", paidEnabled=" + paidEnabled + ", apiKey=" + (apiKey == null || apiKey.isBlank() ? "없음" : "있음") + "]"; }
}
