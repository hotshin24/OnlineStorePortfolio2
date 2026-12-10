package com.shop.admin.sms;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 가짜 문자 발송 (IM-117 A, shop.admin.sms.client = fake). 마지막으로 보낸 번호를 휴대폰 번호별로 기억해 테스트가 읽는다.
 * 로컬에서 손으로 로그인할 수 있게 번호를 백엔드 로그에도 찍는다(가짜 구현에서만, 휴대폰은 끝 4자리만). 실제 업체 구현은 번호를 로그에 남기지 않는다(SY-47 A).
 */
@Component
@ConditionalOnProperty(name = "shop.admin.sms.client", havingValue = "fake")
public class FakeSmsSender implements SmsSender {

    private static final Logger log = LoggerFactory.getLogger(FakeSmsSender.class);
    private final Map<String, String> last = new ConcurrentHashMap<>();

    @Override
    public void sendVerificationCode(String phone, String code) {
        last.put(phone, code);
        log.info("[가짜 문자] ****{} 인증번호 {}", phone.length() > 4 ? phone.substring(phone.length() - 4) : phone, code);
    }

    private final Map<String, String> lastPassword = new ConcurrentHashMap<>();

    @Override
    public void sendTemporaryPassword(String phone, String password) {
        lastPassword.put(phone, password);
        log.info("[가짜 문자] ****{} 임시 비밀번호 {}", phone.length() > 4 ? phone.substring(phone.length() - 4) : phone, password);
    }

    public String lastPassword(String phone) {
        return lastPassword.get(phone);
    }

    public String lastCode(String phone) {
        return last.get(phone);
    }
}
