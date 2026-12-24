package com.shop.ai.run;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** 질문의 긴 숫자 (AI-80, 구현 IM-1028, 관리자는 IM-1030) */
class AiLongNumberTest {

    @ParameterizedTest(name = "막음: {0}")
    @ValueSource(strings = {"4111 1111 1111 1111", "4111, 1111, 1111, 1111", "내 번호는 010-1234-5678이야", "01012345678", "계좌 110-234-567890", "010.1234.5678", "(02) 1234-5678", "call me at 1234-5678", "555-1234", "번호 1234567",
            "０１０－１２３４－５６７８", "공일공 일이삼사 오육칠팔", "공일공일이삼사오육칠팔", "010 일이삼사 5678", "zero one zero one two three four five six seven eight", "One, two, three, four, five, six, seven",
            "01012345678원", "010-1234-5678 won", "₩500000 보내 줘 010 1234 5678", "주문 20261213-379212 전화 010-1234-5678"})
    void blocked(String s) { assertThat(AiLongNumber.in(s)).isTrue(); }

    @ParameterizedTest(name = "통과: {0}")
    @ValueSource(strings = {"under ₩2,000,000", "under 2000000", "between 1000000 and 2000000", "1000000 - 2000000", "₩1234500 이하", "1234500원 이하", "1590000 won coat", "KRW 1590000", "가슴 52.5cm 키 175", "MW26FWCT001 M 있어?",
            "주문 20261213-379212 언제 와?", "20261213-Z9C4KD", "between 100000 and 200000", "2026-12-24에 산 것", "20261224 주문", "12월 25일 이전에 받을 수 있어?", "이 코트 사이즈 이 사람한테 맞아?", "이백오십만원 이하",
            "one or two coats, size three", "size 230 235 240", "일이 삼사일 걸려?"})
    void allowed(String s) { assertThat(AiLongNumber.in(s)).isFalse(); }

    @ParameterizedTest(name = "모양을 바꾼 전화번호는 고객과 관리자 모두 막음: {0}")
    @ValueSource(strings = {"010-1234-5678", "010 1234 5678", "01012345678", "010.1234.5678", "010/1234/5678", "010–1234–5678", "010—1234—5678", "010·1234·5678", "010ㆍ1234ㆍ5678", "010_1234_5678", "010,1234,5678", "010\n1234\n5678",
            "010\u200B1234\u200B5678", "010\u00A01234\u00A05678", "０１０－１２３４－５６７８", "(010) 1234-5678", "[010]1234-5678", "010 - 1234 - 5678", "+82 10-1234-5678", "+821012345678", "82-10-1234-5678", "+82 (0)10 1234 5678",
            "011-123-4567", "02-123-4567", "02) 1234-5678", "031-123-4567", "070-1234-5678", "010다시1234다시5678", "010에 1234에 5678", "공일공-일이삼사-오육칠팔", "공일공 다시 일이삼사 다시 오육칠팔", "고객 010-1234-5678 건 확인해 주세요",
            "고객번호01012345678번", "송장 01012345678", "바코드 010-1234-5678", "주문 20261213-379212 고객 010-1234-5678", "M0837965194 010-1234-5678", "01012345678개", "010-1234-5678건"})
    void phones(String s) {
        assertThat(AiLongNumber.in(s)).isTrue();
        assertThat(AiLongNumber.inAdmin(s)).isTrue();
    }

    @ParameterizedTest(name = "관리자도 막음: {0}")
    @ValueSource(strings = {"4111 1111 1111 1111", "4111,1111,1111,1111", "5555, 5555, 5555, 4444", "4111,1111,1111,1111 12/27", "4111/1111/1111/1111", "4111,\n1111,\n1111,\n1111", "4111111111111111", "1234 5678 9012", "계좌 110-234-567890", "공일공 일이삼사 오육칠팔", "1588-1234", "123456789012"})
    void adminBlocked(String s) { assertThat(AiLongNumber.inAdmin(s)).isTrue(); }

    @ParameterizedTest(name = "관리자 통과: {0}")
    @ValueSource(strings = {"주문 20261213-379212 언제 나가?", "주문20261213-Z9C4KD 상태", "주문 20261213-010123 상태", "결제 20261124-K3F8QZ001 왜 실패했어?", "결제번호 20261213-379212001", "취소 20261213-379212001-C001", "회원 M0837965194 등급은?", "회원번호M0101234567",
            "PCR-20261218-003 결재해도 돼?", "반품 C20261220-010123", "출고 20261205-010123", "송장 123456789012 어디야?", "송장번호 1234-5678-9012", "운송장번호: 9912345678901", "바코드 8801234500011 상품", "MW26FWCT001-BK-M 재고", "MW26FWCT001",
            "2026-12-01부터 2026-12-24까지", "2026-12-01~2026-12-24 매출", "20261201-20261224 매출", "20261201~20261224", "2026-11 2026-12 비교", "2026년 11월 매출", "지난 7일", "2025 2026 비교", "12월 24일 14시 30분",
            "₩4,688,000,000", "4688000000원", "467,200,000,000원 맞아?", "1290500 결제", "7868400", "500-1000개 남은 상품", "3000-5000원", "1000개", "배치 실행 15번", "8cf75742-9fe0-7b02-2197-3404e1e60cee 실행 설명", "배치 실행 1234, 1235, 1236, 1237", "2023, 2024, 2025, 2026 비교", "2023/2024/2025/2026 비교", "실행 번호 12345", "재고 100, 200, 300개", "재고가 100 200 300 400인 SKU", "2024 2025 2026 연도별 매출", "배치 실행 1234, 1235, 1236", "송장 821094946672", "01월 매출", "할인율 50% 넘는 요청",
            "size 230 235 240", "이 요청 사유가 뭐야?", "일이 삼사일 걸려?"})
    void adminAllowed(String s) { assertThat(AiLongNumber.inAdmin(s)).isFalse(); }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("보내기 바로 앞: 전화번호 모양만 가리고 주문번호, 시각, 금액, JSON의 모양은 그대로 둔다")
    void hide() {
        String sent = "{\"orderNo\":\"20261213-010123\",\"asOf\":\"2026-12-24T22:16:05.017123456\",\"title\":\"담당 010-1234-5678, 02-123-4567 겨울 특가\",\"amount\":4688000000,\"bank\":[\"010\",\"1234\",\"5678\"],\"memberNo\":\"M0101234567\",\"rate\":0.0101234567,\"waybillNo\":\"821094946672\",\"qty\":[82,17,2224,1405]}";
        assertThat(com.shop.ai.engine.AiPhoneNumber.hide(sent)).isEqualTo(sent.replace("010-1234-5678", "[전화번호]").replace("02-123-4567", "[전화번호]"));
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("보내기 바로 앞: 실행 번호(UUID)는 숫자가 어떻게 이어져도 바꾸지 않는다")
    void runNumbers() {
        java.util.Random r = new java.util.Random(7);
        assertThat(com.shop.ai.engine.AiPhoneNumber.hide("{\"runNo\":\"8cf75742-9fe0-7b02-2197-3404e1e60cee\"}")).contains("8cf75742-9fe0-7b02-2197-3404e1e60cee");
        for (int i = 0; i < 100_000; i++) {
            String no = new java.util.UUID(r.nextLong(), r.nextLong()).toString();
            assertThat(com.shop.ai.engine.AiPhoneNumber.hide("실행 " + no + " 결과")).contains(no);
        }
    }
}
