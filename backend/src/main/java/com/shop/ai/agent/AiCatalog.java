package com.shop.ai.agent;

import com.shop.admin.home.AdminHomeService;
import com.shop.admin.query.AdminPaymentQueryService;
import com.shop.admin.query.AdminQueryService;
import com.shop.admin.query.AdminStockQueryService;
import com.shop.ai.answer.AiScreen;
import com.shop.ai.engine.AiRunAllowance.Caps;
import com.shop.ai.engine.AiRunAllowance.Prices;
import com.shop.ai.engine.AiRunExecutor.Lane;
import com.shop.ai.engine.AiRunLoop;
import com.shop.ai.model.AiModelClient.Options;
import com.shop.ai.tool.AiTool;
import com.shop.batch.admin.BatchAdminService;
import com.shop.inventory.service.StockExceptionService;
import com.shop.order.service.SupplyDeadlineService;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 에이전트 등록 목록: 어느 에이전트가 어느 도구를 쓰고 누가 시작할 수 있는가. 지시문과 이름표는 resources/ai, 토큰 상한은 구현 명세의 [초안]이고, 고치면 새 설정 버전이 된다 */
@Component
public class AiCatalog {

    /** 답의 형식은 엔진의 약속이라 지시문 뒤에 붙인다 */
    private static final String FORMAT = """

            마지막 답의 JSON: text는 짧은 답. tables의 ref는 도구 결과의 ref, columns는 그 결과의 칸 이름, rows는 줄 번호 i. links는 화면 코드(%s). 쓸 것이 없는 칸은 빈 배열로 둔다.
            """.formatted(String.join(", ", Arrays.stream(AiScreen.values()).map(Enum::name).toList()));

    /** 도구가 도는 동안 화면에 보일 문구 */
    private static final Map<String, String> STEPS = Map.ofEntries(Map.entry("today_todo", "오늘 할 일을 조회하는 중"), Map.entry("supply_deadlines", "공급 기한을 조회하는 중"),
            Map.entry("shipment_stalls", "출고 지연을 조회하는 중"), Map.entry("hold_reasons", "주문 보류를 조회하는 중"), Map.entry("payment_exceptions", "결제 예외를 조회하는 중"),
            Map.entry("stock_search", "재고를 조회하는 중"), Map.entry("batch_run", "실행 결과를 조회하는 중"), Map.entry("batch_runs", "실행 이력을 조회하는 중"),
            Map.entry("stock_exceptions", "재고 예외를 조회하는 중"), Map.entry("recon_runs", "재고 대사를 조회하는 중"));

    /** Claude Haiku 5.5, 100만 토큰당 USD. 입력이 10만 토큰을 넘으면 더 비싸므로 요청 입력을 그 아래로 막는다 (공식 문서 2026-12-24 확인) */
    private static final String MODEL = "claude-haiku-5-5";
    private static final Prices PRICES = new Prices(new BigDecimal("0.10"), new BigDecimal("0.50"), new BigDecimal("0.01"), new BigDecimal("0.125"));
    private static final LocalDate PRICE_VERIFIED = LocalDate.of(2026, 12, 24);

    private static final Map<String, String> LABELS = new LinkedHashMap<>(), UNITS = new LinkedHashMap<>();
    static {
        AgentTexts.labels().forEach((k, v) -> {
            LABELS.put(k, v.name());
            if (v.unit() != null) UNITS.put(k, v.unit());
        });
    }

    private final OperationsTools operations;
    private final BatchTools batches;

    public AiCatalog(AdminHomeService home, SupplyDeadlineService supply, AdminQueryService queries, AdminPaymentQueryService payments, AdminStockQueryService stocks,
                     BatchAdminService batches, StockExceptionService exceptions, Clock clock) {
        this.operations = new OperationsTools(home, supply, queries, payments, stocks);
        this.batches = new BatchTools(batches, exceptions, guides(), clock);
    }

    public static String step(String progress) { return STEPS.getOrDefault(progress, "답을 만드는 중"); }

    /** @param vendor ANTHROPIC 또는 FAKE */
    public Map<String, AiDefinition> definitions(String vendor) {
        Map<String, AiDefinition> m = new LinkedHashMap<>();
        for (AiDefinition d : List.of(
                admin("OPERATIONS_ASSISTANT", "운영 도우미", List.of("오늘 급한 일부터 알려 주세요.", "공급 기한이 지난 주문이 있나요?", "품절된 재고를 보여 주세요."), operations.all(), 60_000, 6_000, vendor),
                admin("DAILY_CHECK_EXPLAINER", "매일 검증 해설", List.of("이 실행 결과를 설명해 주세요.", "어젯밤 실패한 작업이 있나요?"), batches.all(), 48_000, 6_000, vendor)))
            m.put(d.code(), d);
        return m;
    }

    private static AiDefinition admin(String code, String name, List<String> examples, List<AiTool> tools, long input, long output, String vendor) {
        Caps full = new Caps(8, 12, input, output, input, 3_000, BigDecimal.ZERO, PRICES);
        Caps caps = new Caps(8, 12, input, output, input, 3_000, full.fullCost(), PRICES);   // 비용 상한 = 토큰을 끝까지 쓸 때의 금액
        return new AiDefinition(code, name, examples, true, Lane.REALTIME, "ADMIN", AgentTexts.system(code) + FORMAT, tools, readMenus(tools), LABELS, UNITS, Map.of(), caps, 0,
                vendor, MODEL, Options.DEFAULT, RESULT, AiRunLoop.Timing.initial(), PRICE_VERIFIED);
    }

    /** 조회만 하는 도우미는 도구의 메뉴를 하나라도 볼 수 있으면 시작할 수 있다 */
    private static List<String> readMenus(List<AiTool> tools) { return tools.stream().filter(t -> t.menu() != null).map(t -> t.menu() + ":READ").distinct().sorted().toList(); }

    private static Map<String, Object> object(Map<String, Object> properties) {
        return Map.of("type", "object", "properties", properties, "required", properties.keySet().stream().sorted().toList(), "additionalProperties", false);
    }

    private static Map<String, Object> array(Map<String, Object> items) { return Map.of("type", "array", "items", items); }

    private static final Map<String, Object> TEXT = Map.of("type", "string");

    /** 마지막 답의 모양 (구현 명세 2장) */
    private static final Map<String, Object> RESULT = object(Map.of("text", TEXT,
            "tables", array(object(Map.of("ref", TEXT, "title", TEXT, "columns", array(TEXT), "rows", array(Map.of("type", "integer"))))),
            "links", array(TEXT), "checkPoints", array(TEXT), "drafts", array(object(Map.of("field", TEXT, "value", TEXT))),
            "products", array(object(Map.of("styleNo", TEXT, "why", TEXT))), "sources", array(TEXT)));

    /** 매일 검증 규칙과 재고 예외 유형의 뜻. 원본은 docs/AI설계_규칙설명표_2026-12-24.tsv (7번) */
    static Map<String, BatchTools.Guide> guides() {
        try (InputStream in = AiCatalog.class.getResourceAsStream("/ai/rule_guide.tsv")) {
            Map<String, BatchTools.Guide> m = new LinkedHashMap<>();
            new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().skip(1).filter(l -> !l.isBlank()).map(l -> l.split("\t", -1)).forEach(c ->
                    m.putIfAbsent(c[1], new BatchTools.Guide(c[2], c[3].equals("-") ? null : c[3])));
            return m;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
