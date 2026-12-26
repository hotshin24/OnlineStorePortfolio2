package com.shop.ai.engine;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** 질문의 이메일, 인증정보, 주소 (결정 대기 25번 A) */
class AiPrivateTextTest {

    private static boolean in(String s) { return AiPrivateText.in(AiPhoneNumber.plain(s)); }

    @ParameterizedTest(name = "막음: {0}")
    @ValueSource(strings = {
            "hong@example.com 주문 확인해 주세요", "이메일은hong.gil-dong+shop@mail.example.co.kr입니다", "hong @ example.com", "ｈｏｎｇ＠ｅｘａｍｐｌｅ．ｃｏｍ", "hong@\u200Bexample.com", "hong(at)example(dot)com", "hong 골뱅이 example 닷 컴", "hong골뱅이example.com",
            "비밀번호는 Demo1234!", "비밀번호: abcd1234", "비번 qwer1234 인데 안 돼요", "my password is Demo1234!", "password=hunter22", "인증번호 482913", "인증 번호는 4829이래요", "인증코드: 123456", "OTP 123456", "cvc 123", "verification code is 482913",
            "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abcDEF123456", "Authorization: Bearer abcdefghijklmnop1234",
            "서울 강남구 테헤란로 123으로 보내 주세요", "서울특별시 강남구 테헤란로 152", "강남구 테헤란로123", "성남시 분당구 판교역로 166", "수원시 영통구 광교로42번길 80-1", "서울 테헤란로 123", "101동 1001호예요", "101 동 1001 호", "역삼동 737번지",
            "123 Teheran-ro, Gangnam-gu", "Teheran-ro 152",
            "hong(골뱅이)naver.com", "hong@네이버.com", "문의\\nhong@example.com", "482913이 인증번호예요", "인증번호 [482913]", "인증번호로 482913 왔어요", "pw: Demo1234!", "암호는 Demo1234!", "비밀번호를 Demo1234!로", "비밀번호 -> Demo1234!", "비밀번호 12345678",
            "역삼동 123-45", "성남시 분당구 정자동 178-1", "횡계리 321-5", "테헤란로152번길 10", "강남대로 396", "101-1001호", "부산 해운대로 570"})
    void blocked(String s) {
        assertThat(in(s)).isTrue();
        assertThat(AiPrivateText.hide(AiPhoneNumber.plain(s))).containsAnyOf(AiPrivateText.EMAIL_HIDDEN, AiPrivateText.SECRET_HIDDEN, AiPrivateText.ADDRESS_HIDDEN);
    }

    @Test
    @DisplayName("접수와 전송의 개인정보 검사를 함께 확인한다")
    void privacyBoundaries() {
        for (String text : new String[]{"비밀번호: 1234", "비번 1234", "비밀번호 qwerasdf", "password=qwerasdf", "테헤란로 152", "역삼동 12-3", "ｈｏｎｇ＠ｅｘａｍｐｌｅ．ｃｏｍ"}) {
            assertThat(in(text)).isTrue();
            assertThat(AiPrivateText.hide(text)).containsAnyOf(AiPrivateText.SECRET_HIDDEN, AiPrivateText.EMAIL_HIDDEN, AiPrivateText.ADDRESS_HIDDEN);
        }
        for (String text : new String[]{"비밀번호 변경 방법", "비밀번호 2026년 변경 건수", "비밀번호 1234자 규칙", "password reset help", "코트 1234원"}) {
            assertThat(in(text)).isFalse();
            assertThat(AiPrivateText.hide(text)).isEqualTo(text);
        }
    }

    @Test
    @DisplayName("키 모양: 앞 글자와 뒤 글자를 이어 만든 가짜 값으로 본다 (키처럼 보이는 글자를 저장소에 두지 않는다)")
    void keyShapes() {
        for (String head : new String[]{"sk-", "ghp_", "xoxb-"}) assertThat(in("이 값 " + head + "abcdefgh".repeat(3))).as(head).isTrue();
        assertThat(in("AKIA" + "ABCDEFGH".repeat(2))).isTrue();
    }

    @ParameterizedTest(name = "통과: {0}")
    @ValueSource(strings = {
            "MW26FWCT001 M 재고 있어?", "주문 20261213-379212 언제 와?", "회원 M0837965194 등급은?", "PCR-20261218-003 결재해도 돼?", "REF-7KQ2 상태", "8cf75742-9fe0-7b02-2197-3404e1e60cee 실행 설명",
            "비밀번호를 바꾸고 싶어요", "비밀번호 90일 규칙이 뭐야?", "비밀번호 2026-12-24에 바꾼 관리자", "인증번호 500건이 왜 늘었어?", "how do I reset my password?", "인증번호가 안 와요", "pink coat 230", "shipping 3000",
            "서울 매장 있어요?", "서울 기준으로 3월 매출", "부산 창고로 20개 옮기기", "5번길 상품", "번길 5", "서울 5번길 매장", "부산으로 10벌 보낸 이동", "다시 세로 52", "필요시 바로 2개", "구 상품별로 5건", "이천 창고 재고", "가로 30 세로 52.5cm", "12월 24일부터 7일", "상품평 101호점", "2동 3층", "동대문구 매출",
            "인증번호 2026-12-24 발송", "인증번호 2026년 발송 수", "인증번호 429 오류", "otp 500 오류", "인증번호 100 이상 보낸 날", "비밀번호 10-64자 규칙", "암호 걸린 엑셀 3개", "도시별로 10", "즉시 바로 1", "품절시 새로 100 입고", "부산 바로 20",
            "화성시 물류센터로 100", "그대로 100", "창고 이동 500-100", "재고 이동 12-24", "수량 정리 100-50", "활동 100-20", "자동 100-3", "수동 500-20", "송장 1234-5678호기", "look at shop.com",
            "코트 @ 30% 할인", "@monowave 인스타", "3.5점이 평균이야?", "avg 4.5 점 2개"})
    void allowed(String s) {
        assertThat(in(s)).isFalse();
        assertThat(AiPrivateText.hide(s)).isEqualTo(s);
    }

    @ParameterizedTest(name = "번길까지: {0}")
    @ValueSource(strings = {"광주 북구 첨단과기로 123번길 5", "광주 북구 첨단과기로123번길 5-2", "수원시 영통구 광교로 42번길 80-1", "첨단과기로 123번길 5", "부산 중앙대로 1001번길 10", "서울 강남구 테헤란로 12길 7"})
    void wholeSideRoad(String s) {
        assertThat(AiPrivateText.hide(s + "로 보내 주세요")).matches("(?:부산 )?\\[주소]로 보내 주세요");
    }

    @Test
    @DisplayName("끊기지 않는 긴 글도 바로 끝난다")
    void longText() {
        long t = System.nanoTime();
        for (String c : new String[]{"a", "9", "가", "로", "동", "a.", "a@"}) AiPrivateText.hide(c.repeat(20_000));
        assertThat(java.time.Duration.ofNanos(System.nanoTime() - t)).isLessThan(java.time.Duration.ofSeconds(3));
    }

    @Test
    @DisplayName("보내기 바로 앞: 그 모양만 바뀌고 JSON의 모양, 번호, 금액, 시각은 그대로")
    void hide() {
        String sent = "{\"title\":\"hong@example.com 문의\",\"memo\":\"서울 강남구 테헤란로 123, 101동 1001호\",\"note\":\"비밀번호: abcd1234\",\"orderNo\":\"20261213-010123\",\"asOf\":\"2026-12-24T22:16:05.017123456\",\"amount\":4688000000}";
        assertThat(AiPrivateText.hide(sent)).isEqualTo("{\"title\":\"[이메일] 문의\",\"memo\":\"[주소], [주소]\",\"note\":\"[인증정보]\",\"orderNo\":\"20261213-010123\",\"asOf\":\"2026-12-24T22:16:05.017123456\",\"amount\":4688000000}");
    }
}
