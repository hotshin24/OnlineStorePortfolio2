package com.shop.ai.model.anthropic;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.core.RequestOptions;
import com.anthropic.errors.AnthropicInvalidDataException;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.BadRequestException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Base64ImageSource;
import com.anthropic.models.messages.ImageBlockParam;
import com.anthropic.models.messages.TextBlockParam;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.ThinkingConfigDisabled;
import com.anthropic.models.messages.Tool;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.shop.ai.model.AiModelClient;
import com.shop.ai.model.AiModelException;
import com.shop.ai.model.AiModelException.Kind;

import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Claude 호출 (공식 Java SDK). SDK의 자동 재시도는 끈다: 재시도는 실행 쪽 한 곳에서만 하고 비용에 센다 (AI-85 B).
 * 오류는 종류와 업체 오류 이름만 옮긴다. 업체의 오류 글과 원래 예외는 요청 내용이나 키가 들어 있을 수 있어 붙이지 않는다.
 */
public class AnthropicModelClient implements AiModelClient {

    /** 업체 Console에서 우리가 건 지출 한도는 429가 아니라 400으로 온다. 글로만 가릴 수 있다 (공식 문서, 2026-12-24 확인) */
    private static final List<String> SPEND_MESSAGES = List.of("You have reached your specified", "credit balance is too low");

    private final AnthropicClient client;

    AnthropicModelClient(AnthropicClient client) { this.client = client; }

    /** 키는 반드시 넘겨받은 것만 쓴다. 환경에 있는 다른 로그인이나 표준 이름의 키를 집지 않게 fromEnv를 쓰지 않는다 */
    public static AnthropicModelClient create(String apiKey, String baseUrl) {
        if (apiKey == null || apiKey.isBlank()) throw new IllegalStateException("AI 모델 키가 없습니다 (SHOP_AI_ANTHROPIC_API_KEY)");
        return new AnthropicModelClient(AnthropicOkHttpClient.builder().apiKey(apiKey).baseUrl(baseUrl).maxRetries(0).build());
    }

    @Override
    public Reply call(Request r) throws InterruptedException {
        MessageCreateParams params = params(r);
        com.anthropic.models.messages.Message m;
        try {
            m = client.messages().create(params, RequestOptions.builder().timeout(r.timeout()).build());
        } catch (RuntimeException e) {
            if (Thread.interrupted()) throw new InterruptedException();
            throw translate(e);
        }
        return reply(m);
    }

    private static MessageCreateParams params(Request r) {
        MessageCreateParams.Builder b = MessageCreateParams.builder().model(r.model()).maxTokens(r.maxOutputTokens()).system(r.system());
        for (Message m : r.messages()) switch (m.role()) {
            case USER -> {
                if (m.image() == null) b.addUserMessage(m.text());
                else b.addMessage(MessageParam.ofUserOfContentBlockParams(List.of(
                        ContentBlockParam.ofImage(ImageBlockParam.builder().source(Base64ImageSource.builder().mediaType(Base64ImageSource.MediaType.IMAGE_JPEG)
                                .data(Base64.getEncoder().encodeToString(m.image().jpeg())).build()).build()),
                        ContentBlockParam.ofText(TextBlockParam.builder().text(m.text()).build()))));
            }
            case MODEL -> b.addMessage((com.anthropic.models.messages.Message) m.turn().vendorValue());
            case TOOL -> b.addMessage(MessageParam.ofUserOfContentBlockParams(m.results().stream().map(x -> ContentBlockParam.ofToolResult(
                    ToolResultBlockParam.builder().toolUseId(x.callId()).content(x.json()).isError(x.error()).build())).toList()));
        }
        for (ToolSpec t : r.tools()) {
            Tool.InputSchema.Properties.Builder p = Tool.InputSchema.Properties.builder();
            t.params().forEach((k, v) -> p.putAdditionalProperty(k, JsonValue.from(v)));
            b.addTool(Tool.builder().name(t.name()).description(t.description()).inputSchema(Tool.InputSchema.builder().properties(p.build()).required(t.required())
                    .putAdditionalProperty("additionalProperties", JsonValue.from(false)).build()).build());
        }
        if (r.options().thinkingOff()) b.thinking(ThinkingConfigDisabled.builder().build());
        if (r.options().effort() != null || r.resultSchema() != null) {
            OutputConfig.Builder o = OutputConfig.builder();
            if (r.options().effort() != null) o.effort(OutputConfig.Effort.of(r.options().effort()));
            if (r.resultSchema() != null) {
                JsonOutputFormat.Schema.Builder s = JsonOutputFormat.Schema.builder();
                r.resultSchema().forEach((k, v) -> s.putAdditionalProperty(k, JsonValue.from(v)));
                o.format(JsonOutputFormat.builder().schema(s.build()).build());
            }
            b.outputConfig(o.build());
        }
        return b.build();
    }

    @SuppressWarnings("unchecked")
    private static Reply reply(com.anthropic.models.messages.Message m) {
        List<ToolCall> calls = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        long bytes = 0;
        for (ContentBlock c : m.content()) {
            c.toolUse().ifPresent(t -> calls.add(new ToolCall(t.id(), t.name(), (Map<String, Object>) t._input().convert(Map.class))));
            c.text().ifPresent(t -> text.append(t.text()));
            bytes += c.thinking().map(t -> t.signature().length() + t.thinking().length()).orElse(0);
        }
        var u = m.usage();
        Usage usage = new Usage(u.inputTokens(), u.outputTokens(), u.cacheReadInputTokens().orElse(0L), u.cacheCreationInputTokens().orElse(0L));
        StopReason s = m.stopReason().orElse(null);
        Turn turn = new Turn(m, Math.max(bytes, u.outputTokens()));
        // 도구는 tool_use로 끝난 답만 부른다. 다른 까닭으로 끝난 답의 도구 요청은 끊긴 것일 수 있다
        if (StopReason.TOOL_USE.equals(s)) return new Reply(null, calls, Stop.TOOL_USE, usage, m.id(), m.model().toString(), turn);
        if (StopReason.END_TURN.equals(s)) return new Reply(text.toString(), List.of(), Stop.END, usage, m.id(), m.model().toString(), turn);
        if (StopReason.REFUSAL.equals(s)) return new Reply(null, List.of(), Stop.REFUSED, usage, m.id(), m.model().toString(), turn);
        String why = s == null ? "" : s.toString();
        if (why.equals("max_tokens") || why.equals("model_context_window_exceeded")) return new Reply(null, List.of(), Stop.LENGTH, usage, m.id(), m.model().toString(), turn);
        // 형식에 맞는 답을 만들지 못함(schema_enforcement_failed)과 모르는 까닭: 요금은 나갔고 답은 쓰지 않는다. 빈 답이라 형식 오류로 끝난다
        return new Reply(null, List.of(), Stop.END, usage, m.id(), m.model().toString(), turn);
    }

    static AiModelException translate(RuntimeException e) {
        if (e instanceof AnthropicIoException) {
            for (Throwable t = e; t != null; t = t.getCause()) if (t instanceof InterruptedIOException) return new AiModelException(Kind.TIMEOUT);
            return new AiModelException(Kind.CONNECTION);
        }
        if (e instanceof AnthropicInvalidDataException) return new AiModelException(Kind.BAD_REPLY);
        if (!(e instanceof AnthropicServiceException s)) return new AiModelException(Kind.CONNECTION);
        String code = s.statusCode() + s.type().map(t -> " " + t).orElse("");
        String body = s.getMessage() == null ? "" : s.getMessage();
        if (e.getClass().getSimpleName().equals("EnforcedSpendLimitReachedException") || s.statusCode() == 402) return new AiModelException(Kind.SPEND_LIMIT, null, code);
        if (e instanceof BadRequestException) return new AiModelException(SPEND_MESSAGES.stream().anyMatch(body::contains) ? Kind.SPEND_LIMIT : Kind.BAD_REQUEST, null, code);
        if (e instanceof RateLimitException) {
            if (body.contains("enforced_spend_limit_reached")) return new AiModelException(Kind.SPEND_LIMIT, null, code);
            return new AiModelException(Kind.RATE_LIMIT, retryAfter(s), code);
        }
        if (s.statusCode() == 529) return new AiModelException(Kind.OVERLOADED, retryAfter(s), code);
        return new AiModelException(s.statusCode() >= 500 ? Kind.SERVER_ERROR : Kind.BAD_REQUEST, null, code);
    }

    private static Duration retryAfter(AnthropicServiceException e) {
        try {
            return e.headers().values("retry-after").stream().findFirst().map(v -> Duration.ofMillis((long) (Double.parseDouble(v) * 1000))).orElse(null);
        } catch (NumberFormatException x) {
            return null;
        }
    }
}
