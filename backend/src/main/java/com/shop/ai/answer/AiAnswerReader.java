package com.shop.ai.answer;

import com.shop.ai.answer.AiAnswer.Action;
import com.shop.ai.answer.AiAnswer.Draft;
import com.shop.ai.answer.AiAnswer.Link;
import com.shop.ai.answer.AiAnswer.Product;
import com.shop.ai.answer.AiAnswer.Source;
import com.shop.ai.answer.AiAnswer.Table;
import com.shop.ai.search.Amounts;
import com.shop.ai.search.BagPick;
import com.shop.ai.search.Materials;
import com.shop.ai.search.ProductSearch;
import com.shop.ai.search.ProductSearch.Hit;
import com.shop.ai.search.ProductSearch.Result;
import com.shop.ai.search.SearchAnswer;
import com.shop.ai.search.SearchAnswer.Button;
import com.shop.ai.search.SearchAnswer.Choices;
import com.shop.ai.search.SearchAnswer.Search;
import com.shop.ai.search.SearchState;
import com.shop.ai.tool.AiToolGate.Outcome;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import com.shop.ai.answer.AiAnswer.ImageFeatures;
import com.shop.ai.outfit.OutfitState.Item;
import com.shop.ai.outfit.OutfitTurn;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 모델의 마지막 답(JSON)을 검사해 화면에 줄 답으로 바꾼다 (구현 명세 2장).
 * 모델은 어느 자료의 몇 번째 줄인지만 고르고 값은 이번 실행의 도구 결과에서 서버가 채운다. 자료에 없는 숫자나 번호가 든 글은 뺀다.
 * 정해진 모양이 아니면 null이고, 그 실행은 형식 오류로 끝난다.
 */
public class AiAnswerReader {

    static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> KEYS = Set.of("text", "tables", "links", "checkPoints", "drafts", "products", "sources", "choices", "actions", "imageFeatures", "outfitSet");
    private static final Map<String, Set<String>> CHILD_KEYS = Map.of("tables", Set.of("ref", "title", "columns", "rows"), "drafts", Set.of("field", "value"), "products", Set.of("styleNo", "why"), "actions", Set.of("type", "styleNo"));
    /** 한 답에 할 수 있는 화면 동작 */
    private static final int MAX_ACTIONS = 3;
    /** 영문 대문자와 숫자가 섞인 번호(주문번호, 품번, SKU). 통째로 비교한다 */
    private static final Pattern CODE = Pattern.compile("(?<![A-Za-z0-9])(?=[A-Z0-9-]*[A-Z])(?=[A-Z0-9-]*[0-9])[A-Z0-9]+(?:-[A-Z0-9]+)*(?![A-Za-z0-9])");
    /** 되돌리지 못한 임시 이름. 모델이 잘못 옮겨 숫자가 없어졌거나 줄표가 바뀐 것도 본다. 화면의 글에 나오면 안 된다 (대기-20) */
    private static final Pattern LEFT_ALIAS = Pattern.compile("(?i)(?<![A-Z0-9])REF(?:[\\s_\\p{Pd}\\u2212]+[A-Z0-9]+|(?=[A-Z]{0,3}[0-9])[A-Z0-9]{1,4}(?![A-Z0-9])|(?![A-Z0-9]))");
    private static final Pattern NUMBER = Pattern.compile("[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]+)?");
    // 날짜와 시각은 숫자와 따로 본다: 자료에 있는 날짜는 쓸 수 있지만, 11월 29일이 있다고 "29건"이 되지는 않는다
    private static final Pattern ISO_DATE = Pattern.compile("(?<![0-9-])([0-9]{4})-([0-9]{2})-([0-9]{2})(?![0-9-])T?");
    private static final Pattern DATE = Pattern.compile("(?:([0-9]{4})년\\s*)?(?<![0-9])([0-9]{1,2})월\\s*([0-9]{1,2})일");
    private static final Pattern SHORT_DATE = Pattern.compile("(?<![0-9/.-])([0-9]{1,2})[/-]([0-9]{1,2})(?![0-9/-])");
    private static final Pattern CLOCK = Pattern.compile("(?<![0-9:])([0-9]{1,2}):([0-9]{2})(?::[0-9]{2}(?:\\.[0-9]+)?)?(?![0-9:])");
    private static final Pattern HOUR = Pattern.compile("(오전|오후)?\\s*(?<![0-9])([0-9]{1,2})시(?!간)(?:\\s*([0-9]{1,2})분)?");
    private static final Pattern YEAR = Pattern.compile("(?<![0-9])([0-9]{4})년"), MONTH = Pattern.compile("(?<![0-9])([0-9]{1,2})월"), DAY = Pattern.compile("(?<![0-9])([0-9]{1,2})일(?!\\s*(?:동안|간|치|째|연속|이내|전|뒤|후))");
    private static final Pattern LIST_MARK = Pattern.compile("(?m)^\\s*[0-9]{1,2}[.)]\\s");

    /** 초안을 쓸 수 있는 칸: 이름표와 글자 수. 편집 창의 길이와 같다 */
    public record DraftField(String label, int maxLength) {}

    /**
     * @param menus      이 사람이 볼 수 있는 메뉴 (권한 "메뉴:동작" 목록에서 READ)
     * @param labels     칸 이름 → 화면에 보일 이름표
     * @param draftFields 초안을 허용한 칸. 초안을 쓰지 않는 에이전트는 빈 것
     * @param toolNames  도구 → 출처에 보일 이름
     * @param forAdmin   관리자 화면이면 한국어, 고객 화면이면 영어로 안내한다
     * @param photo      사진 검색이면 사진에서 읽은 생김새를 받고, 같은 상품이라거나 사람을 말하는 글을 뺀다
     * @param photoSent  이번 말에 사진이 있었는가. 없으면 사진에서 읽었다는 것을 받지 않는다
     * @param finder     상품 찾기의 글을 서버의 문장으로만 쓴다
     * @param voice      음성 쇼핑이면 한국어로 안내하고 화면 동작을 받는다
     */
    public record Rules(Collection<String> menus, Map<String, String> labels, Map<String, DraftField> draftFields, Map<String, String> toolNames, boolean forAdmin, boolean general, boolean voice, boolean photo, boolean photoSent, boolean meeting, boolean finder, boolean voiceServerText) {
        public Rules(Collection<String> menus, Map<String, String> labels, Map<String, DraftField> draftFields, Map<String, String> toolNames, boolean forAdmin, boolean general, boolean voice, boolean photo, boolean photoSent, boolean meeting, boolean finder) { this(menus, labels, draftFields, toolNames, forAdmin, general, voice, photo, photoSent, meeting, finder, false); }
        public Rules voiceText(boolean enabled) { return new Rules(menus, labels, draftFields, toolNames, forAdmin, general, voice, photo, photoSent, meeting, finder, enabled); }
        public Rules(Collection<String> menus, Map<String, String> labels, Map<String, DraftField> draftFields, Map<String, String> toolNames, boolean forAdmin, boolean general, boolean voice, boolean photo, boolean photoSent) { this(menus, labels, draftFields, toolNames, forAdmin, general, voice, photo, photoSent, false, false); }

        /** 상품 찾기: 서버의 문장과 카드로만 ({@link FinderWords}, 찾기글-1 A) */
        public Rules forFinder() { return new Rules(menus, labels, draftFields, toolNames, forAdmin, general, voice, photo, photoSent, meeting, true); }

        /** 회의실의 부분: 모델의 글을 쓰지 않고 서버가 쓴다 (회의글-1 A) */
        public Rules forMeeting() { return new Rules(menus, labels, draftFields, toolNames, forAdmin, general, voice, photo, photoSent, true, false); }

        public Rules(Collection<String> menus, Map<String, String> labels, Map<String, DraftField> draftFields, Map<String, String> toolNames, boolean forAdmin) { this(menus, labels, draftFields, toolNames, forAdmin, false); }

        public Rules(Collection<String> menus, Map<String, String> labels, Map<String, DraftField> draftFields, Map<String, String> toolNames, boolean forAdmin, boolean general) { this(menus, labels, draftFields, toolNames, forAdmin, general, false, false, false); }

        public Rules(Collection<String> menus, Map<String, String> labels, Map<String, DraftField> draftFields, Map<String, String> toolNames, boolean forAdmin, boolean voice, boolean photo, boolean photoSent) { this(menus, labels, draftFields, toolNames, forAdmin, false, voice, photo, photoSent); }

        String say(String korean, String english) { return forAdmin || voice ? korean : english; }
    }

    /**
     * 회의실의 부분 하나 (회의글-1 A). 모델의 답에서 읽는 것은 표로 고른 줄과 칸, 화면의 코드뿐이다. 설명, 확인할 점, 표의 제목은 읽지도 저장하지도 않는다.
     * @param text 서버가 조회한 전체로 쓴 글
     * @return 답이 정해 둔 모양이 아니면 null
     */
    public static AiAnswer readRows(String raw, Map<String, Outcome> evidence, Rules rules, String text) {
        JsonNode a;
        try {
            a = JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
        } catch (JacksonException e) {
            return null;
        }
        if (!wellFormed(a)) return null;
        Allowed ok = new Allowed("", evidence.values(), false);
        List<Table> tables = new ArrayList<>();
        Set<String> used = new HashSet<>();
        List<String> missing = new ArrayList<>();
        for (JsonNode t : a.path("tables")) {
            Table x = table(t, evidence, rules, ok);
            if (x == null) continue;
            tables.add(x);
            used.add(t.path("ref").asString());
        }
        if (tables.size() < a.path("tables").size()) missing.add("표 일부");
        List<Source> sources = evidence.entrySet().stream().filter(e -> e.getValue().ok()).map(e -> new Source(rules.toolNames().getOrDefault(e.getValue().tool(), e.getValue().tool()), null, e.getValue().asOf() == null ? null : e.getValue().asOf().toString())).distinct().toList();
        return new AiAnswer(text, tables, links(a, rules), List.of(), List.of(), List.of(), sources, missing);
    }

    /** @param given 질문과 화면이 준 값. 여기 든 숫자는 답에 다시 써도 된다 */
    public static AiAnswer read(String raw, String given, Map<String, Outcome> evidence, Rules rules) {
        JsonNode a;
        try {
            a = JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
        } catch (JacksonException e) {
            return null;
        }
        if (!wellFormed(a)) return null;
        Allowed ok = new Allowed(given, evidence.values(), rules.general(), rules.forAdmin());
        List<Table> tables = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (JsonNode t : a.path("tables")) {
            Table x = table(t, evidence, rules, ok);
            if (x == null) continue;
            tables.add(x);
            used.add(t.path("ref").asString());
        }
        List<Link> links = links(a, rules);
        List<String> missing = new ArrayList<>(), points = new ArrayList<>();
        boolean foreign = false;
        for (JsonNode c : a.path("checkPoints")) {
            if (rules.forAdmin() && Foreign.in(c.asString(), evidence.values())) foreign = true;
            else if (ok.text(c.asString()) && !over(c.asString(), evidence, rules)) points.add(rules.forAdmin() ? Periods.honest(c.asString().strip(), evidence.values()) : c.asString().strip());
        }
        if (points.size() < a.path("checkPoints").size()) missing.add(rules.say("확인할 점 일부", "Some notes"));
        List<Draft> drafts = new ArrayList<>();
        DraftFacts facts = a.path("drafts").isEmpty() ? null : DraftFacts.of(evidence.values());
        for (JsonNode d : a.path("drafts")) {
            DraftField f = rules.draftFields().get(d.path("field").asString());
            String v = d.path("value").asString().strip();
            if (f != null && !v.isEmpty() && v.length() <= f.maxLength() && ok.text(v)) {
                List<String> check = facts.toCheck(d.path("field").asString(), v);
                drafts.add(new Draft(d.path("field").asString(), f.label(), v, check.isEmpty() ? null : check));
            }
        }
        if (drafts.size() < a.path("drafts").size()) missing.add(rules.say("초안 일부", "Some drafts"));
        boolean noFacts = facts != null && facts.notReady != null && !drafts.isEmpty();
        if (noFacts) drafts.clear();   // 쓸 사실이 없으면 지어낼 위험이 가장 크다 (상품등록-4)
        ImageFeatures features = rules.photoSent() ? PhotoWords.features(a.path("imageFeatures")) : null;
        List<Product> products = new ArrayList<>();
        Result found = found(evidence);
        for (JsonNode p : a.path("products")) {
            String no = p.path("styleNo").asString(), why = p.path("why").asString();
            if (!ok.has("styleNo", no) || products.stream().anyMatch(x -> x.styleNo().equals(no))) continue;
            // 찾은 답이면 마지막 조건으로 찾은 것만, 4개까지: 앞의 넓은 검색에서 고른 상품은 조건에 맞지 않을 수 있다 (AI-107 B)
            Hit hit = found == null ? null : SearchAnswer.hit(found, no);
            if (found != null && (hit == null || products.size() == ProductSearch.SHOWN)) continue;
            products.add(new Product(no, rules.photo() ? PhotoWords.reason(features, hit == null ? null : hit.colorCd(), found) : reason(no, why, evidence) && !(rules.voice() ? VoiceClaims.claims(why) : over(why, evidence, rules)) ? why.strip() : "", hit == null ? null : hit.colorCd()));
        }
        if (rules.finder()) {
            products = FinderWords.cards(products, found);
            Search search = found == null ? null : SearchAnswer.search(found, products.stream().map(Product::styleNo).toList(), found.hits().size());
            FinderWords.Said said = FinderWords.say(given, found, lastOf(evidence, "compare_products"), lastOf(evidence, "product_info"), rules.labels());
            Choices choices = found != null && SearchAnswer.offered(found) != null ? SearchAnswer.offered(found) : PhotoWords.plain(asked(a.path("choices"), ok, found, search));
            return new AiAnswer(said.text(), said.table() == null ? List.of() : List.of(said.table()), List.of(), List.of(), List.of(), products, List.of(), List.of(), search, choices);
        }
        boolean unclear = rules.photoSent() && features == null;   // 무엇인지 못 읽은 사진이면 찾은 상품을 보이지 않는다
        if (unclear) products.clear();
        List<Source> sources = new ArrayList<>();
        for (JsonNode s : a.path("sources")) if (ok.has("id", s.asString())) sources.add(new Source(s.asString(), null, null));
        evidence.forEach((ref, o) -> { if (used.contains(ref)) sources.add(new Source(rules.toolNames().getOrDefault(o.tool(), o.tool()), null, o.asOf().toString())); });
        String text = a.path("text").asString().strip();
        if (rules.forAdmin()) text = Periods.honest(text, evidence.values());   // 조회한 기간이 최근 7일이 아니면 "최근 7일"이라고 하지 않는다 (HX-18)
        Search search = found == null ? null : SearchAnswer.search(found, products.stream().map(Product::styleNo).toList(), found.hits().size());
        OutfitTurn outfits = last(evidence, OutfitTurn.class);
        List<Item> chosen = outfits == null ? null : outfits.sets().get(a.path("outfitSet").asString(""));
        Choices choices = outfits != null && chosen == null && outfits.offer() != null ? outfits.offer() : found != null && SearchAnswer.offered(found) != null ? SearchAnswer.offered(found) : rules.photo() ? PhotoWords.plain(asked(a.path("choices"), ok, found, search)) : asked(a.path("choices"), ok, found, search);
        if (choices != null && (rules.voice() ? VoiceClaims.claims(choices.question()) : over(choices.question(), evidence, rules))) choices = null;
        BagPick pick = rules.voice() ? picked(evidence) : null;
        List<Action> actions = rules.voice() ? actions(a.path("actions"), ok, found, pick) : null;
        if (actions == null && rules.voice()) {
            missing.add("화면 동작");
            actions = List.of();
            text = "그 일은 말로 할 수 없어요. 화면에서 직접 눌러 주세요.";   // 하지 않은 일을 했다고 읽지 않게
        }
        if (rules.voice() && rules.voiceServerText()) {
            return VoiceWords.answer(products, found, actions, pick, missing.contains("화면 동작"));
        }
        if (noFacts) text = facts.notReady;
        if (rules.photo()) {   // 모델이 쓴 표 제목과 확인할 점도 보이지 않는다
            tables.replaceAll(t -> new Table("", t.columns(), t.rows()));
            points.clear();
        }
        if (unclear) tables.clear();
        if (unclear) {   // 다시 찍어 달라는 말 아래에 조건 줄과 단추를 두지 않는다
            text = PhotoWords.UNCLEAR;
            search = null;
            choices = null;
        }
        else if (rules.photo()) {   // 사진 도우미의 글은 모두 서버의 문장이다: 같은 상품이라거나 사람을 말할 자리를 두지 않는다. 표의 값은 도구의 것이고 제목만 지운다
            text = products.isEmpty() ? tables.isEmpty() ? PhotoWords.NONE : PhotoWords.TABLE : rules.photoSent() ? PhotoWords.line(features, found) : PhotoWords.found(found);
        }
        if (rules.voice() && !text.isEmpty()) {
            text = VoiceClaims.known(text, given, evidence.values(), ok::text);
            text = VoiceClaims.honest(text, actions.stream().map(Action::type).toList());
        }
        if (chosen != null) {
            products.clear();   // 코디가 곧 상품이다
            if (!onlyAbout(chosen, text, given, evidence)) text = "Here is an outfit picked from what we have in stock.";
        }
        else if (outfits != null && !a.path("outfitSet").asString("").isEmpty()) {   // 없는 묶음 번호. 다른 것으로 몰래 바꾸지 않는다
            missing.add("Outfit");
            text = "We couldn't put that outfit together. Please try again.";
        }
        // 도우미가 할 수 있는 말이 아닌 문장, 기록과 이어지지 않는 끝난 일은 문장마다 뺀다 (STB-156). 사진 도우미의 글은 이미 서버의 문장이다
        if (rules.forAdmin() && !text.isEmpty()) {   // 관리자 답은 우리말 문장만 (완료말-2 A)
            String kept = Foreign.strip(text, evidence.values());
            foreign |= !kept.equals(text);
            if (kept.isEmpty() && foreign) text = Executions.ONLY_READ;
            else text = kept;
        }
        // 고객의 상품 찾기: 상품 정보에 있는 말로 쓴 문장만. 뺀 자리는 서버가 찾은 결과로 채운다
        if (!rules.forAdmin() && !rules.voice() && !rules.photo() && !rules.general() && chosen == null && outfits == null && !text.isEmpty() && (found != null || evidence.values().stream().noneMatch(Outcome::ok) && choices == null)) {
            String about = CardFacts.kept(text, evidence.values(), found, products.stream().map(Product::styleNo).toList());
            String kept = about.isEmpty() && found != null ? ShopTalk.result(found) : ShopTalk.kept(about, given, evidence.values(), found);
            text = found != null && !kept.isEmpty() && !ok.text(kept) ? ShopTalk.result(found) : kept;
        }
        List<String> told = List.of();
        if (rules.forAdmin() && !text.isEmpty() && !text.equals(Executions.ONLY_READ)) {   // 기록의 상태를 말하는 자리는 서버가 쓴다
            Records.Told t = Records.tell(text, evidence, rules);
            told = t.lines();
            if (!t.text().equals(String.join(" ", text.split("(?<=[.!?。])\\s+|\\n")))) text = t.text().isEmpty() ? Executions.ONLY_READ : t.text();
        }
        if (rules.general() && !rules.voice() && NO_SIZES.matcher(text).find() && evidence.values().stream().noneMatch(o -> o.ok() && (o.rows() + " " + o.conditions()).toLowerCase(java.util.Locale.ROOT).matches("(?s).*(?:no |not |without )[a-z ]{0,20}measure.*"))) text = "";
        String echoed = null;
        if (rules.forAdmin() && !text.isEmpty() && !text.equals(Executions.ONLY_READ)) {   // 사람이 질문에 적은 수를 조회한 사실로 되돌려 말하지 않는다 (HX-34)
            List<String> kept = new ArrayList<>();
            for (String line : text.split("(?<=[.!?。])\\s+|\\n")) {
                String n = ok.echoed(line);
                if (n == null) kept.add(line);
                else if (echoed == null) echoed = n;
            }
            if (echoed != null) text = kept.isEmpty() ? Executions.ONLY_READ : String.join("\n", kept);
        }
        Completion.Shown shown = rules.photo() || text.isEmpty() || text.equals(Executions.ONLY_READ) ? new Completion.Shown(text, false) : found != null && !rules.forAdmin() && text.equals(ShopTalk.result(found)) ? new Completion.Shown(text, false) : Completion.shown(text, evidence.values(), rules.labels(), s -> !rules.voice() && over(s, evidence, rules));
        boolean claimed = shown.removed(), advised = rules.general() && !ok.text(text);   // 사이즈를 권한 글은 한 문장만 빼지 않고 답 전체를 버린다 (치수-한계 B)
        text = shown.text();
        if (claimed && text.isEmpty()) {
            boolean nothing = tables.isEmpty() && drafts.isEmpty() && products.isEmpty() && points.isEmpty() && choices == null && chosen == null;
            text = chosen != null ? "Here is an outfit picked from what we have in stock." : nothing ? rules.voice() ? "화면에서 확인해 주세요." : rules.say(Executions.ONLY_READ, "I can only look things up. Nothing has been added, ordered or changed.") : rules.say("아래 자료를 확인해 주세요.", "Please see the details below.");
        }
        if (claimed) missing.add(rules.say("설명", "Explanation"));
        // 담자고 했지만 확인하지 못한 것이 있으면 모델의 "담을게요" 대신 서버가 되묻는다: 들은 말과 화면이 달라지지 않게 (AI-100 A)
        if (pick != null && !pick.ready() && asksToAdd(a.path("actions"))) text = pick.asked() ? pick.question() : "담으려면 어떤 상품을 몇 개 담을지 말해 주세요.";
        else if (advised || !noFacts && !ok.text(text) || !rules.forAdmin() && !Materials.supported(text, given + " " + evidence.values().stream().filter(Outcome::ok).map(o -> o.rows() + " " + o.conditions()).toList()) || text.isEmpty()) {   // 음성은 위에서 서버의 문장으로 바꿨다
            if (tables.isEmpty() && drafts.isEmpty() && products.isEmpty() && points.isEmpty() && choices == null && chosen == null) return null;
            if (!text.isEmpty()) missing.add(rules.say("설명", "Explanation"));
            text = rules.say("아래 자료를 확인해 주세요.", "Please see the details below.");
        }
        if (foreign) text = text + "\n" + Foreign.NOTICE;
        if (!told.isEmpty()) text = text.equals(Executions.ONLY_READ) ? String.join("\n", told) : text + "\n" + String.join("\n", told);
        String period = rules.forAdmin() ? Records.period(given, evidence.values()) : null;
        if (period != null) missing.add(period);   // 회의실과 같은 자리: 물은 것을 다 답하지 못했다
        if (echoed != null) text = text + "\n" + Premise.note(echoed, evidence.values());
        return new AiAnswer(text, tables, links, points, drafts, products, sources, missing, search, choices, actions, pick == null ? null : pick.pending(), features, outfits == null ? null : chosen == null ? outfits.state().carried() : outfits.state().pick(chosen), null, null, claimed && !rules.forAdmin() ? new AiAnswer.Execution(Executions.NOT_EXECUTED, "Nothing has been added, ordered or changed.", List.of(), List.of()) : null);
    }

    /** 답이 JSON으로 읽히지 않는가 (중간에 끊긴 답) */
    static boolean broken(String raw) {
        if (raw == null) return true;
        try {
            return !JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", "")).isObject();
        } catch (JacksonException e) {
            return true;
        }
    }

    /** 하지 않은 일을 했다고 하거나, 관리자의 판단을 대신하거나, 확인하지 못한 것이 있는데 모두 통과했다고 하는 글 ({@link Overreach}) */
    private static boolean over(String text, Map<String, Outcome> evidence, Rules rules) {
        return Overreach.in(text) || !rules.forAdmin() && Promises.unfounded(text.replaceAll("(?i)\\bthe only (?=\\w+ made of )", "the "), evidence.values()) || Completion.unsupported(text, evidence.values(), rules.labels()) || rules.forAdmin() && (Overreach.acted(text) || Promises.unfounded(text, evidence.values()) || otherTopic(text, evidence.values()) || KOREAN_NAME.matcher(text).results().anyMatch(m -> evidence.values().stream().noneMatch(o -> (o.rows() + " " + o.summary()).contains(m.group()))) || contradicts(text, evidence.values()) || otherRow(text, evidence.values()) || Overreach.judged(text)
                || Overreach.allPassed(text) && evidence.values().stream().noneMatch(o -> o.ok() && "정상".equals(o.summary().get("verdict"))));
    }

    /** 말의 주제 → 그 수를 읽는 조회. 이 말과 함께 적은 건수와 금액은 그 조회의 것이어야 한다 (HX-4) */
    private static final Map<String, Set<String>> TOPICS = Map.of("결제 ?예외|환불 ?예외|결제와 환불", Set.of("payment_exceptions"), "출고(?:가|이)? ?(?:멈|정체)|멈춘 출고", Set.of("shipment_stalls", "today_todo"), "공급 ?기한", Set.of("supply_deadlines", "today_todo"),
            "보류", Set.of("hold_reasons", "supply_deadlines", "today_todo", "shipment_stalls"), "재고 ?예외", Set.of("stock_exceptions", "today_todo"), "가입", Set.of("member_stat", "attribution_stat"));

    private static boolean otherTopic(String text, Collection<Outcome> evidence) {
        for (String s : Amounts.spelledOut(NumberWords.digits(text)).split("(?<=[.!?。])\\s+|\\n|, |(?<=고) ")) {
            List<Set<String>> about = TOPICS.entrySet().stream().filter(e -> Pattern.compile(e.getKey()).matcher(s).find()).map(Map.Entry::getValue).toList();
            boolean refund = Pattern.compile("환불 ?(?:금액|액|합계)").matcher(s).find();
            if (about.isEmpty() && !refund) continue;
            Set<BigDecimal> mine = new HashSet<>();
            for (Outcome o : evidence) {
                if (!o.ok() || !about.isEmpty() && about.stream().noneMatch(a -> a.contains(o.tool()))) continue;
                mine.add(Allowed.number(String.valueOf(o.totalCnt())));
                mine.add(Allowed.number(String.valueOf(o.rows().size())));
                java.util.stream.Stream.concat(o.rows().stream(), java.util.stream.Stream.of(o.summary())).forEach(r -> r.forEach((k, v) -> {
                    if (v instanceof Number n && (!about.isEmpty() || k.matches("(?i).*(?:refund|cancel).*") || o.tool().equals("payment_exceptions"))) mine.add(Allowed.number(new BigDecimal(n.toString()).abs().toPlainString()));
                }));
            }
            Matcher m = MEASURED.matcher(CODE.matcher(s).replaceAll(" "));
            while (m.find()) if (!mine.contains(Allowed.number(m.group(1)))) return true;
        }
        return false;
    }

    private static final Pattern LIMIT_KEPT = Pattern.compile("한도(?:를|는|도)? ?(?:넘지 않|넘기지 않|초과하지 않|지켰|지킵)|한도 ?(?:안|이내|범위)(?:에|의|입|이)"), ACTUAL = Pattern.compile("실제|실적|(?:였|이었|했|됐|늘었|팔렸|올렸)습니다"),
            NORMAL = Pattern.compile("정상|통과|문제(?:가|는)? ?없|이상(?:이|은)? ?없"), VIOLATED = Pattern.compile("위반");

    /** 조회한 줄과 반대로 말하는가: 넘은 한도를 지켰다고, 계산한 값을 실적이라고, 위반이 있는 검사를 정상이라고 (HX-3, STB-154) */
    private static boolean contradicts(String text, Collection<Outcome> evidence) {
        for (String s : text.split("(?<=[.!?。])\\s+|\\n")) for (Outcome o : evidence) {
            if (!o.ok()) continue;
            if (LIMIT_KEPT.matcher(s).find() && java.util.stream.Stream.concat(o.rows().stream(), java.util.stream.Stream.of(o.summary())).anyMatch(r -> over(r))) return true;
            if (o.tool().startsWith("simulate") && ACTUAL.matcher(s).find() && MEASURED.matcher(CODE.matcher(s).replaceAll(" ")).results().map(m -> Allowed.number(m.group(1))).anyMatch(n -> o.rows().stream().anyMatch(r -> r.entrySet().stream().anyMatch(e -> e.getKey().matches("projected.*|salesDiff.*|afterCost.*|stockLimited.*") && e.getValue() instanceof Number v && Allowed.number(new BigDecimal(v.toString()).abs().toPlainString()).equals(n))))) return true;
            for (Map<String, Object> r : o.rows()) if (r.get("jobNm") instanceof String job && s.contains(job)) {
                if (NORMAL.matcher(s).find() && !s.matches(".*(?:정상(?:이|은|으로)? ?(?:아니|아닙|볼 수 없)|않).*") && !"정상".equals(r.get("verdict"))) return true;
                if (VIOLATED.matcher(s).find() && !s.matches(".*(?:없|않|0 ?건).*") && (r.get("violatedCnt") != null ? r.get("violatedCnt") : r.get("violationCnt")) instanceof Number v && v.longValue() == 0) return true;
            }
        }
        return false;
    }

    private static boolean over(Map<String, Object> r) {
        Object v = r.get("overLimit");
        return Boolean.TRUE.equals(v) || "예".equals(v) || "Y".equals(v) || r.get("overLimitStyleCnt") instanceof Number n && n.longValue() > 0 || r.get("newPrices") instanceof List<?> l && l.stream().anyMatch(x -> x instanceof Map<?, ?> m && Boolean.TRUE.equals(m.get("overLimit")));
    }

    /** 우리말로 지은 상품 이름. 상품 이름은 영어라, 소재나 모양을 붙인 우리말 이름은 자료에 그대로 있을 때만 (HX-6) */
    private static final Pattern KOREAN_NAME = Pattern.compile("(?:캐시미어|트렌치|울|양모|가죽|스웨이드|데님|실크|린넨|면|벨벳|패딩|퀼팅|벨티드|더블|싱글|오버사이즈|크롭|롱|숏|플리츠|체크|스트라이프|케이블|터틀넥|첼시|앵클|크로스|토트|숄더) ?(?:트렌치 ?)?(?:코트|재킷|자켓|니트|셔츠|블라우스|바지|팬츠|스커트|원피스|드레스|부츠|스니커즈|로퍼|가방|백|점퍼|가디건|스웨터|조끼|베스트)(?![가-힣]*(?:류|별))");
    /** 치수가 없다는 말. 치수를 읽는 조회가 없다고 했을 때만 */
    private static final Pattern NO_SIZES = Pattern.compile("(?i)\\b(?:no|without|(?:do(?:es)?|did)(?: not|n['’]t) have|lacks?)\\b[^.!?]{0,20}\\bmeasurements?|\\bmeasurements? (?:is|are)(?: not|n['’]t)\\b");
    private static final Pattern MEASURED = Pattern.compile("([0-9][0-9,]*(?:[.][0-9]+)?) ?(?:%|원|장|개(?!월)|건|명|벌|켤레|위(?![가-힣]*반))");

    /** 품번이나 요청 번호 하나를 말하면서 다른 줄의 수를 붙였는가. 색과 사이즈까지 적었으면 그 줄의 수여야 한다. 합계는 그 번호의 줄을 더한 것이면 된다 (STB-156 셋째 판) */
    private static boolean otherRow(String text, Collection<Outcome> evidence) {
        for (String s : Amounts.spelledOut(NumberWords.digits(text)).split("(?<=[.!?。])\\s+|\\n")) {
            List<String> codes = CODE.matcher(s).results().map(java.util.regex.MatchResult::group).distinct().toList();
            Matcher m = MEASURED.matcher(CODE.matcher(s).replaceAll(" "));
            if (codes.isEmpty() || !m.find()) continue;
            List<Map<String, Object>> rows = new ArrayList<>();
            boolean known = false;
            for (Outcome o : evidence) {
                if (!o.ok()) continue;
                List<Map<String, Object>> mine = o.rows().stream().filter(r -> codes.stream().anyMatch(r::containsValue)).toList();
                known |= !mine.isEmpty();
                // 색이나 사이즈처럼 짧은 값을 적었으면 그 값이 든 줄만
                for (String k : List.of("color", "size", "warehouse")) {
                    List<Map<String, Object>> near = mine.stream().filter(r -> r.get(k) instanceof String v && Pattern.compile("(?<![A-Za-z0-9가-힣])" + Pattern.quote(v) + "(?![A-Za-z0-9])").matcher(s).find()).toList();
                    if (!near.isEmpty()) mine = near;
                }
                rows.addAll(mine);
                // 번호로 걸러 조회했거나 그 번호가 요약에 있으면 요약의 수도 그 번호의 것이다
                if (codes.stream().anyMatch(c -> o.conditions().containsValue(c) || o.summary().containsValue(c)) || mine.size() == o.rows().size() && !mine.isEmpty()) rows.add(o.summary());
            }
            if (!known) continue;   // 요약에만 있는 번호는 다른 검사가 본다
            Set<BigDecimal> mine = new HashSet<>();
            Map<String, BigDecimal> sums = new java.util.HashMap<>();
            for (Map<String, Object> r : rows) r.forEach((k, v) -> {
                if (v instanceof Number n) {
                    BigDecimal d = new BigDecimal(n.toString());
                    mine.add(Allowed.number(d.abs().toPlainString()));
                    sums.merge(k, d, BigDecimal::add);
                } else if (v instanceof String t && t.length() < 40) NUMBER.matcher(CODE.matcher(t).replaceAll(" ")).results().forEach(x -> mine.add(Allowed.number(x.group())));
            });
            sums.values().forEach(d -> mine.add(Allowed.number(d.abs().toPlainString())));
            for (int n = 1; n <= rows.size(); n++) mine.add(BigDecimal.valueOf(n).stripTrailingZeros().scale() < 0 ? BigDecimal.valueOf(n).stripTrailingZeros().setScale(0) : BigDecimal.valueOf(n));
            do {
                BigDecimal n = Allowed.number(m.group(1));
                if (!mine.contains(n) || m.group().endsWith("위") && rows.stream().anyMatch(r -> r.get("rank") != null) && rows.stream().noneMatch(r -> r.get("rank") instanceof Number k && Allowed.number(k.toString()).equals(n))) return true;
            } while (m.find());
        }
        return false;
    }

    private static final Set<String> PICK_KEYS = Set.of("picks", "tables", "links"), PICK = Set.of("item", "styleNo", "ref"), PICK_TABLE = Set.of("ref", "columns", "rows");

    /**
     * 글을 쓰지 않는 도우미의 답 (AI-141 B). 정해 둔 모양이 아니면 null이고 그 실행은 형식 오류로 끝난다: 글이 든 칸이 하나라도 있으면 모양이 다른 것이다.
     * 모르는 항목, 이번 실행에서 읽지 않은 자료, 그 자료에 없는 품번은 버린다. 화면의 글은 모두 {@link AiPhrases}가 쓴 것이다.
     */
    public static AiAnswer readPicks(String raw, Map<String, Outcome> evidence, Rules rules, AiPhrases phrases) {
        JsonNode a;
        try {
            a = JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
        } catch (JacksonException e) {
            return null;
        }
        if (!a.isObject() || !a.path("picks").isArray() || !only(a, PICK_KEYS)) return null;
        for (String k : List.of("tables", "links")) if (a.has(k) && !a.path(k).isArray()) return null;
        for (JsonNode p : a.path("picks")) {
            if (!p.isObject() || !only(p, PICK) || !p.path("item").isString()) return null;
            for (String k : List.of("styleNo", "ref")) if (p.has(k) && !p.path(k).isNull() && !p.path(k).isString()) return null;
        }
        for (JsonNode t : a.path("tables")) if (!t.isObject() || !only(t, PICK_TABLE)) return null;
        for (JsonNode l : a.path("links")) if (!l.isString()) return null;

        Map<String, AiPhrases.Item> items = new java.util.LinkedHashMap<>();
        phrases.items().forEach(i -> items.put(i.code(), i));
        List<AiPhrases.Pick> picks = new ArrayList<>();
        int unknown = 0;
        for (JsonNode p : a.path("picks")) {
            AiPhrases.Item i = items.get(p.path("item").asString());
            String no = p.path("styleNo").asString(null), ref = p.path("ref").asString(null);
            Outcome o = ref == null ? null : evidence.get(ref);
            if (i == null || i.needsData() && (o == null || !o.ok() || no != null && !holds(o, no))) {
                unknown++;
                continue;
            }
            AiPhrases.Pick x = i.needsData() ? new AiPhrases.Pick(i.code(), no, ref) : new AiPhrases.Pick(i.code(), null, null);
            if (picks.size() < AiPhrases.MAX && picks.stream().noneMatch(y -> y.item().equals(x.item()) && java.util.Objects.equals(y.styleNo(), x.styleNo()))) picks.add(x);
        }
        // 서버가 더하는 것은 개수의 한도를 받지 않는다: 많이 골라서 상태를 밀어내지 못하게
        for (AiPhrases.Pick x : phrases.along(List.copyOf(picks), evidence)) if (picks.stream().noneMatch(y -> y.item().equals(x.item()) && java.util.Objects.equals(y.styleNo(), x.styleNo()) && java.util.Objects.equals(y.ref(), x.ref()))) picks.add(x);
        List<String> order = List.copyOf(items.keySet()), said = new ArrayList<>(), missing = new ArrayList<>();
        picks.sort(java.util.Comparator.comparingInt(x -> order.indexOf(x.item())));
        List<AiPhrases.Pick> written = new ArrayList<>();
        Set<String> used = new HashSet<>();
        for (AiPhrases.Pick x : picks) {
            String s = phrases.write(x, x.ref() == null ? null : evidence.get(x.ref()));
            if (s == null || s.isBlank()) {
                missing.add(items.get(x.item()).name());
                continue;
            }
            if (!said.contains(s)) said.add(s);
            written.add(x);
            if (x.ref() != null) used.add(x.ref());
        }
        if (!missing.isEmpty() && !said.isEmpty()) said.add("답하지 못한 것: " + String.join(", ", missing.stream().distinct().toList()));
        if (unknown > 0) missing.add("자료에서 확인되지 않은 항목 " + unknown + "개");

        List<Table> tables = new ArrayList<>();
        Allowed ok = new Allowed("", evidence.values());
        for (JsonNode t : a.path("tables")) {
            Table x = table(t, evidence, rules, ok);
            if (x == null) continue;
            String ref = t.path("ref").asString(), tool = evidence.get(ref).tool();
            tables.add(new Table(rules.toolNames().getOrDefault(tool, tool), x.columns(), x.rows(), x.rowPaths(), x.note()));
            used.add(ref);
        }
        List<Source> sources = new ArrayList<>();
        evidence.forEach((ref, o) -> { if (used.contains(ref)) sources.add(new Source(rules.toolNames().getOrDefault(o.tool(), o.tool()), null, o.asOf().toString())); });
        if (said.isEmpty()) said.add(AiPhrases.CANNOT);
        said.remove(AiPhrases.HUMAN);
        said.add(AiPhrases.HUMAN);
        return new AiAnswer(String.join("\n", said), tables, links(a, rules), phrases.checkPoints(evidence), List.of(), List.of(), sources, missing.stream().distinct().toList()).withPicks(written);
    }

    private static boolean only(JsonNode o, Set<String> keys) { return o.properties().stream().allMatch(e -> keys.contains(e.getKey())); }

    /** 그 품번이 이 자료의 것인지: 줄에 있거나 그 품번으로 조회한 것 */
    private static boolean holds(Outcome o, String styleNo) {
        return styleNo.equals(o.conditions().get("styleNo")) || styleNo.equals(o.summary().get("styleNo")) || o.rows().stream().anyMatch(r -> styleNo.equals(r.get("styleNo")));
    }

    private static List<Link> links(JsonNode a, Rules rules) {
        List<Link> out = new ArrayList<>();
        for (JsonNode l : a.path("links")) for (AiScreen s : AiScreen.values())
            if (s.name().equals(l.asString()) && rules.menus().contains(s.menu + ":READ")) out.add(new Link(s.label, s.path));
        return out.stream().distinct().toList();
    }

    /** 마지막으로 성공한 상품 찾기. 도구를 여러 번 불렀으면 부른 차례로 뒤의 것 */
    private static Result found(Map<String, Outcome> evidence) {
        SearchAnswer.Turn t = last(evidence, SearchAnswer.Turn.class);
        return t == null ? null : t.result();
    }

    private static Outcome lastOf(Map<String, Outcome> evidence, String tool) {
        return evidence.entrySet().stream().filter(e -> e.getValue().ok() && e.getValue().tool().equals(tool)).max(java.util.Comparator.comparingInt(e -> Integer.parseInt(e.getKey().replaceAll("[^0-9]", "")))).map(Map.Entry::getValue).orElse(null);
    }

    private static BagPick picked(Map<String, Outcome> evidence) { return last(evidence, BagPick.class); }

    private static <T> T last(Map<String, Outcome> evidence, Class<T> type) {
        return evidence.entrySet().stream().filter(e -> e.getValue().ok() && type.isInstance(e.getValue().state()))
                .max(java.util.Comparator.comparingInt(e -> Integer.parseInt(e.getKey().replaceAll("[^0-9]", "")))).map(e -> type.cast(e.getValue().state())).orElse(null);
    }

    private static boolean asksToAdd(JsonNode actions) { return actions.valueStream().anyMatch(n -> n.path("type").asString("").equals("ADD_TO_BAG")); }

    /**
     * 모델이 고른 동작에 서버가 값을 채운다. 하나라도 틀리면 null이고 모두 버린다: 일부만 하면 고객이 들은 말과 화면이 달라진다.
     * 담을 SKU와 수량은 choose_item이 확인한 것뿐이다. 고객이 담아 달라고 하지 않았거나 살 수 없으면 담기를 뺀다
     */
    private static List<Action> actions(JsonNode a, Allowed ok, Result found, BagPick pick) {
        if (a.size() > MAX_ACTIONS) return null;
        List<Action> out = new ArrayList<>();
        for (JsonNode n : a) {
            String type = n.path("type").asString(""), no = n.path("styleNo").asString(null);
            boolean mine = pick != null && (no == null || no.equals(pick.styleNo()));
            Hit hit = found == null || no == null ? null : SearchAnswer.hit(found, no);
            Action x = switch (type) {
                case "HIGHLIGHT", "OPEN_PRODUCT" -> no != null && ok.has("styleNo", no) ? new Action(type, no, mine ? pick.colorCd() : hit == null ? null : hit.colorCd(), null, null, null) : null;
                case "SELECT_COLOR" -> mine && pick.colorCd() != null ? new Action(type, pick.styleNo(), pick.colorCd(), null, null, null) : null;
                case "SELECT_SIZE" -> mine && pick.skuId() != null ? new Action(type, pick.styleNo(), null, pick.skuId(), null, null) : null;
                case "ADD_TO_BAG" -> mine ? new Action(type, pick.styleNo(), null, pick.skuId(), pick.qty(), pick.needs()) : null;
                case "OPEN_BAG", "OPEN_CHECKOUT" -> new Action(type, null, null, null, null, null);
                default -> null;
            };
            if (x == null) return null;
            if (type.equals("ADD_TO_BAG") && (!pick.asked() || pick.problem() != null || pick.skuId() == null || pick.needs().contains("PRODUCT"))) continue;
            if (out.stream().noneMatch(y -> y.type().equals(type))) out.add(x);
        }
        return out;
    }

    /** 고른 코디의 설명은 그 상품들의 줄만 근거로 한다. 다른 묶음의 소재, 숫자, 상품 이름이 섞이면 거짓이다 */
    private static boolean onlyAbout(List<Item> chosen, String text, String given, Map<String, Outcome> evidence) {
        Set<String> nos = new HashSet<>(chosen.stream().map(Item::styleNo).toList()), mine = new HashSet<>(), others = new HashSet<>();
        for (Outcome o : evidence.values()) if (o.ok()) for (Map<String, Object> r : o.rows())
            if (r.get("styleNm") instanceof String n && n.length() > 3 && r.get("styleNo") instanceof String) (nos.contains(r.get("styleNo")) ? mine : others).add(n.toLowerCase(java.util.Locale.ROOT));
        String t = text.toLowerCase(java.util.Locale.ROOT);
        for (String n : mine) t = t.replace(n, " ");   // 이름이 서로를 품는 상품("Wool Coat", "Long Wool Coat")
        if (others.stream().anyMatch(t::contains)) return false;
        List<Outcome> own = about(nos, evidence);
        return new Allowed(given, own).text(text) && Materials.supported(text, given + " " + own.stream().map(Outcome::rows).toList());
    }

    /** 그 상품들의 줄만 남긴 자료 */
    private static List<Outcome> about(Set<String> nos, Map<String, Outcome> evidence) {
        return evidence.values().stream().filter(Outcome::ok).map(o -> new Outcome(o.tool(), null, Map.of(), null, null, null, o.asOf(), o.rows().stream().filter(r -> r.get("styleNo") instanceof String no && nos.contains(no)).toList(), Map.of(), Map.of(), 1, false))
                .filter(o -> !o.rows().isEmpty()).toList();
    }

    /** 까닭은 그 상품의 줄에 있는 숫자와 소재만 말할 수 있다. 다른 상품의 값을 붙이면 뺀다 */
    private static boolean reason(String styleNo, String why, Map<String, Outcome> evidence) {
        List<Outcome> own = about(Set.of(styleNo), evidence);
        return new Allowed("", own).text(why) && Materials.supported(why, own.stream().map(Outcome::rows).toList().toString());
    }

    /** 모델이 낸 질문 하나와 단추 2~5개. 우리 값이 아닌 단추는 빼고, 둘보다 적게 남으면 묻지 않는다 */
    private static Choices asked(JsonNode c, Allowed ok, Result found, Search search) {
        String question = c.path("question").asString("").strip();
        if (question.isEmpty() || question.length() > 200 || !ok.text(question)) return null;
        List<Button> out = new ArrayList<>();
        for (JsonNode o : c.path("options")) {
            Button b = SearchAnswer.proposed(out.size() + 1, o.path("kind").asString(""), o.path("value").asString(""), found == null ? Map.of() : found.categories());
            if (b != null && out.size() < ProductSearch.OPTIONS && (!b.kind().equals("TEXT") || ok.text(b.label())) && out.stream().noneMatch(x -> x.label().equals(b.label()))) out.add(b);
        }
        return out.size() < 2 ? null : new Choices(question, out, search == null ? SearchState.EMPTY.conditionHash() : search.state().conditionHash());
    }

    /** 고객 도구마다, 회원이 말한 치수나 사이즈를 되짚을 수 있는 칸. 옷 실측은 공개 값이지만 고른 한 줄의 값은 그 사이즈를 알려 준다. 답을 검사할 때만 쓰고 근거로 저장하지 않는다 (AI-80 조건 6, AI-126) */
    private static final Map<String, java.util.Set<String>> NOT_KEPT = Map.of("compare_products", java.util.Set.of("size", "measurements"),
            "find_products", java.util.Set.of("sizesInStock"), "choose_item", java.util.Set.of("size", "sizeOptions", "qty"));

    /** 답의 표가 고른 줄만: 자료 번호 → 줄 번호와 값. 근거로 저장한다 (AI-2 C). 답 하나에 50줄까지 */
    public static Map<String, List<Map<String, Object>>> usedRows(String raw, Map<String, Outcome> evidence) {
        Map<String, List<Map<String, Object>>> out = new java.util.LinkedHashMap<>();
        int left = 50;
        JsonNode a;
        try {
            a = JSON.readTree(raw.strip().replaceAll("^```(?:json)?\\s*|\\s*```$", ""));
        } catch (JacksonException e) {
            return out;   // 읽을 수 없는 답 대신 서버가 무엇을 조회하지 못했는지만 적은 것
        }
        for (JsonNode t : a.path("tables")) {
            Outcome o = evidence.get(t.path("ref").asString());
            if (o == null) continue;
            for (JsonNode r : t.path("rows")) {
                int i = r.asInt(-1);
                if (i < 0 || i >= o.rows().size() || left-- <= 0) continue;
                Map<String, Object> values = new java.util.LinkedHashMap<>();
                for (JsonNode c : t.path("columns")) if (o.rows().get(i).containsKey(c.asString()) && !NOT_KEPT.getOrDefault(o.tool(), java.util.Set.of()).contains(c.asString())) values.put(c.asString(), o.rows().get(i).get(c.asString()));
                out.computeIfAbsent(t.path("ref").asString(), k -> new ArrayList<>()).add(Map.of("row", i, "values", values));
            }
        }
        // 고른 항목의 문장은 그 자료의 줄로 쓴 것이다 (AI-141 B)
        for (JsonNode p : a.path("picks")) {
            String ref = p.path("ref").asString(null), no = p.path("styleNo").asString(null);
            Outcome o = ref == null ? null : evidence.get(ref);
            if (o == null || !o.ok()) continue;
            List<Map<String, Object>> kept = out.computeIfAbsent(ref, k -> new ArrayList<>());
            for (int i = 0; i < o.rows().size() && left > 0; i++) {
                int at = i;
                Map<String, Object> r = o.rows().get(i);
                if (no != null && r.get("styleNo") != null && !no.equals(r.get("styleNo")) || kept.stream().anyMatch(x -> x.get("row").equals(at) && ((Map<?, ?>) x.get("values")).size() == r.size())) continue;
                kept.add(Map.of("row", i, "values", new java.util.LinkedHashMap<>(r)));
                left--;
            }
        }
        return out;
    }

    private static boolean wellFormed(JsonNode a) {
        if (!a.isObject() || !a.path("text").isString()) return false;
        for (Map.Entry<String, JsonNode> e : a.properties()) {
            if (!KEYS.contains(e.getKey())) return false;
            if (e.getKey().equals("text")) continue;
            if (e.getKey().equals("choices") || e.getKey().equals("imageFeatures")) {
                if (!e.getValue().isObject() && !e.getValue().isNull()) return false;
                continue;
            }
            if (e.getKey().equals("outfitSet")) {
                if (!e.getValue().isString() && !e.getValue().isNull()) return false;
                continue;
            }
            if (!e.getValue().isArray()) return false;
            Set<String> child = CHILD_KEYS.get(e.getKey());
            for (JsonNode x : e.getValue()) {
                if (child == null ? !x.isString() : !x.isObject()) return false;
                if (child != null) for (Map.Entry<String, JsonNode> y : x.properties()) if (!child.contains(y.getKey())) return false;
            }
        }
        return true;
    }

    /** 자료 번호, 칸, 줄 번호가 하나라도 이번 실행의 것이 아니면 표를 통째로 뺀다 */
    private static Table table(JsonNode t, Map<String, Outcome> evidence, Rules rules, Allowed ok) {
        Outcome o = evidence.get(t.path("ref").asString());
        if (o == null || !o.ok() || t.path("columns").isEmpty() || t.path("rows").isEmpty()) return null;
        List<String> cols = new ArrayList<>();
        for (JsonNode c : t.path("columns")) {
            if (o.rows().stream().noneMatch(r -> r.containsKey(c.asString()))) return null;
            if (o.rows().stream().anyMatch(r -> r.get(c.asString()) instanceof Map || r.get(c.asString()) instanceof Collection)) return null;   // 묶음 칸은 표의 한 칸에 쓸 수 없다
            cols.add(c.asString());
        }
        List<List<String>> rows = new ArrayList<>();
        List<String> paths = new ArrayList<>();
        for (JsonNode n : t.path("rows")) {
            if (!n.isInt() || n.asInt() < 0 || n.asInt() >= o.rows().size()) return null;
            Map<String, Object> r = o.rows().get(n.asInt());
            rows.add(cols.stream().map(c -> r.get(c) == null ? "-" : c.equals("screen") ? screen(r.get(c).toString()) : r.get(c).toString()).toList());
            paths.add(rules.forAdmin() ? AiScreen.rowPath(o.tool(), r, rules.menus()) : null);
        }
        ok.numbers.add(BigDecimal.valueOf(rows.size()));   // "2건"처럼 고른 줄 수
        String note = rules.forAdmin() && o.totalCnt() > rows.size() ? "조회 " + String.format("%,d", o.totalCnt()) + "건 중 " + rows.size() + "건 표시" : null;
        if (rules.meeting()) return new Table(rules.toolNames().getOrDefault(o.tool(), o.tool()), cols.stream().map(c -> rules.labels().getOrDefault(c, c)).toList(), rows, paths.stream().allMatch(java.util.Objects::isNull) ? null : paths, note);
        String title = rules.forAdmin() ? Periods.honest(t.path("title").asString("").strip(), evidence.values()) : t.path("title").asString("").strip();
        return new Table(ok.text(title) && !Completion.unsupported(title, evidence.values(), rules.labels()) ? title : "", cols.stream().map(c -> rules.labels().getOrDefault(c, c)).toList(), rows, paths.stream().allMatch(java.util.Objects::isNull) ? null : paths, note);
    }

    private static String screen(String code) {
        for (AiScreen s : AiScreen.values()) if (s.name().equals(code)) return s.label;
        return code;
    }

    /** 이번 실행의 자료와 질문에 있는 값 */
    /**
     * 누구에게나 같은 설명이어야 하는 답에서 뺄 글 (치수-한계 B). 이 도우미는 고객을 모르므로 사이즈를 권하는 말은 모두 근거가 없다.
     * 정해 둔 말만 볼 수 있어 돌려 말하면 놓칠 수 있다. 그래도 모델이 고객에 대해 아는 것이 없어 새어 나갈 값은 없다
     */
    private static final Pattern PERSONAL = Pattern.compile("(?i)\\b(?:fits?|fitting|suits?|suited (?:to|for)|right for|perfect for|best for|good for) (?:you|most|many|everyone|anyone)\\b|\\b(?:right|perfect|best|ideal|correct|your|usual|normal|regular) size\\b"
            + "|\\byour (?:own )?(?:body|chest|bust|waist|hips?|height|weight|shoulders?|measurements?|build|figure)\\b|\\bsiz(?:e|ing) (?:up|down)\\b|\\b(?:one|a) size (?:up|down|larger|smaller|bigger)\\b|\\btrue to size\\b|\\bruns? (?:small|large|big)\\b"
            + "|\\bif you(?:'re| are|r)\\b|\\bfor (?:a|an) [0-9.]+ ?(?:cm|kg|in|inch)|\\brecommend|고객님|추천|맞(?:습니다|아요|을 거)"),
            SIZE_NAME = Pattern.compile("\\b(?:XXS|XS|S|M|L|XL|XXL|XXXL|FREE)\\b|(?i:\\bsize \\S+|\\b(?:a|an|the) (?:small|medium|(?:extra )?large)\\b(?! \\w))"),
            ADVICE = Pattern.compile("(?i)\\b(?:choose|take|pick|order|buy|get|try|go|suggest|advise|want|need|should|would|will|works?|good|great|better|best|safe|ideal|for you|you|fits?|suits?)\\b|고르|선택|좋");

    /** 한 문장에 사이즈 이름과 권하는 말이 함께 있는가 */
    private static boolean advises(String s) {
        for (String one : s.split("(?<=[.!?。])\\s+|\\n")) if (SIZE_NAME.matcher(one).find() && ADVICE.matcher(one).find()) return true;
        return false;
    }

    private static class Allowed {
        private final Set<BigDecimal> numbers = new HashSet<>();
        private final Set<String> codes = new HashSet<>();
        private final Map<String, Set<String>> byField = new java.util.HashMap<>();
        /** "2026-12-05"와 해를 적지 않은 "12-05", 시각은 "14:00" */
        private final Set<String> dates = new HashSet<>(), clocks = new HashSet<>();
        private final Set<Integer> years = new HashSet<>(), months = new HashSet<>(), days = new HashSet<>();

        /** 누구에게나 같은 설명이어야 하는 답 */
        private final boolean general;

        Allowed(String given, Collection<Outcome> outcomes) { this(given, outcomes, false); }

        /** 질문에만 있는 수. 조회한 사실의 근거가 아니다 (HX-34) */
        private final Set<BigDecimal> asked = new HashSet<>();
        private final Set<String> longNos = new HashSet<>();

        Allowed(String given, Collection<Outcome> outcomes, boolean general) { this(given, outcomes, general, false); }

        /** @param facts 질문의 수를 근거로 쓰지 않는가. 번호와 날짜는 무엇을 물었는지 가리키는 말이라 그대로 쓸 수 있다 */
        Allowed(String given, Collection<Outcome> outcomes, boolean general, boolean facts) {
            this.general = general;
            add(given);
            add(ShopTalk.digits(given));
            if (facts) {
                asked.addAll(numbers);
                numbers.clear();
            }
            for (Outcome o : outcomes) {
                if (!o.ok()) continue;
                numbers.add(BigDecimal.valueOf(o.totalCnt()));
                numbers.add(BigDecimal.valueOf(o.rows().size()));
                for (long n : new long[]{o.totalCnt(), o.rows().size()}) kinds.computeIfAbsent(number(String.valueOf(n)), z -> new HashSet<>()).add("수");
                add(o.asOf().toString());
                collect(o.summary());
                collect(o.conditions());   // 기간처럼 실제로 적용한 조건도 말할 수 있다 (E11)
                days(o.conditions().get("from"), o.conditions().get("to"));
                o.rows().forEach(this::collect);
                // "결재 대기가 1건": 상태마다 센 수도 조회한 것이다
                if (!o.truncated()) o.rows().stream().map(r -> r.get("approvalStatus") != null ? r.get("approvalStatus") : r.get("status")).filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.groupingBy(x -> x, java.util.stream.Collectors.counting())).values().forEach(n -> {
                    numbers.add(BigDecimal.valueOf(n));
                    kinds.computeIfAbsent(number(String.valueOf(n)), z -> new HashSet<>()).add("수");
                });
            }
            asked.removeAll(numbers);
            typed = facts;
        }

        /** 관리자 답에서만: 수가 든 칸의 갈래. 할인율 60을 "60장"이라고 하거나 재고 3을 "3%"라고 하지 않게 한다 (STB-156 셋째 판) */
        private boolean typed;
        private final Map<BigDecimal, Set<String>> kinds = new java.util.HashMap<>();
        private static final Pattern UNIT = Pattern.compile("([0-9][0-9,]*(?:[.][0-9]+)?) ?(%|퍼센트|프로(?![가-힣])|원|장|개(?!월)|건|명|벌|켤레)");

        private static String kind(String key) {
            return key.matches(".*(?:Rt|Rate|Ratio|Pct|Percent)$") ? "%" : key.matches(".*(?:Amt|Price|netSales|NetSales|Amount)$") ? "원" : key.matches(".*(?:Qty|Cnt|count|Count)$") ? "수" : "";
        }

        /** 단위와 칸의 갈래가 어긋나는 수가 있는가. 갈래를 모르는 칸에도 있는 수는 막지 않는다 */
        private boolean mistyped(String s) {
            if (!typed) return false;
            Matcher m = UNIT.matcher(s);
            while (m.find()) {
                Set<String> k = kinds.get(number(m.group(1)));
                String u = m.group(2).startsWith("원") ? "원" : m.group(2).matches("%|퍼센트|프로") ? "%" : "수";
                if (k != null && !k.contains("") && !k.contains(u)) return true;
            }
            return false;
        }

        private static final Pattern QUOTED = Pattern.compile("질문(?:에 적힌|에 적으신|의|에 나온) (?:수(?:인|는)? )?([0-9][0-9,.]*[0-9]|[0-9])(?:장|개|건|벌|명|원|%|위|일)?");

        /** 송장번호처럼 줄표로 이은 번호와 쉼표 없는 긴 번호. 세거나 잰 수가 아니다 */
        private static final Pattern LONG_NO = Pattern.compile("(?<![0-9])[0-9]{2,}(?:-[0-9]{2,})+(?![0-9])|(?<![0-9,.])[0-9]{9,}(?![0-9,.]*[0-9]| ?(?:장|개|건|벌|명|원|%))");

        /** 질문이나 자료에 똑같이 있는 긴 번호를 지운 글. 없는 번호는 남아 아래의 수 검사에 걸린다 */
        private String knownNo(String s) { return LONG_NO.matcher(s).replaceAll(x -> longNos.contains(x.group()) ? " " : x.group()); }

        /** 이 문장이 질문에만 있는 수를 사실처럼 말하면 그 수, 아니면 null. "질문에 적힌 987장"처럼 누구의 수인지 밝힌 것은 된다 */
        String echoed(String s) {
            String rest = CODE.matcher(LIST_MARK.matcher(Amounts.spelledOut(s)).replaceAll("")).replaceAll(" ");
            for (Pattern p : List.of(ISO_DATE, DATE, CLOCK)) rest = p.matcher(rest).replaceAll(" ");
            rest = knownNo(rest);
            if (!rest.matches("(?s).*(?:맞|확인|사실|실제|충분|넉넉).*")) rest = QUOTED.matcher(rest).replaceAll(" ");
            Matcher m = NUMBER.matcher(rest);
            while (m.find()) if (asked.contains(number(m.group()))) return m.group() + rest.substring(m.end()).replaceAll("(?s)^ ?((?:장|개|건|벌|명|원|%|위|일|배)?).*", "$1");
            return null;
        }

        private String quoted(String s) { return QUOTED.matcher(s).replaceAll(r -> asked.contains(number(r.group(1))) ? " " : Matcher.quoteReplacement(r.group())); }

        /** "7일 동안"처럼 기간의 날수. 날짜로 읽을 수 없으면 건너뛴다 */
        private void days(Object from, Object to) {
            if (from == null || to == null) return;
            try {
                numbers.add(BigDecimal.valueOf(ChronoUnit.DAYS.between(LocalDate.parse(from.toString()), LocalDate.parse(to.toString())) + 1));
            } catch (DateTimeParseException e) {
                // 날짜가 아닌 조건
            }
        }

        private void collect(Object v) {
            if (v instanceof Map<?, ?> m) m.forEach((k, x) -> {
                if (x instanceof Number n) kinds.computeIfAbsent(number(new BigDecimal(n.toString()).abs().toPlainString()), z -> new HashSet<>()).add(kind(k.toString()));
                if (x instanceof String s) byField.computeIfAbsent(k.toString(), n -> new HashSet<>()).add(s);
                collect(x);
            });
            else if (v instanceof Collection<?> c) c.forEach(this::collect);
            else if (v != null) add(v instanceof BigDecimal d ? d.toPlainString() : v instanceof String t ? ShopTalk.digits(t) : v.toString());
        }

        private void add(String given) {
            LEFT_ALIAS.matcher(given).results().forEach(x -> codes.add(x.group()));   // 자료에 원래 있던 글은 쓸 수 있다
            String s = Amounts.spelledOut(given);
            String rest = ISO_DATE.matcher(s).replaceAll(m -> date(m.group(1), m.group(2), m.group(3)));
            rest = DATE.matcher(rest).replaceAll(m -> date(m.group(1), m.group(2), m.group(3)));
            rest = CLOCK.matcher(rest).replaceAll(m -> { clocks.add(clock(m.group(1), m.group(2))); return " "; });
            rest = MONTH.matcher(rest).replaceAll(m -> { months.add(Integer.valueOf(m.group(1))); return " "; });
            Matcher m = CODE.matcher(rest);
            while (m.find()) codes.add(m.group());
            // 요청 번호 같은 긴 번호의 숫자는 업무 수치가 아니다. S250 같은 짧은 이름의 숫자는 쓸 수 있다
            m = NUMBER.matcher(CODE.matcher(rest).replaceAll(c -> c.group().length() >= 8 ? " " : c.group()));
            LONG_NO.matcher(s).results().forEach(x -> longNos.add(x.group()));
            while (m.find()) numbers.add(number(m.group()));
        }

        private String date(String y, String m, String d) {
            if (y != null) {
                dates.add(y + "-" + two(m) + "-" + two(d));
                years.add(Integer.valueOf(y));
            }
            dates.add(two(m) + "-" + two(d));
            months.add(Integer.valueOf(m));
            days.add(Integer.valueOf(d));
            return " ";
        }

        private static String two(String n) { return n.length() == 1 ? "0" + n : n; }

        private static String clock(String h, String m) { return two(h) + ":" + m; }

        boolean has(String field, String value) { return byField.getOrDefault(field, Set.of()).contains(value); }

        boolean text(String s) {
            s = typed ? NumberWords.digits(s) : ShopTalk.digits(s);
            if (general && (PERSONAL.matcher(s).find() || advises(s))) return false;
            if (LEFT_ALIAS.matcher(s).results().anyMatch(x -> !codes.contains(x.group()))) return false;
            if (mistyped(Amounts.spelledOut(s))) return false;
            String rest = quoted(LIST_MARK.matcher(Amounts.spelledOut(s)).replaceAll(""));   // "169만 원" = 1,690,000 (AI-111 C)
            for (Pattern p : List.of(ISO_DATE, DATE)) {   // 날짜를 다 적었으면 자료에 있는 날이어야 한다
                Matcher d = p.matcher(rest);
                while (d.find()) if (!dates.contains((d.group(1) == null ? "" : d.group(1) + "-") + two(d.group(2)) + "-" + two(d.group(3)))) return false;
                rest = d.replaceAll(" ");
            }
            rest = knownNo(rest);
            Matcher c = CLOCK.matcher(rest);
            while (c.find()) if (!clocks.contains(clock(c.group(1), c.group(2)))) return false;
            rest = c.replaceAll(" ");
            // 일부만 적은 날짜: 자료의 날짜와 맞으면 지우고, 아니면 아래에서 보통 숫자로 본다
            rest = SHORT_DATE.matcher(rest).replaceAll(x -> dates.contains(two(x.group(1)) + "-" + two(x.group(2))) ? " " : x.group());
            rest = HOUR.matcher(rest).replaceAll(x -> known(x.group(1), Integer.parseInt(x.group(2)), x.group(3)) ? " " : x.group());
            rest = YEAR.matcher(rest).replaceAll(x -> years.contains(Integer.valueOf(x.group(1))) ? " " : x.group());
            rest = MONTH.matcher(rest).replaceAll(x -> months.contains(Integer.valueOf(x.group(1))) ? " " : x.group());
            rest = DAY.matcher(rest).replaceAll(x -> days.contains(Integer.valueOf(x.group(1))) ? " " : x.group());
            Matcher m = CODE.matcher(rest);
            while (m.find()) if (!codes.contains(m.group())) return false;
            m = NUMBER.matcher(CODE.matcher(rest).replaceAll(" "));
            while (m.find()) if (!numbers.contains(number(m.group()))) return false;
            return true;
        }

        /** "오후 2시", "14시", "10시 41분" */
        private boolean known(String half, int hour, String minute) {
            int h = "오후".equals(half) && hour < 12 ? hour + 12 : "오전".equals(half) && hour == 12 ? 0 : hour;
            return clocks.stream().anyMatch(k -> Integer.parseInt(k.substring(0, 2)) == h && (minute == null || Integer.parseInt(k.substring(3)) == Integer.parseInt(minute)));
        }

        /** 1,000 = 1000 = 1000.0, 07 = 7 */
        private static BigDecimal number(String s) {
            BigDecimal d = new BigDecimal(s.replace(",", "")).stripTrailingZeros();
            return d.scale() < 0 ? d.setScale(0) : d;
        }
    }
}
