package com.shop.member.idv;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 가짜 본인인증 업체 (IM-24 A, 로컬·테스트 전용). shop.member.identity-verification.client = fake 일 때만 뜬다.
 * 거래번호마다 정해진 사람을 돌려준다: 테스트가 {@link #prepare}로 정한 결과, 없으면 거래번호로 만든 고정 값(만 30세 김테스트).
 */
@Component
@ConditionalOnProperty(name = "shop.member.identity-verification.client", havingValue = "fake")
public class FakeIdentityVerificationClient implements IdentityVerificationClient {

    private final Map<String, IdentityResult> prepared = new ConcurrentHashMap<>();

    @Override
    public String start(String methodCd) {
        return "FAKE-" + UUID.randomUUID();
    }

    @Override
    public IdentityResult result(String transactionNo) {
        IdentityResult r = prepared.get(transactionNo);
        if (r != null) return r;
        int h = Math.abs(transactionNo.hashCode());
        String phone = String.format("010%08d", h % 100_000_000);
        return new IdentityResult(true, null, "김테스트", LocalDate.now().minusYears(30).withDayOfYear(1 + h % 300), h % 2 == 0 ? "FEMALE" : "MALE",
                false, phone, "SKT", "FAKE-CI-" + UUID.nameUUIDFromBytes(transactionNo.getBytes(StandardCharsets.UTF_8)));
    }

    /** 테스트: 이 거래번호의 결과를 정한다(같은 CI로 두 번 가입, 만 14세 미만, 실패 등). */
    public void prepare(String transactionNo, IdentityResult result) {
        prepared.put(transactionNo, result);
    }
}
