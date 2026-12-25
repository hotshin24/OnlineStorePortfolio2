package com.shop.designreview;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;

/**
 * 설계 검토 화면의 설정 (14번 에이전트, 검토-1~7). 켜지 않으면 주소가 없다(404).
 *
 * @param dir     규칙 검사가 만든 runs.jsonl과 그 파일들이 있는 폴더 하나. 이 밖은 읽지 않는다
 * @param commit  이 서버를 만든 커밋. 모르면 비워 둔다
 * @param screens 화면마다 ON, TRIAL(시험용), OFF. 적지 않은 화면은 시험용이다
 */
@ConfigurationProperties("shop.design-review")
public record DesignReviewProperties(@DefaultValue("false") boolean enabled, Path dir, String commit, @DefaultValue Map<Screen, State> screens) {

    public enum Screen { SUMMARY, DOMAIN, TABLE, FINDINGS, COMPARE, HISTORY, IMPACT }

    public enum State { ON, TRIAL, OFF }

    /** 검증하지 않은 화면이 켜진 것처럼 보이지 않게 기본은 시험용, 자료가 아직 없는 영향도는 꺼짐 */
    public State state(Screen s) { return screens.getOrDefault(s, s == Screen.IMPACT ? State.OFF : State.TRIAL); }

    public Map<Screen, State> all() {
        Map<Screen, State> m = new EnumMap<>(Screen.class);
        for (Screen s : Screen.values()) m.put(s, state(s));
        return m;
    }
}
