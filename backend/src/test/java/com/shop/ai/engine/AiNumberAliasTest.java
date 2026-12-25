package com.shop.ai.engine;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** 번호의 임시 이름 (대기-20). 되돌림이 틀려 다른 주문을 가리키지 않는지 */
class AiNumberAliasTest {

    private static final Pattern NAME = Pattern.compile("REF-[A-Z0-9]{4}");
    private final AiNumberAlias alias = new AiNumberAlias(new Random(7));

    private static List<String> names(String s) {
        List<String> out = new ArrayList<>();
        Matcher m = NAME.matcher(s);
        while (m.find()) out.add(m.group());
        return out;
    }

    @Test
    @DisplayName("고객과 이어지는 번호는 모두 바뀌고, 되돌리면 처음 글과 한 글자도 다르지 않다")
    void hidesEveryNumber() {
        for (String no : List.of("20261213-3792MA", "20261213-010123", "20261124-K3F8QZ001", "20261124-K3F8QZ001-C002", "C20261224-AB12CD", "Q20261224-AB12CD", "M0837965194", "20261213-3792ma", "20261213\u20133792MA", "20261213 3792MA")) {
            AiNumberAlias alias = new AiNumberAlias(new Random(7));   // 앞에서 본 번호와 섞이지 않게
            String said = "주문" + no + "은 어디 있어? {\"orderNo\":\"" + no + "\"}", sent = alias.hide(said);
            assertThat(sent).as(no).doesNotContain(no);
            assertThat(names(sent)).as("같은 번호는 같은 이름").hasSize(2).allMatch(names(sent).getFirst()::equals);
            assertThat(alias.restore(sent)).isEqualTo(said);
        }
        assertThat(alias.hide("송장번호: 1234-5678-901234, 송장 123456789012 상태는?")).doesNotContain("5678");
    }

    @Test
    @DisplayName("고객과 이어지지 않는 값은 그대로다: 품번, 요청 번호, 날짜, 금액, 실행 번호")
    void leavesOthers() {
        String s = "MW26FWKN101 S250 PCR-20261218-003 2026-12-24T10:00 20261224 100000원 20261201-20261224 ₩1,690,000 3f2504e0-4f89-41d3-9a0c-0305e82c3301 M27";
        assertThat(alias.hide(s)).isEqualTo(s);
        assertThat(alias.restore(s)).isEqualTo(s);
    }

    @Test
    @DisplayName("주문 300건에서 이름의 한 글자가 바뀌어도 다른 주문이 되지 않는다. 모르는 이름은 되돌리지 않는다")
    void neverAnotherOrder() {
        List<String> orders = new ArrayList<>();
        for (int i = 0; i < 300; i++) orders.add("20261213-A%05d".formatted(i));
        List<String> given = orders.stream().map(alias::hide).toList();
        assertThat(given).doesNotHaveDuplicates();
        String all = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        for (int i = 0; i < 300; i++) {
            String a = given.get(i);
            assertThat(alias.restore(a)).isEqualTo(orders.get(i));
            assertThat(alias.restore(a.toLowerCase(Locale.ROOT) + "의 기한")).isEqualTo(orders.get(i) + "의 기한");
            for (int p = 4; p < 8; p++) for (char c : all.toCharArray()) {
                String wrong = a.substring(0, p) + c + a.substring(p + 1);
                if (!wrong.equals(a)) assertThat(alias.restore(wrong)).isEqualTo(wrong);
            }
            assertThat(alias.restore(a + "9")).as("글자가 더 붙음").isEqualTo(a + "9");
            assertThat(alias.restore(a.substring(0, 7))).as("글자가 빠짐").isEqualTo(a.substring(0, 7));
        }
    }

    @Test
    @DisplayName("보통 말과 섞이지 않는다: \"주문 1건\"이나 줄 번호는 주문번호로 바뀌지 않는다")
    void plainWords() {
        alias.hide("20261213-3792MA 20261213-3792MB");
        for (String s : List.of("주문 1건, 결제 2건", "REF 1", "ref", "r1의 0번 줄", "REFUND-1")) assertThat(alias.restore(s)).isEqualTo(s);
    }

    @Test
    @DisplayName("다른 실행의 이름은 이 실행에서 뜻이 없다. 도구 인자는 글로 된 값만 되돌린다")
    void perRun() {
        String other = new AiNumberAlias(new Random(8)).hide("20261213-3792MA");
        assertThat(alias.restore(other)).isEqualTo(other);
        String mine = alias.hide("20261213-3792MA");
        assertThat(alias.restore(Map.<String, Object>of("orderNo", mine, "limit", 3))).isEqualTo(Map.of("orderNo", "20261213-3792MA", "limit", 3));
    }

    @Test
    @DisplayName("같은 주문을 소문자, 빈칸, 긴 줄표로 적어도 이름은 하나이고, 되돌리면 자료의 번호다")
    void oneNamePerOrder() {
        String sent = alias.hide("20261213-3792ma 상태, 20261213 3792MA, 20261213\u20133792MA {\"orderNo\":\"20261213-3792MA\"}");
        assertThat(names(sent)).hasSize(4).allMatch(names(sent).getFirst()::equals);
        assertThat(alias.restore(names(sent).getFirst())).isEqualTo("20261213-3792MA");
    }

    @Test
    @DisplayName("도구 인자는 모두 값 하나다. 목록이나 묶음을 받는 종류를 더하면 되돌리는 곳도 고쳐야 한다")
    void argumentsAreSingleValues() {
        assertThat(com.shop.ai.tool.AiTool.Type.values()).extracting(Enum::name).containsExactlyInAnyOrder("CODE", "NO", "INT", "DATE", "DECIMAL", "TEXT");
    }

    @Test
    @DisplayName("한 번 송장번호로 알아본 값은 앞에 '송장'이라는 말이 없거나 줄표가 달라도 같은 이름으로 바꾼다. 처음 보는 긴 숫자는 그대로 둔다")
    void bareInvoice() {
        String sent = alias.hide("[맡은 부분] 561234567890 확인\n[질문] 송장번호 5612-3456-7890 어디쯤이야? 매출 561234567891원");
        assertThat(names(sent)).hasSize(2).allMatch(names(sent).getFirst()::equals);
        assertThat(sent).doesNotContain("7890 ", "561234567890").contains("561234567891원");
        assertThat(alias.hide("561234567890은 도착")).isEqualTo(names(sent).getFirst() + "은 도착");
        assertThat(alias.restore(names(sent).getFirst()).replace("-", "")).isEqualTo("561234567890");
        assertThat(new AiNumberAlias().hide("합계 561234567890")).isEqualTo("합계 561234567890");
    }

    @Test
    @DisplayName("치수: 몸 치수는 모델에 보내지 않고, 되돌리면 처음 값이다. 날짜, 금액, 품번, 사이즈 이름은 그대로 (AI-114)")
    void hidesMeasures() {
        for (String said : List.of("가슴둘레 96cm예요", "My chest is 96 cm around", "허리는 81.5예요", "38 inch chest", "I'm 172cm, 68kg", "I'm 5'9\" tall", "5 ft 11, 34 waist")) {
            String sent = alias.hideMeasures(said);
            assertThat(sent.replaceAll("REF-[A-Z0-9]{4}", "")).as(said).doesNotContainPattern("[0-9]{2}|[4-7] ?'");
            assertThat(alias.restore(sent).replace(" ", "")).isEqualTo(said.replace(" ", ""));
        }
        String same = "[지금 2026-12-25 11:50 KST, 화면 PRODUCT_DETAIL MW26FWKN114] Is size 30 in stock? ₩199,000, 12월 25일, S250, REF-A2CD";
        assertThat(alias.hideMeasures(same)).isEqualTo(same);
    }
}
