package com.shop.ai;

import com.shop.ai.model.AiImage;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.AiModelClient.Message;
import com.shop.ai.model.AiModelClient.Options;
import com.shop.ai.model.AiModelClient.Reply;
import com.shop.ai.model.AiModelClient.Request;
import com.shop.ai.model.AiModelClient.Stop;
import com.shop.ai.model.AiModelClient.ToolResult;
import com.shop.ai.model.AiModelClient.ToolSpec;
import com.shop.ai.model.AiModelException;
import com.shop.ai.model.AiModelException.Kind;
import com.shop.ai.model.AiModelSettings;
import com.shop.ai.model.AiModelSettings.Mode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 실제 모델 연결부. 이 컴퓨터 안의 가짜 서버에만 보낸다 (비용 0) */
@ExtendWith(OutputCaptureExtension.class)
class AnthropicModelClientTest {

    private static final String KEY = "sk-ant-SECRET-do-not-print";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String TOOL_REPLY = """
            {"id":"msg_1","type":"message","role":"assistant","model":"claude-haiku-5-5","stop_reason":"tool_use","stop_sequence":null,
             "content":[{"type":"thinking","thinking":"","signature":"SIGNATURE-abc"},{"type":"tool_use","id":"toolu_1","name":"stock_search","input":{"limit":3,"styleNo":"MW26FWCT101"}}],
             "usage":{"input_tokens":120,"output_tokens":45,"cache_read_input_tokens":7,"cache_creation_input_tokens":9}}""";

    private HttpServer server;
    private final List<JsonNode> bodies = new CopyOnWriteArrayList<>();
    private final List<String> keys = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile String body = TOOL_REPLY, retryAfter;
    /** 있으면 풀어 줄 때까지 답하지 않는다. 걸린 시간을 재지 않고도 "답을 기다리지 않고 끊었다"를 볼 수 있다 */
    private volatile java.util.concurrent.CountDownLatch hold;
    private AiModelClient client;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", x -> {
            bodies.add(JSON.readTree(x.getRequestBody().readAllBytes()));
            x.getRequestHeaders().forEach((k, v) -> { if (v.toString().contains(KEY)) keys.add(k.toLowerCase()); });
            var h = hold;
            if (h != null) try { h.await(); } catch (InterruptedException e) { return; }
            if (status == 0) { x.close(); return; }   // 답 없이 끊음
            if (retryAfter != null) x.getResponseHeaders().add("retry-after", retryAfter);
            x.getResponseHeaders().add("content-type", "application/json");
            byte[] b = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            x.sendResponseHeaders(status, b.length);
            x.getResponseBody().write(b);
            x.close();
        });
        server.start();
        client = new AiModelSettings(Mode.ANTHROPIC, true, KEY, "http://127.0.0.1:" + server.getAddress().getPort(), null).open();
    }

    @AfterEach
    void stop() { server.stop(0); }

    private static Request request(List<Message> messages, Options o, Map<String, Object> schema, Duration timeout) {
        return new Request("OPS", "claude-haiku-5-5", "너는 도우미다", messages, List.of(new ToolSpec("stock_search", "재고", Map.of("limit", Map.of("type", "integer")), List.of("limit"))), 500, timeout, o, schema);
    }

    @Test
    @DisplayName("사진: 다시 그린 JPEG와 글을 한 질문으로 보낸다")
    void image() throws Exception {
        java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(30, 40, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", png);
        AiImage photo = AiImage.of(java.util.Base64.getEncoder().encodeToString(png.toByteArray()));
        client.call(request(List.of(Message.user("이 옷", photo)), Options.DEFAULT, null, Duration.ofSeconds(5)));
        JsonNode c = bodies.getLast().at("/messages/0/content");
        assertThat(c.at("/0/type").asString() + " " + c.at("/0/source/media_type").asString() + " " + c.at("/1/text").asString()).isEqualTo("image image/jpeg 이 옷");
        assertThat(java.util.Base64.getDecoder().decode(c.at("/0/source/data").asString())).isEqualTo(photo.jpeg());
    }

    private Reply call() throws InterruptedException { return client.call(request(List.of(Message.user("재고")), Options.DEFAULT, null, Duration.ofSeconds(5))); }

    @Test
    @DisplayName("요청과 답의 모양: 도구 호출·토큰 4종·요청 번호를 읽고, 다음 요청에 지난 답을 생각 블록까지 그대로 돌려준다")
    void roundTrip() throws Exception {
        Reply r = call();
        assertThat(r.stop()).isEqualTo(Stop.TOOL_USE);
        assertThat(r.calls().getFirst().name()).isEqualTo("stock_search");
        assertThat(r.calls().getFirst().args()).containsEntry("limit", 3).containsEntry("styleNo", "MW26FWCT101");
        assertThat(r.usage()).isEqualTo(new AiModelClient.Usage(120, 45, 7, 9));
        assertThat(List.of(r.requestId(), r.model())).containsExactly("msg_1", "claude-haiku-5-5");
        assertThat(r.turn().tokensUpper()).isEqualTo(45);
        assertThat(keys).as("키는 인증 머리글 하나에만").containsExactly("authorization");

        body = "{\"id\":\"msg_2\",\"type\":\"message\",\"role\":\"assistant\",\"model\":\"claude-haiku-5-5\",\"stop_reason\":\"end_turn\",\"stop_sequence\":null,\"content\":[{\"type\":\"text\",\"text\":\"{}\"}],\"usage\":{\"input_tokens\":1,\"output_tokens\":1}}";
        Reply last = client.call(request(List.of(Message.user("재고"), Message.model(r), Message.tools(List.of(new ToolResult("toolu_1", false, "{\"rows\":[]}")))),
                new Options("low", true), Map.of("type", "object", "additionalProperties", false), Duration.ofSeconds(5)));
        assertThat(last.stop()).isEqualTo(Stop.END);
        JsonNode sent = bodies.getLast();
        assertThat(sent.path("messages")).hasSize(3);
        assertThat(sent.at("/messages/1/role").asString()).isEqualTo("assistant");
        assertThat(sent.at("/messages/1/content/0/signature").asString()).isEqualTo("SIGNATURE-abc");
        assertThat(sent.at("/messages/1/content/1/id").asString()).isEqualTo("toolu_1");
        assertThat(sent.at("/messages/2/content/0/tool_use_id").asString()).isEqualTo("toolu_1");
        assertThat(sent.at("/thinking/type").asString()).isEqualTo("disabled");
        assertThat(sent.at("/output_config/effort").asString()).isEqualTo("low");
        assertThat(sent.at("/output_config/format/type").asString()).isEqualTo("json_schema");
        assertThat(sent.at("/tools/0/input_schema/properties/limit/type").asString()).isEqualTo("integer");
        assertThat(sent.at("/tools/0/input_schema/additionalProperties").asBoolean()).isFalse();
        assertThat(sent.path("max_tokens").asInt()).isEqualTo(500);
        assertThat(bodies.getFirst().has("thinking")).as("정하지 않으면 보내지 않는다").isFalse();
    }

    @Test
    @DisplayName("끝난 까닭: 길이 초과·거절·형식 실패의 글과 도구 요청은 쓰지 않는다. 요금은 실제 값으로 남는다")
    void otherStops() throws Exception {
        for (var e : Map.of("max_tokens", Stop.LENGTH, "refusal", Stop.REFUSED, "schema_enforcement_failed", Stop.END, "something_new", Stop.END).entrySet()) {
            body = TOOL_REPLY.replace("\"tool_use\",\"stop_seq", "\"" + e.getKey() + "\",\"stop_seq");
            Reply r = call();
            assertThat(r.stop()).as(e.getKey()).isEqualTo(e.getValue());
            assertThat(r.calls()).as(e.getKey()).isEmpty();
            assertThat(r.text()).as(e.getKey()).isNull();
            assertThat(r.usage().output()).isEqualTo(45);
        }
    }

    private Kind fails(int s, String type, String message, String detail) {
        status = s;
        body = "{\"type\":\"error\",\"error\":{\"type\":\"" + type + "\",\"message\":\"" + message + "\"" + (detail == null ? "" : ",\"details\":{\"error_code\":\"" + detail + "\"}") + "},\"request_id\":\"req_1\"}";
        int before = bodies.size();
        Kind k = catchThrowableOfType(AiModelException.class, this::call).kind();
        assertThat(bodies).as("SDK가 다시 부르지 않는다: " + s).hasSize(before + 1);
        return k;
    }

    @Test
    @DisplayName("오류 분류: Console 지출 한도는 400으로 와도 지출 한도다. 어떤 오류도 SDK가 다시 부르지 않는다")
    void errors() {
        assertThat(fails(400, "invalid_request_error", "You have reached your specified API usage limits. You will regain access on 2027-01-01.", null)).isEqualTo(Kind.SPEND_LIMIT);
        assertThat(fails(400, "invalid_request_error", "You have reached your specified workspace API usage limits.", null)).isEqualTo(Kind.SPEND_LIMIT);
        assertThat(fails(400, "invalid_request_error", "Your credit balance is too low to access the API.", null)).isEqualTo(Kind.SPEND_LIMIT);
        assertThat(fails(400, "invalid_request_error", "max_tokens: too large", null)).isEqualTo(Kind.BAD_REQUEST);
        assertThat(fails(429, "rate_limit_error", "limit", "enforced_spend_limit_reached")).isEqualTo(Kind.SPEND_LIMIT);
        assertThat(fails(429, "rate_limit_error", "limit", "ramp_limit_exceeded")).isEqualTo(Kind.RATE_LIMIT);
        assertThat(fails(401, "authentication_error", "invalid x-api-key", null)).isEqualTo(Kind.BAD_REQUEST);
        assertThat(fails(402, "billing_error", "x", null)).isEqualTo(Kind.SPEND_LIMIT);
        assertThat(fails(500, "api_error", "x", null)).isEqualTo(Kind.SERVER_ERROR);
        assertThat(fails(529, "overloaded_error", "x", null)).isEqualTo(Kind.OVERLOADED);
        retryAfter = "7";
        status = 429;
        AiModelException e = catchThrowableOfType(AiModelException.class, this::call);
        assertThat(e.retryAfter()).isEqualTo(Duration.ofSeconds(7));
        assertThat(e.vendorCode()).startsWith("429");
    }

    @Test
    @DisplayName("시간 초과는 정한 시간에 끊기고, 답 없이 끊긴 연결은 연결 끊김이다. 앱을 끌 때 끊으면 바로 돌아온다")
    void timeoutAndDisconnect() throws Exception {
        var release = new java.util.concurrent.CountDownLatch(1);
        hold = release;
        try {
            int before = bodies.size();
            long t = System.nanoTime();
            Kind kind = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(30), () -> catchThrowableOfType(AiModelException.class,
                    () -> client.call(request(List.of(Message.user("x")), Options.DEFAULT, null, Duration.ofMillis(300)))).kind());
            assertThat(kind).as("서버는 아직 답하지 않았다").isEqualTo(Kind.TIMEOUT);
            assertThat(Duration.ofNanos(System.nanoTime() - t)).as("정한 시간보다 먼저 끊지 않는다").isGreaterThanOrEqualTo(Duration.ofMillis(300));
            assertThat(bodies.size() - before).as("시간 초과는 스스로 다시 부르지 않는다").isLessThanOrEqualTo(1);

            var seen = new java.util.concurrent.atomic.AtomicReference<Throwable>();
            int sent = bodies.size();
            Thread run = Thread.ofVirtual().start(() -> { try { client.call(request(List.of(Message.user("재고")), Options.DEFAULT, null, Duration.ofSeconds(60))); } catch (Throwable e) { seen.set(e); } });
            for (int i = 0; i < 3_000 && bodies.size() == sent; i++) Thread.sleep(10);   // 요청이 서버에 닿은 뒤에 끊는다
            assertThat(bodies).hasSizeGreaterThan(sent);
            run.interrupt();
            run.join(30_000);
            assertThat(run.isAlive()).as("서버가 답하지 않아도 돌아온다").isFalse();
            assertThat(seen.get()).isInstanceOf(InterruptedException.class);
        } finally {
            release.countDown();
            hold = null;
        }
        status = 0;
        assertThat(catchThrowableOfType(AiModelException.class, this::call).kind()).isEqualTo(Kind.CONNECTION);
    }

    @Test
    @DisplayName("키와 업체 오류 글은 예외·로그·toString 어디에도 나오지 않는다")
    void keyIsNeverPrinted(CapturedOutput out) {
        status = 401;
        body = "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"bad key " + KEY + " 김주문\"}}";
        AiModelException e = catchThrowableOfType(AiModelException.class, this::call);
        StringWriter w = new StringWriter();
        e.printStackTrace(new PrintWriter(w));
        AiModelSettings s = new AiModelSettings(Mode.ANTHROPIC, true, KEY, "http://x", null);
        System.out.println(client + " " + s);
        assertThat(w + out.getAll()).doesNotContain(KEY, "김주문").contains("apiKey=있음");
    }

    @Test
    @DisplayName("유료 잠금: 아무것도 정하지 않으면 모델이 없고, 실제 모델은 스위치와 키가 모두 있어야 만들어진다. 표준 이름의 키를 집지 않는다")
    void paidLock() {
        assertThat(new AiModelSettings(null, false, null, null, null).open()).isNull();
        assertThat(new AiModelSettings(Mode.OFF, true, KEY, "http://x", null).open()).isNull();
        assertThatThrownBy(() -> new AiModelSettings(Mode.ANTHROPIC, false, KEY, "http://x", null).open()).hasMessageContaining("꺼져").hasMessageNotContaining(KEY);
        assertThatThrownBy(() -> new AiModelSettings(Mode.ANTHROPIC, true, " ", "http://x", null).open()).hasMessageContaining("SHOP_AI_ANTHROPIC_API_KEY");
        assertThat(bodies).isEmpty();
    }
}
