package com.shop.ai.agent;

import com.shop.ai.answer.AiAnswerReader.DraftField;
import com.shop.ai.engine.AiRunAllowance.Caps;
import com.shop.ai.engine.AiRunExecutor.Lane;
import com.shop.ai.engine.AiRunLoop;
import com.shop.ai.model.AiModelClient.Options;
import com.shop.ai.tool.AiTool;
import com.shop.common.crypto.Hasher;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 에이전트 하나의 정의. 원본은 코드이고, 앱이 뜰 때 내용이 달라졌으면 새 설정 버전으로 등록한다 (AI-82 A).
 * 접수는 사용 중 버전의 내용 해시가 이 정의와 같을 때만 받으므로, 실행 중에는 이 정의가 곧 그 버전의 설정이다.
 *
 * @param topics 정해 둔 물음: 단추 이름 → 모델에 보내는 문장. 비어 있으면 글을 받는 도우미다
 * @param startPermissions 이 가운데 하나라도 있으면 시작할 수 있다 ("메뉴:동작"). 도구를 부를 때는 도구마다 따로 확인한다
 */
public record AiDefinition(String code, String name, List<String> examples, boolean forAdmin, Lane lane, String budgetType, String instruction,
                           List<AiTool> tools, List<String> startPermissions, Map<String, String> labels, Map<String, String> units, Map<String, DraftField> drafts, Caps caps, int childLimit,
                           String vendor, String model, Options options, Map<String, Object> resultSchema, AiRunLoop.Timing timing, LocalDate priceVerified, Map<String, String> topics) {

    public AiDefinition(String code, String name, List<String> examples, boolean forAdmin, Lane lane, String budgetType, String instruction,
                        List<AiTool> tools, List<String> startPermissions, Map<String, String> labels, Map<String, String> units, Map<String, DraftField> drafts, Caps caps, int childLimit,
                        String vendor, String model, Options options, Map<String, Object> resultSchema, AiRunLoop.Timing timing, LocalDate priceVerified) {
        this(code, name, examples, forAdmin, lane, budgetType, instruction, tools, startPermissions, labels, units, drafts, caps, childLimit, vendor, model, options, resultSchema, timing, priceVerified, Map.of());
    }

    /** 이 도우미는 사람의 글을 받지 않고 정해 둔 물음 가운데 하나만 받는다. 모델에는 품번과 그 물음만 간다 */
    public AiDefinition asking(Map<String, String> topics) {
        return new AiDefinition(code, name, List.of(), forAdmin, lane, budgetType, instruction, tools, startPermissions, labels, units, drafts, caps, childLimit, vendor, model, options, resultSchema, timing, priceVerified, topics);
    }

    public boolean noFreeText() { return !topics.isEmpty(); }

    private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

    /** 가상 고객 시험(#11-A): 부모는 묶음 기록만 하고, 다음 행동을 단계마다 밖에서 묻는다 */
    public boolean customers() { return code.equals("VIRTUAL_CUSTOMER"); }

    /** 질문에 사진 한 장을 붙일 수 있는 도우미 (AI-96) */
    public static final java.util.Set<String> IMAGES = java.util.Set.of("IMAGE_PRODUCT_FINDER");

    public boolean image() { return IMAGES.contains(code); }

    /** 화면 동작을 제안하고 한국어로 말하는 도우미 (#9) */
    public boolean voice() { return code.equals("VOICE_SHOPPING"); }

    /** 서버가 검사하고 자식 셋이 설명하는 점검(#16) */
    public boolean review() { return childLimit > 0 && !customers() && !meeting(); }

    /** 운영 회의실(#15): 총괄이 나누고, 정해진 도우미가 자식으로 답하고, 총괄이 모은다 */
    public boolean meeting() { return code.equals("OPERATIONS_MEETING"); }

    /** 도구의 이름, 설명, 인자 모양, 돌려줄 칸 */
    public String toolsJson() {
        return JSON.writeValueAsString(tools.stream().map(t -> Map.of("name", t.name(), "description", t.description(), "params", t.schema(), "required", t.requiredParams(),
                "fields", t.fields().stream().sorted().toList(), "maxRows", t.maxRows(), "menu", t.menu() == null ? "" : t.menu(), "scope", t.scope().name())).toList());
    }

    public String optionsJson() { return JSON.writeValueAsString(options); }

    public String resultSchemaJson() { return JSON.writeValueAsString(resultSchema); }

    /** 지시문, 모델, 도구, 결과 형식, 상한, 단가, 시간. 순서가 바뀌어도 같은 값이 나온다 */
    public byte[] contentHash() {
        List<Object> all = new java.util.ArrayList<>(List.of(instruction, vendor, model, options, toolsJson(), startPermissions, units, resultSchema, caps, childLimit,
                timing.modelTimeout().toSeconds(), timing.total().toSeconds(), timing.maxRetries()));
        if (noFreeText()) all.add(topics);
        return Hasher.sha256(JSON.writeValueAsString(all));
    }

    public AiRunLoop.Agent agent() { return new AiRunLoop.Agent(code, model, instruction, tools, timing, options, resultSchema, units); }
}
