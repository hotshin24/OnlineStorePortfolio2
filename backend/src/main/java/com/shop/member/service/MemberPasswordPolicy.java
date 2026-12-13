package com.shop.member.service;

import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.member.MemberProperties;
import org.springframework.stereotype.Component;

/**
 * 회원 비밀번호 작성 규칙 (C-294 A, 구현 IM-374 A): 정책값 PASSWORD_MIN_LENGTH(8자) 이상, 영문·숫자·특수문자 중
 * PASSWORD_MIN_CHAR_TYPES(2종류) 이상, 정규화한 로그인 이메일과 같으면 거절. 가입·변경·재설정(링크·본인인증)이 함께 쓴다.
 * 길이 상한 64자는 요청 검사가 막는다. 관리자 규칙(AD-24 A)과는 따로다.
 */
@Component
public class MemberPasswordPolicy {

    private final MemberProperties props;

    public MemberPasswordPolicy(MemberProperties props) {
        this.props = props;
    }

    /** @param email 그 회원의 로그인 이메일(정규화 전이어도 됨) */
    public void check(String password, String email) {
        if (password == null || password.length() < props.passwordMinLength() || password.length() > 64)
            throw violation(props.passwordMinLength() + "~64자로 입력하세요.");
        boolean letter = false, digit = false, special = false;
        for (char c : password.toCharArray()) {
            if (Character.isWhitespace(c)) throw violation("공백은 쓸 수 없습니다.");
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) letter = true;
            else if (c >= '0' && c <= '9') digit = true;
            else special = true;
        }
        int types = (letter ? 1 : 0) + (digit ? 1 : 0) + (special ? 1 : 0);
        if (types < props.passwordMinCharTypes())
            throw violation("영문·숫자·특수문자 중 " + props.passwordMinCharTypes() + "종류 이상을 섞으세요.");
        if (email != null && Normalize.email(password).equals(Normalize.email(email)))
            throw violation("이메일과 같은 비밀번호는 쓸 수 없습니다.");
    }

    private static BusinessException violation(String msg) {
        return new BusinessException(ErrorCode.PASSWORD_RULE_VIOLATION, msg);
    }
}
