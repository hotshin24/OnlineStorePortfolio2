package com.shop.ai.answer;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.shop.ai.search.BagPick;
import com.shop.ai.search.SearchAnswer.Choices;
import com.shop.ai.search.SearchAnswer.Search;

import java.util.List;

/** 화면에 주는 답 (교차검토 3-1). 표의 값, 링크, 출처는 서버가 채운 것이고 모델이 쓴 값이 아니다 */
public record AiAnswer(String text, List<Table> tables, List<Link> links, List<String> checkPoints, List<Draft> drafts,
                       List<Product> products, List<Source> sources, List<String> missingParts,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Search search, @JsonInclude(JsonInclude.Include.NON_NULL) Choices choices,
                       @JsonInclude(JsonInclude.Include.NON_NULL) List<Action> actions, @JsonInclude(JsonInclude.Include.NON_NULL) BagPick.Pending pending,
                       @JsonInclude(JsonInclude.Include.NON_NULL) ImageFeatures imageFeatures,
                       @JsonInclude(JsonInclude.Include.NON_NULL) com.shop.ai.outfit.OutfitState outfit, @JsonInclude(JsonInclude.Include.NON_NULL) Meeting meeting,
                       @JsonInclude(JsonInclude.Include.NON_NULL) List<AiPhrases.Pick> picks, @JsonInclude(JsonInclude.Include.NON_NULL) Execution execution) {

    /**
     * 이 답이 업무를 바꾸었는지, 무엇을 조회하지 못했는지 (STB-156). 모두 서버가 도구 호출과 조회한 줄에서 만든다: 모델의 글을 옮기지 않는다.
     * 지금의 도우미는 읽기만 하므로 바꾼 자료는 언제나 없다. COMPLETED는 조회한 기록에 이미 끝나 있던 남의 일을 말한다.
     *
     * @param state   NOT_EXECUTED 조회만 함, FAILED 하나도 조회하지 못함, PARTIAL 일부를 조회하지 못함, AWAITING_APPROVAL 사람의 결정이 남음, COMPLETED 조회한 기록이 모두 끝난 일
     * @param missed  조회하지 못한 자료와 까닭
     * @param records 답이 고른 줄 가운데 결정을 기다리거나 끝난 것
     */
    public record Execution(String state, String text, List<String> missed, List<Done> records) {}

    /** @param state AWAITING_APPROVAL 또는 COMPLETED @param what 번호 @param status 자료에 적힌 상태 @param path 그 기록의 화면, 볼 수 없으면 null */
    public record Done(String state, String what, String status, @JsonInclude(JsonInclude.Include.NON_NULL) String path) {}

    public AiAnswer withExecution(Execution e) { return new AiAnswer(text, tables, links, checkPoints, drafts, products, sources, missingParts, search, choices, actions, pending, imageFeatures, outfit, meeting, picks, e); }


    public AiAnswer withOutfit(com.shop.ai.outfit.OutfitState o) { return new AiAnswer(text, tables, links, checkPoints, drafts, products, sources, missingParts, search, choices, actions, pending, imageFeatures, o, meeting, picks, execution); }

    /** 모델이 고른 항목 (AI-141 B). text는 그 항목으로 서버가 쓴 문장이고, 고른 것은 맞게 골랐는지 재려고 함께 둔다 */
    public AiAnswer withMeeting(Meeting m) { return new AiAnswer(text, tables, links, checkPoints, drafts, products, sources, missingParts, search, choices, actions, pending, imageFeatures, outfit, m, picks, execution); }

    public AiAnswer withPicks(List<AiPhrases.Pick> p) { return new AiAnswer(text, tables, links, checkPoints, drafts, products, sources, missingParts, search, choices, actions, pending, imageFeatures, outfit, meeting, p, execution); }

    /** 운영 회의실의 보고서 */
    public AiAnswer(String text, List<Table> tables, List<Link> links, List<String> checkPoints, List<Draft> drafts, List<Product> products, List<Source> sources, List<String> missingParts, Search search, Choices choices, Meeting meeting) {
        this(text, tables, links, checkPoints, drafts, products, sources, missingParts, search, choices, null, null, null, null, meeting, null, null);
    }

    public AiAnswer(String text, List<Table> tables, List<Link> links, List<String> checkPoints, List<Draft> drafts, List<Product> products, List<Source> sources, List<String> missingParts, Search search, Choices choices) {
        this(text, tables, links, checkPoints, drafts, products, sources, missingParts, search, choices, null);
    }

    /** 상품 찾기가 아닌 답 */
    public AiAnswer(String text, List<Table> tables, List<Link> links, List<String> checkPoints, List<Draft> drafts, List<Product> products, List<Source> sources, List<String> missingParts) {
        this(text, tables, links, checkPoints, drafts, products, sources, missingParts, null, null, null);
    }

    /** @param rowPaths 줄마다 그 건의 상세 화면 주소 (AI-123). 서버가 번호로 만든다. 열 화면이 없는 줄은 null이고, 하나도 없으면 칸을 두지 않는다 */
    public record Table(String title, List<String> columns, List<List<String>> rows, @JsonInclude(JsonInclude.Include.NON_NULL) List<String> rowPaths, @JsonInclude(JsonInclude.Include.NON_NULL) String note) {
        public Table(String title, List<String> columns, List<List<String>> rows) { this(title, columns, rows, null, null); }

        /** note = "조회 20건 중 5건 표시". 조회한 것을 다 보이면 null */
        public Table(String title, List<String> columns, List<List<String>> rows, List<String> rowPaths) { this(title, columns, rows, rowPaths, null); }
    }

    /** 고객 사진에서 AI가 읽은 옷의 생김새 (이미지 검색). 종류와 컬러로만 찾고, 핏과 무늬는 화면에 보이기만 한다 */
    public record ImageFeatures(String type, String color, String fit, String pattern) {}


    public record Link(String label, String path) {}

    /** @param toCheck 등록된 사실에 없어 사람이 확인할 말, 없으면 null. 초안은 그대로 보이고 넣을지는 사람이 정한다 (상품등록-1) */
    public record Draft(String field, String label, String value, @JsonInclude(JsonInclude.Include.NON_NULL) List<String> toCheck) {
        public Draft(String field, String label, String value) { this(field, label, value, null); }
    }

    /** 저장하는 것은 품번, 까닭, 조건에 맞은 컬러 코드뿐. 화면에 줄 때 지금의 상품 카드로 바꾼다 */
    public record Product(String styleNo, String why, @JsonInclude(JsonInclude.Include.NON_NULL) String colorCd) {
        public Product(String styleNo, String why) { this(styleNo, why, null); }
    }

    /**
     * 운영 회의실의 종합 보고서에만 (켜기-회의 A). 모두 서버가 조회 결과에서 만든 것이다
     * @param conflicts   판단이 갈리는 상품
     * @param notCompared 자료가 모자라 견주지 못한 것과 까닭. 비었다고 갈등이 없다는 뜻이 아니다
     * @param basis       부분마다 무엇을 기준으로 읽었는지
     * @param compared    견줄 자료가 두 가지 이상 있어 교차 분석을 했는가. 거짓이면 "갈린 판단이 없다"고 할 수 없다
     * @param order       결과를 낸 도우미의 코드, 보일 차례 (AI-142 B)
     */
    public record Meeting(List<Conflict> conflicts, List<String> notCompared, List<Basis> basis, List<String> order, @JsonInclude(JsonInclude.Include.NON_NULL) AskedPeriod asked, @JsonInclude(JsonInclude.Include.NON_NULL) SystemCheck systemCheck, @JsonInclude(JsonInclude.Include.NON_NULL) Boolean compared, @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Ranking> rankings,
                          @JsonInclude(JsonInclude.Include.NON_NULL) Subject subject, @JsonInclude(JsonInclude.Include.NON_NULL) Ask ask, @JsonInclude(JsonInclude.Include.NON_EMPTY) List<ProductFacts> products, @JsonInclude(JsonInclude.Include.NON_NULL) String compareText,
                          @JsonInclude(JsonInclude.Include.NON_EMPTY) List<KeyLine> keyLines) {
        public Meeting(List<Conflict> conflicts, List<String> notCompared, List<Basis> basis, List<String> order, AskedPeriod asked, SystemCheck systemCheck, Boolean compared, List<Ranking> rankings, Subject subject, Ask ask, List<ProductFacts> products, String compareText) {
            this(conflicts, notCompared, basis, order, asked, systemCheck, compared, rankings, subject, ask, products, compareText, List.of());
        }

        public Meeting withKeyLines(List<KeyLine> l) { return new Meeting(conflicts, notCompared, basis, order, asked, systemCheck, compared, rankings, subject, ask, products, compareText, l); }

        public Meeting(List<Conflict> conflicts, List<String> notCompared, List<Basis> basis, List<String> order) { this(conflicts, notCompared, basis, order, null, null, null, List.of(), null, null, List.of(), null); }
    }

    /** 도우미마다 확인한 핵심 값 한 줄. 서버가 조회한 값으로 쓴다. 상품의 결론이 없는 회의의 종합이 먼저 보이고 읽는다 (HX-49). 도우미의 답에는 자기 것 하나 */
    public record KeyLine(String agent, String text) {}

    /** 질문에 적힌 기간. 서버가 질문의 글에서 읽는다. matched = 기간으로 집계한 조회가 모두 이 기간인가, 집계한 조회가 없으면 null */
    public record AskedPeriod(String label, String from, String to, @JsonInclude(JsonInclude.Include.NON_NULL) Boolean matched) {}

    /**
     * 오늘의 매일 검증과 재고 대사. 도우미가 고른 줄이 아니라 서버가 작업마다 오늘의 마지막 실행을 읽어 센다.
     * @param finished   검사 작업이 모두 오늘 끝까지 돌았는가. 검사 결과의 정상 여부는 violatedCnt와 unverifiedCnt를 따로 확인한다
     * @param jobCnt     검사 작업의 수
     * @param doneCnt    오늘 끝까지 돈 작업의 수
     * @param violatedCnt 위반이 나온 검사의 수 (끝난 작업의 합계)
     */
    public record SystemCheck(boolean finished, int jobCnt, int doneCnt, long violatedCnt, long unverifiedCnt, String readAt) {}

    /** @param styleNm 상품 이름 @param unit 세는 말: 옷은 장, 신발은 켤레, 그 밖은 개 */
    public record Conflict(String styleNo, String pair, List<Side> sides, @JsonInclude(JsonInclude.Include.NON_NULL) String styleNm, @JsonInclude(JsonInclude.Include.NON_NULL) String unit) {
        public Conflict(String styleNo, String pair, List<Side> sides) { this(styleNo, pair, sides, null, null); }
    }

    /**
     * 값은 종류마다 이름이 다른 칸에 하나만 들어 있다: 화면이 글을 풀어 읽지 않게 한다.
     * @param stock     재고의 짝에만. 옵션 하나의 수가 상품 전체의 수로 읽히지 않게 둘을 따로 준다
     * @param discounts 결재를 기다리는 요청마다의 할인율과 한도
     * @param ranks     조회한 기간마다의 판매 순위
     */
    public record Side(String agent, String fact, @JsonInclude(JsonInclude.Include.NON_NULL) Stock stock, @JsonInclude(JsonInclude.Include.NON_NULL) List<Discount> discounts, @JsonInclude(JsonInclude.Include.NON_NULL) List<Rank> ranks) {
        public Side(String agent, String fact) { this(agent, fact, null, null, null); }
    }

    /** @param limitRt 요청할 때의 할인 한도. 요청 상세를 읽었을 때만, 아니면 null @param styleCnt 요청의 상품이 여럿이면 rate는 그 가운데 가장 큰 할인율이다 */
    public record Discount(String requestNo, String status, @JsonInclude(JsonInclude.Include.NON_NULL) java.math.BigDecimal maxDiscountRt, @JsonInclude(JsonInclude.Include.NON_NULL) java.math.BigDecimal limitRt, @JsonInclude(JsonInclude.Include.NON_NULL) Boolean overLimit,
                           @JsonInclude(JsonInclude.Include.NON_NULL) Long styleCnt, String readAt) {}

    /** 이 회차가 본 범위. scope: REQUEST = 요청이나 상품을 정해서, ALL = 전체. 다음 회차가 이어받는다 */
    public record Subject(String scope, List<String> requestNos, List<String> styleNos) {}

    /** 어느 요청을 볼지 되묻는 답. 관리자가 고르면 그 번호를 다음 질문에 적는다 @param totalCnt 결재를 기다리는 요청 모두의 수 */
    public record Ask(String question, long totalCnt, List<Waiting> requests) {}

    public record Waiting(String requestNo, String styleNo, @JsonInclude(JsonInclude.Include.NON_NULL) String styleNm, @JsonInclude(JsonInclude.Include.NON_NULL) Long styleCnt, @JsonInclude(JsonInclude.Include.NON_NULL) java.math.BigDecimal maxDiscountRt, @JsonInclude(JsonInclude.Include.NON_NULL) String requestedAt) {}

    /** 이 회차에 상품마다 돌아온 값. 종류마다 이름이 있고 없으면 읽지 않은 것이다 @param conclusion 서버가 이번 값과 앞 회차의 값으로 쓴 결론 */
    public record ProductFacts(String styleNo, @JsonInclude(JsonInclude.Include.NON_NULL) String styleNm, String unit, @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Discount> discounts, @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Rank> ranks,
                               @JsonInclude(JsonInclude.Include.NON_NULL) Stock stock, @JsonInclude(JsonInclude.Include.NON_NULL) String conclusion) {
        /** 정한 요청이 더는 기다리지 않는다는 말을 앞에 두고, 할인을 결정하라는 말은 뺀다 */
        public ProductFacts noticed(String notice, String decide) { return new ProductFacts(styleNo, styleNm, unit, discounts, ranks, stock, (notice + (conclusion == null ? "" : " " + conclusion.replace(decide, ""))).strip()); }
    }

    /** 조회한 기간의 상품 판매 순위 앞의 다섯 줄. 도우미가 표에 고른 줄이 아니라 조회한 줄이다 */
    public record Ranking(@JsonInclude(JsonInclude.Include.NON_NULL) String from, @JsonInclude(JsonInclude.Include.NON_NULL) String to, String readAt, List<Ranked> rows) {}

    public record Ranked(long rank, String styleNo, @JsonInclude(JsonInclude.Include.NON_NULL) String name, @JsonInclude(JsonInclude.Include.NON_NULL) Long soldQty, @JsonInclude(JsonInclude.Include.NON_NULL) Long salesAmt) {}

    public record Rank(long rank, @JsonInclude(JsonInclude.Include.NON_NULL) Long soldQty, @JsonInclude(JsonInclude.Include.NON_NULL) Long salesAmt, @JsonInclude(JsonInclude.Include.NON_NULL) String from, @JsonInclude(JsonInclude.Include.NON_NULL) String to, String readAt) {}

    /**
     * 모든 창고를 더한 주문 가능 재고.
     * @param options  적은 옵션(색상과 사이즈)마다의 수, 적은 것부터
     * @param totalQty 상품의 모든 옵션을 더한 수
     * @param optionCnt 상품의 옵션 수
     */
    public record Stock(List<Option> options, long totalQty, int optionCnt, String readAt) {}

    public record Option(String color, String size, long qty) {}

    public record Basis(String agent, String what, String period, String scope, String readAt, boolean whole) {}

    public record Source(String label, String path, String readAt) {}

    /**
     * 화면이 할 동작 (음성 쇼핑). 주문, 결제, 동의, 주소 입력은 없다. 값은 서버가 채운다.
     *
     * @param needs 담기에서 고객이 말하거나 고른 것으로 확인하지 못한 것. 비어 있지 않으면 화면이 바로 담지 않고 단추로 묻는다 (AI-100 A)
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Action(String type, String styleNo, String colorCd, Long skuId, Integer qty, List<String> needs) {}
}
