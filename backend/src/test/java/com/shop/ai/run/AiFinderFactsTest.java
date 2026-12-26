package com.shop.ai.run;

import com.shop.ai.model.AiModelClient.ToolCall;
import com.shop.ai.model.FakeAiModelClient;
import com.shop.ai.run.AiRunService.Choice;
import com.shop.ai.run.AiRunService.Start;
import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.ProductSearchDesk;
import com.shop.ai.search.ProductSearchDesk.Request;
import com.shop.ai.search.ProductSearchDesk.Response;
import com.shop.ai.tool.AiSubject;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 서버가 쓴 상품 찾기의 문장이 자료와 같은가 (12번, 12-26, 찾기글-1 A). 조건을 섞어 찾고, 건수와 맞는 조건, 맞지 않는 조건을 카드와 DB에서 따로 확인한다. 가짜 모델, 실제 DB */
@org.springframework.boot.test.context.SpringBootTest
@org.springframework.test.context.ActiveProfiles("testdata")
@org.springframework.context.annotation.Import({com.shop.TestcontainersConfiguration.class, AiFinderFactsTest.Config.class})
class AiFinderFactsTest {

    private static final String AGENT = "PRODUCT_FINDER";

    static class MovingClock extends Clock {
        volatile Instant now = LocalDateTime.of(2026, 12, 6, 12, 0).atZone(ZoneId.of("Asia/Seoul")).toInstant();
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Seoul"); }
        @Override public Clock withZone(ZoneId z) { return this; }
        @Override public Instant instant() { return now; }
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class Config {
        @org.springframework.context.annotation.Bean @org.springframework.context.annotation.Primary MovingClock movingClock() { return new MovingClock(); }
        @org.springframework.context.annotation.Bean FakeAiModelClient model() { return new FakeAiModelClient(); }
    }

    @Autowired AiRunService runs;
    @Autowired AiVersionService versions;
    @Autowired AiEngine engine;
    @Autowired ProductSearchDesk desk;
    @Autowired FakeAiModelClient model;
    @Autowired MovingClock clock;
    @Autowired JdbcTemplate jdbc;

    private AiSubject.Member me;

    @BeforeEach
    void setUp() {
        clock.now = LocalDateTime.of(2026, 12, 6, 12, 0).atZone(clock.getZone()).toInstant();
        as(new AiSubject.Admin(1, 1), () -> { for (AiRows.Version v : versions.list(1)) if (v.agentVersionStatusCd.equals("REGISTERED")) versions.start(1, "127.0.0.1", v.aiAgentVersionId, engine.definitions()); return null; });
        me = new AiSubject.Member(1, jdbc.queryForObject("SELECT PARENT_DEVICE_SESSION_ID FROM MBR_DEVICE_SESSION WHERE MEMBER_ID=1 AND PARENT_DEVICE_SESSION_ID IS NOT NULL AND REFRESH_TOKEN_REVOKED_AT IS NULL ORDER BY 1 DESC LIMIT 1", Long.class));
    }

    @AfterEach
    void clean() {
        waitUntil(() -> engine.load().runs() == 0);
        model.clear();
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
    }

    private static <T> T as(AiSubject s, Callable<T> work) {
        try (ActorContext.Scope ignored = ActorContext.open(s.actor())) {
            return work.call();
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void waitUntil(java.util.function.BooleanSupplier ok) {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!ok.getAsBoolean()) {
            if (System.nanoTime() > end) throw new AssertionError("10초 안에 끝나지 않음");
            try { Thread.sleep(20); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
    }

    private static final java.util.regex.Pattern WON = java.util.regex.Pattern.compile("₩([0-9,]+)"), SIZE = java.util.regex.Pattern.compile("size ([A-Z0-9, ]+?) in stock"), OFF = java.util.regex.Pattern.compile("(\\d+)% off");
    private final List<String> wrong = new java.util.ArrayList<>();
    private int asked, claims, found;

    private static Map<String, Object> args(Object... kv) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) if (kv[i + 1] != null) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private final List<tools.jackson.databind.JsonNode> all = new java.util.ArrayList<>();

    /** 카드의 컬러와 사이즈에서 따로 센 수. 같은 컬러가 값과 사이즈를 함께 채워야 맞는 상품이다 */
    private int count(Map<String, Object> args, boolean size) {
        int n = 0;
        for (tools.jackson.databind.JsonNode p : all) {
            boolean hit = false;
            for (tools.jackson.databind.JsonNode c : p.path("colors")) for (tools.jackson.databind.JsonNode z : c.path("sizes")) {
                long v = z.path("salePriceAmt").asLong();
                hit |= z.path("purchasable").asBoolean() && (!size || !args.containsKey("sizes") || List.of(((String) args.get("sizes")).split(",")).contains(z.path("sizeCd").asString()))
                        && (!args.containsKey("maxPrice") || v <= (long) args.get("maxPrice")) && (!args.containsKey("priceBelow") || v < (long) args.get("priceBelow")) && (!args.containsKey("minPrice") || v >= (long) args.get("minPrice"));
            }
            if (hit) n++;
        }
        return n;
    }

    private void check(String question, Map<String, Object> args) {
        model.clear();
        model.thenTools(AGENT, new ToolCall("t1", "find_products", args)).thenText(AGENT, "{\"text\":\"x\",\"products\":[]}");
        String no = (String) as(me, () -> runs.accept(me, SalesChannel.PC, "key-ff-" + asked++, new Start(AGENT, null, question, null, null, null, null, null))).run().get("runNo");
        waitUntil(() -> runs.get(me, no).get("finishedAt") != null);
        waitUntil(() -> engine.load().runs() == 0);
        tools.jackson.databind.JsonNode a = AiRunStore.JSON.valueToTree(runs.get(me, no)).path("answer");
        String at = question + " " + args + " → " + a.path("text").asString() + " | ", text = a.path("text").asString("");
        int cards = a.path("products").size();
        if (all.isEmpty()) a.path("products").forEach(all::add);   // 첫 물음은 조건이 없다: 살 수 있는 상품 모두
        int total = args.containsKey("materials") || args.containsKey("onSale") || args.containsKey("colors") ? -1 : count(args, true);
        if (text.isBlank()) wrong.add(at + "글이 없음");
        if (cards > 0) found++;
        if (text.startsWith("We found ")) { String n = text.replaceAll("^We found ([0-9,]+) .*$", "$1").replace(",", ""); if (total >= 0 && Integer.parseInt(n) != total) wrong.add(at + "건수 " + total); }
        if (text.startsWith("Here is the one") && ((total >= 0 && total != 1) || cards != 1)) wrong.add(at + "하나라고 함 " + total + "/" + cards);
        if (text.startsWith("Nothing matches all") && cards > 0) wrong.add(at + "없다고 하고 카드 " + cards);
        if (!text.startsWith("Nothing matches all") && cards == 0) wrong.add(at + "있다고 하고 카드가 없음");
        if (total > 0 && text.startsWith("Nothing matches")) wrong.add(at + "맞는 것이 " + total + "개인데 없다고 함");
        if (total == 0 && (text.startsWith("We found") || text.startsWith("Here is the one")) && count(args, false) == 0) wrong.add(at + "맞는 것이 없는데 있다고 함");
        for (tools.jackson.databind.JsonNode p : a.path("products")) {
            String why = p.path("why").asString(""), yes = why.contains("Matches: ") ? why.replaceAll("(?s)^.*Matches: (.*?)(?:\\. Not matched: .*)?$", "$1") : "", not = why.contains("Not matched: ") ? why.substring(why.indexOf("Not matched: ") + 13) : "";
            String style = p.path("styleNo").asString();
            long low = Long.MAX_VALUE;
            java.util.Set<String> sizes = new java.util.TreeSet<>();
            java.util.Set<Integer> offs = new java.util.TreeSet<>();
            for (tools.jackson.databind.JsonNode c : p.path("colors")) {
                low = Math.min(low, c.path("salePriceAmt").asLong());
                offs.add(c.path("discountRt").asInt());
                for (tools.jackson.databind.JsonNode z : c.path("sizes")) if (z.path("purchasable").asBoolean()) sizes.add(z.path("sizeCd").asString());
            }
            for (String c : (yes.isEmpty() ? "" : yes).split(", (?=[A-Z]|up to|under|from|size|on sale|[0-9])")) if (!c.isBlank()) {
                claims++;
                boolean ok = true;
                java.util.regex.Matcher w = WON.matcher(c), s = SIZE.matcher(c), o = OFF.matcher(c);
                if (w.find()) { long v = Long.parseLong(w.group(1).replace(",", "")); ok = c.startsWith("up to") ? low <= v : c.startsWith("under") ? low < v : low >= v; }
                else if (s.find()) { for (String z : s.group(1).split(", ")) ok &= sizes.contains(z.strip()); }
                else if (o.find()) ok = offs.contains(Integer.parseInt(o.group(1)));
                else if (MATERIALS.contains(c.toUpperCase())) ok = String.valueOf(jdbc.queryForList("SELECT * FROM PRD_STYLE_CONTENT WHERE STYLE_ID=(SELECT STYLE_ID FROM PRD_STYLE WHERE STYLE_NO=?)", style)).toUpperCase().contains(c.toUpperCase());
                if (!ok) wrong.add(at + style + " 맞는다고 함: " + c + " (가격 " + low + ", 사이즈 " + sizes + ", 할인 " + offs + ")");
            }
            for (String c : not.split(", (?=[A-Z]|up to|under|from|size|on sale|[0-9])")) if (!c.isBlank()) {
                claims++;
                java.util.regex.Matcher w = WON.matcher(c);
                boolean ok = true;
                if (w.find()) { long v = Long.parseLong(w.group(1).replace(",", "")); ok = c.startsWith("up to") ? low > v : c.startsWith("under") ? low >= v : low < v; }
                else if (c.startsWith("size ")) ok = !sizes.contains(c.substring(5).strip());
                if (!ok) wrong.add(at + style + " 맞지 않는다고 함: " + c + " (가격 " + low + ", 사이즈 " + sizes + ")");
            }
            if (why.contains("null")) wrong.add(at + why);
        }
        seen.add(at + a.path("products").valueStream().map(p -> p.path("styleNo").asString() + "[" + p.path("why").asString() + "]").toList());
        for (String t : List.of("SYS_AI_TOOL_CALL", "SYS_AI_MODEL_CALL", "SYS_AI_RUN", "SYS_AI_CONVERSATION")) jdbc.update("DELETE FROM " + t);
    }

    private static final List<String> MATERIALS = List.of("WOOL", "CASHMERE", "COTTON", "POLYESTER", "LINEN", "SILK");
    private final List<String> seen = new java.util.ArrayList<>();

    /** 32번이 코드에서 본 자리 (C32-004 B②): 찾기는 PC 채널로, 다시 찾기의 카드는 요청의 채널로 읽는다 */
    @Test
    @DisplayName("모바일에서 숨긴 상품은 모바일의 답과 다시 찾기에 나오지 않고, 건수가 카드와 같다")
    void hiddenOnMobile() {
        String no = null;
        try {
            for (int round = 0; round < 2; round++) {
                model.clear();
                model.thenTools(AGENT, new ToolCall("t1", "find_products", args())).thenText(AGENT, "{\"text\":\"x\",\"products\":[]}");
                String key = "key-ch-000" + round;
                String run = (String) as(me, () -> runs.accept(me, SalesChannel.MOBILE_WEB, key, new Start(AGENT, null, "Show me clothes.", null, null, null, null, null))).run().get("runNo");
                waitUntil(() -> runs.get(me, run).get("finishedAt") != null);
                waitUntil(() -> engine.load().runs() == 0);
                tools.jackson.databind.JsonNode a = AiRunStore.JSON.valueToTree(runs.get(me, run)).path("answer");
                List<String> first = a.path("products").valueStream().map(p -> p.path("styleNo").asString()).toList();
                Response r = as(me, () -> desk.search(me, SalesChannel.MOBILE_WEB, new Request(a.path("search").path("stateToken").asString(), null, "SORT", null, null, "PRICE_ASC", null)));
                tools.jackson.databind.JsonNode again = AiRunStore.JSON.valueToTree(r);
                List<String> second = again.path("products").valueStream().map(p -> p.path("styleNo").asString()).toList();
                System.out.println("채널 " + round + " 첫 답 " + first + " \"" + a.path("text").asString() + "\" / 다시 찾기 " + second + " " + again.path("search"));
                assertThat(first).as("견줄 카드").isNotEmpty();
                if (round == 0) { no = first.getFirst(); jdbc.update("UPDATE PRD_STYLE SET MOBILE_WEB_EXPOSURE_YN='N' WHERE STYLE_NO=?", no); continue; }
                org.assertj.core.api.SoftAssertions s = new org.assertj.core.api.SoftAssertions();
                s.assertThat(first).as("첫 답").doesNotContain(no);
                s.assertThat(second).as("다시 찾기").doesNotContain(no);
                if (second.size() < ProductSearch.SHOWN) s.assertThat(again.path("search").path("totalCount").asInt()).as("다시 찾기의 건수와 카드").isEqualTo(second.size());
                s.assertAll();
            }
        } finally {
            if (no != null) jdbc.update("UPDATE PRD_STYLE SET MOBILE_WEB_EXPOSURE_YN='Y' WHERE STYLE_NO=?", no);
        }
    }

    @Test
    @DisplayName("조건을 섞은 찾기: 건수, 맞는 조건, 맞지 않는 조건이 카드와 DB의 값과 같다")
    void facts() {
        List<Long> prices = jdbc.queryForList("SELECT DISTINCT COALESCE(c.CURRENT_SALE_PRICE_AMT, s.CURRENT_SALE_PRICE_AMT) P FROM PRD_STYLE_COLOR c JOIN PRD_STYLE s ON s.STYLE_ID=c.STYLE_ID WHERE s.CURRENT_SALE_PRICE_AMT IS NOT NULL ORDER BY 1", Long.class);
        List<String[]> sizes = List.of(new String[]{null, ""}, new String[]{"M", " in size M"}, new String[]{"XXL", " in size XXL"}, new String[]{"M,L", " in size M or L"});
        List<String[]> mats = List.of(new String[]{null, ""}, new String[]{"WOOL", " made of wool"}, new String[]{"CASHMERE", " made of cashmere"});
        check("Show me clothes.", args());
        for (String[] z : sizes) for (String[] m : mats) for (int i = 0; i < prices.size(); i++) for (int k = 0; k < 4; k++) {
            long p = prices.get(i);
            String price = k == 0 ? " up to " + p + " won" : k == 1 ? " under " + p + " won" : k == 2 ? " at least " + p + " won" : "";
            if (k == 3 && i > 0) continue;
            String q = "Show me clothes" + z[1] + m[1] + price + (k == 0 ? ", the size is only if possible" : "") + ".";
            check(q, args("sizes", z[0], "materials", m[0], k == 0 ? "maxPrice" : k == 1 ? "priceBelow" : "minPrice", k == 3 ? null : p, "prefer", k == 0 && z[0] != null ? "SIZE" : null));
        }
        check("Anything on sale?", args("onSale", "Y"));
        check("Anything black, ideally on sale?", args("colors", "BLACK", "onSale", "Y", "prefer", "ON_SALE"));
        check("Something in black.", args("colors", "BLACK"));
        System.out.println(String.join("\n", seen));
        assertThat(wrong).as("물음 " + asked + ", 찾은 물음 " + found + ", 확인한 말 " + claims + "\n" + String.join("\n", seen.subList(0, 12))).isEmpty();
        assertThat(claims).as("확인한 말이 있어야 본 것이다").isGreaterThan(40);
    }
}
