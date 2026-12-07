package com.shop.admin.service;

import com.shop.admin.AdminProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 관리자 비밀번호 작성 규칙 (AD-24 A, 안전성 확보조치 기준 5조 5항). 해시를 만들기 전에 검사한다.
 * 같은 문자·연속 문자 반복은 3글자부터 막는다(aaa, abc, 321): 정의서는 횟수를 정하지 않아 구현이 정한 값 [확인 필요].
 */
final class PasswordRules {

    private PasswordRules() {}

    static List<String> violations(String pw, String loginId, AdminProperties p) {
        List<String> v = new ArrayList<>();
        if (pw == null || pw.length() < p.passwordMinLength()) v.add("최소 " + p.passwordMinLength() + "자");
        if (pw == null) return v;
        int types = (pw.chars().anyMatch(Character::isUpperCase) ? 1 : 0) + (pw.chars().anyMatch(Character::isLowerCase) ? 1 : 0)
                + (pw.chars().anyMatch(Character::isDigit) ? 1 : 0) + (pw.chars().anyMatch(c -> !Character.isLetterOrDigit(c)) ? 1 : 0);
        if (types < p.passwordMinCharTypes()) v.add("대문자·소문자·숫자·특수문자 중 " + p.passwordMinCharTypes() + "종류 이상");
        if (loginId != null && pw.toLowerCase(Locale.ROOT).contains(loginId.toLowerCase(Locale.ROOT))) v.add("로그인 ID를 넣을 수 없음");
        for (int i = 2; i < pw.length(); i++) {
            char a = pw.charAt(i - 2), b = pw.charAt(i - 1), c = pw.charAt(i);
            if (a == b && b == c) { v.add("같은 문자 3번 반복"); break; }
            if ((b - a == 1 && c - b == 1) || (a - b == 1 && b - c == 1)) { v.add("연속 문자 3자"); break; }
        }
        return v;
    }
}
