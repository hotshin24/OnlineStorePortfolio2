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
    private final org.springframework.beans.factory.ObjectProvider<com.shop.member.mapper.MemberMapper> members;
    private final org.springframework.beans.factory.ObjectProvider<com.shop.common.crypto.FieldCipher> cipher;

    public FakeIdentityVerificationClient(org.springframework.beans.factory.ObjectProvider<com.shop.member.mapper.MemberMapper> members,
                                          org.springframework.beans.factory.ObjectProvider<com.shop.common.crypto.FieldCipher> cipher) {
        this.members = members;
        this.cipher = cipher;
    }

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

    /**
     * 데모 회원의 본인 정보 다시 인증 (구현 IM-513 A): 그 회원의 지금 이름·생년월일·휴대폰을 그대로 돌려주고, CI는 데모 데이터 규칙
     * DEMO-CI-{회원 ID}(DemoSeed)로 만든다. 그래서 데모 회원은 인증이 맞고, 다른 CI로 가입한 회원은 서버가 IDENTITY_MISMATCH로 거절한다.
     * 테스트가 그 뒤 prepare로 결과를 정하면 그 값이 쓰인다.
     */
    @Override
    public void startedForMember(String transactionNo, long memberId) {
        com.shop.member.mapper.MemberMapper mapper = members.getIfAvailable();
        com.shop.common.crypto.FieldCipher c = cipher.getIfAvailable();
        if (mapper == null || c == null) return;
        com.shop.member.domain.MemberRow m = mapper.findMember(memberId);
        com.shop.member.domain.MemberDetailRow d = mapper.findDetail(memberId);
        if (m == null || d == null) return;
        String phone = d.getMobilePhoneNumberEnc() == null ? null : c.decryptToString(d.getMobilePhoneNumberEnc());
        prepared.putIfAbsent(transactionNo, new IdentityResult(true, null, m.getMemberNm(), m.getBirthDt(), d.getGenderCd(),
                "Y".equals(d.getForeignerYn()), phone, d.getMobileCarrierCd(), "DEMO-CI-" + memberId));
    }

    /** 데모 창에서 "데모 회원"을 고르면 (구현 IM-521 A): 그 회원의 지금 값과 CI DEMO-CI-{회원 ID}를 이 거래의 결과로 덮어쓴다 */
    public void actAs(String transactionNo, long memberId) {
        prepared.remove(transactionNo);
        startedForMember(transactionNo, memberId);
    }

    /** 테스트: 이 거래번호의 결과를 정한다(같은 CI로 두 번 가입, 만 14세 미만, 실패 등). */
    public void prepare(String transactionNo, IdentityResult result) {
        prepared.put(transactionNo, result);
    }
}
