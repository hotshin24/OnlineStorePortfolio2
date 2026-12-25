package com.shop.member.eligibility;

import com.shop.common.code.CodeCache;
import com.shop.common.code.CodeRows;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 임직원으로 인정하는 회사 이메일 주소 목록 (C-332 A, 공통코드 EMPLOYEE_EMAIL_DOMAIN의 이름 칸). 글자까지 똑같을 때만 인정한다.
 * 회사 이메일을 받을 수 있다는 뜻일 뿐 실제 재직이 확인된 것은 아니다.
 */
@Component
public class EmployeeEmailDomains {

    public static final String GROUP = "EMPLOYEE_EMAIL_DOMAIN";
    private static final Pattern DOMAIN = Pattern.compile("(?=.{4,50}$)([a-z0-9]([a-z0-9-]*[a-z0-9])?\\.)+[a-z][a-z0-9-]*[a-z0-9]");
    /** 누구나 만들 수 있는 이메일. 목록에 넣지도 못한다 */
    private static final Set<String> PUBLIC = Set.of("gmail.com", "googlemail.com", "naver.com", "daum.net", "hanmail.net", "kakao.com", "nate.com", "outlook.com", "outlook.kr", "hotmail.com", "live.com",
            "msn.com", "yahoo.com", "yahoo.co.kr", "icloud.com", "me.com", "mac.com", "proton.me", "protonmail.com", "gmx.com", "aol.com", "yandex.com", "mail.com", "zoho.com", "qq.com", "163.com");
    /** + 뒤에 아무 말이나 붙여도 같은 편지함이라, 한 사람이 여러 계정을 인증하지 못하게 받지 않는다 */
    private static final Pattern LOCAL = Pattern.compile("[a-z0-9._-]{1,64}");

    private final CodeCache codes;

    public EmployeeEmailDomains(CodeCache codes) { this.codes = codes; }

    /** 목록에 넣을 수 있는 주소인가. 관리자가 코드를 더하거나 고칠 때 본다 */
    public static boolean registrable(String domain) { return domain != null && DOMAIN.matcher(domain).matches() && !PUBLIC.contains(domain); }

    /** @param email 앞뒤 공백을 떼고 소문자로 바꾼 주소 */
    public boolean accepts(String email) {
        if (email == null) return false;
        int at = email.indexOf('@');
        if (at < 1 || !LOCAL.matcher(email.substring(0, at)).matches()) return false;
        String domain = email.substring(at + 1).toLowerCase(Locale.ROOT);
        return registrable(domain) && codes.values(GROUP).values().stream().map(v -> (CodeRows.Value) v).anyMatch(v -> domain.equals(v.codeNm) && codes.selectable(GROUP, v.codeCd));
    }
}
