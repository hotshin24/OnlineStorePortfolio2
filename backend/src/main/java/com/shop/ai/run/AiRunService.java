package com.shop.ai.run;

import com.shop.admin.service.AdminAuthorization;
import com.shop.ai.agent.AiCatalog;
import com.shop.ai.agent.AiDefinition;
import com.shop.ai.answer.AiAnswer;
import com.shop.ai.engine.AiRejectedException;
import com.shop.ai.model.AiImage;
import com.shop.ai.run.AiRows.Conversation;
import com.shop.ai.run.AiRows.Run;
import com.shop.ai.tool.AiSubject;
import com.shop.ai.search.BagPick;
import com.shop.ai.tool.AiTool;
import com.shop.common.crypto.FieldCipher;
import com.shop.common.crypto.Hasher;
import com.shop.common.code.PolicyKey;
import com.shop.common.code.PolicyValues;
import com.shop.common.persistence.NamedLock;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.member.service.MemberGuard;
import com.shop.member.service.MemberLockSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.shop.product.service.ProductQueryService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * AI 실행 접수·조회·취소 (AI-75 B, AI-77 B, AI-83, AI-85 B).
 * 접수는 한 줄로 선다: 앱 안의 잠금으로 먼저 줄을 세워 DB 연결을 잡고 기다리는 요청을 하나로 줄이고, 서버가 여럿이면 이름 잠금이 막는다.
 */
@Service
public class AiRunService {

    private static final Logger log = LoggerFactory.getLogger(AiRunService.class);
    private static final int MAX_QUESTION = 1_000;
    /** 이어 묻기에 함께 보낼 앞선 질문과 답의 수, 답 하나의 길이, 이어 물을 수 있는 시간 [초안] */
    private static final int PREVIOUS_TURNS = 3, ALL_TURNS = 500, PREVIOUS_ANSWER = 1_000;
    private static final Duration CONVERSATION = Duration.ofMinutes(30);
    private static final DateTimeFormatter NOW = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    /** 화면이 준 번호가 가리키는 행. 여기 없는 화면은 번호를 질문 앞에만 붙이고 행으로 적지 않는다 */
    private static final Map<String, String> TARGET_TABLES = Map.of("BATCH_RUN", "SYS_BATCH_RUN");

    /** 번호를 함께 보내는 화면과 그 번호의 모양. 여기 없는 화면은 번호를 받지 않는다 (IM-1030) */
    private static final String STYLE_NO = com.shop.ai.search.SearchState.STYLE_NO.pattern(), DATE = "20[0-9]{2}-[0-9]{2}-[0-9]{2}", CHANNEL = "(~(PC|MOBILE_WEB|APP))?";
    private static final Map<String, String> TARGET_SHAPES = Map.of("PRODUCT_DETAIL", STYLE_NO, "STYLE_DETAIL", STYLE_NO, "VOICE_PRODUCT", STYLE_NO,
            "PRICE_REQUEST", "PCR-[0-9]{8}-[0-9]{3}", "BATCH_RUN", "[1-9][0-9]{0,8}", "SALES_STAT", DATE + "~" + DATE + CHANNEL,
            "PRODUCT_STAT", DATE + "~" + DATE + "(~(STYLE|SKU|CATEGORY|BRAND))?", "MEMBER_STAT", DATE + "~" + DATE + CHANNEL, "SIMULATOR", "(" + STYLE_NO + "~)?" + DATE + "~" + DATE);

    /** 번호가 고객이 보고 있는 상품인 화면 */
    private static final java.util.Set<String> PRODUCT_SCREENS = java.util.Set.of("PRODUCT_DETAIL", "VOICE_PRODUCT");

    /** 지금 보고 있는 화면. 질문 앞에 붙어 모델에 가므로 정해진 모양만 받는다: 화면 이름은 영문 대문자와 _, 번호는 화면마다 정한 모양 */
    public record Context(String screenCd, String targetNo) {
        boolean valid() {
            if (screenCd == null) return targetNo == null;
            if (!screenCd.matches("[A-Z][A-Z_]{0,49}")) return false;
            return targetNo == null || TARGET_SHAPES.containsKey(screenCd) && targetNo.matches(TARGET_SHAPES.get(screenCd));
        }
    }

    /**
     * @param image      사진 한 장(Base64). 저장하지 않고, 받는 도우미가 정해져 있다
     * @param imageSendConfirmed 고객이 이 사진을 AI 업체에 보내는 데 이번에 동의했는지. 사진마다 받는다
     * @param stateToken 서버가 준 대화 상태 (더 보기나 정렬을 한 뒤 새로 물을 때)
     * @param choice     답의 선택 단추를 눌렀을 때. 이때 question은 비운다: 글은 서버가 저장해 둔 단추에서 읽는다
     * @param selected   화면에서 고른 상품. 이 대화의 마지막 답에 보인 것만
     */
    public record Start(String agentCd, String conversationNo, String question, Context context, String image, String stateToken, Choice choice, Selected selected, Boolean imageSendConfirmed) {
        public Start(String agentCd, String conversationNo, String question, Context context, String image, String stateToken, Choice choice, Selected selected) { this(agentCd, conversationNo, question, context, image, stateToken, choice, selected, null); }

        public Start(String agentCd, String conversationNo, String question, Context context) { this(agentCd, conversationNo, question, context, null, null, null, null); }

        public Start(String agentCd, String conversationNo, String question, Context context, String image) { this(agentCd, conversationNo, question, context, image, null, null, null); }

        /** 앞선 답에 이어진 것이 있는가 */
        boolean follows() { return stateToken != null || choice != null || selected != null; }

        /** 사진이 오류 글이나 기록에 나오지 않게 */
        @Override public String toString() { return "Start[" + agentCd + "]"; }
    }

    public record Choice(String runNo, int optionNo) {}

    public record Selected(String runNo, long skuId) {}

    public record Accepted(Map<String, Object> run, boolean created) {}

    public record Agent(String agentCd, String agentNm, List<String> examples) {}

    private final AiEngine engine;
    private final ProductQueryService products;
    private final AiVersionService versions;
    private final AiMapper mapper;
    private final AiProperties props;
    private final AdminAuthorization authz;
    private final NamedLock names;
    private final PolicyValues policies;
    private final MemberLockSupport memberLocks;
    private final MemberGuard members;
    private final FieldCipher cipher;
    private final Hasher hasher;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final List<AiConversationState> states;
    private final AiAnswerAccess access;
    private final ReentrantLock line = new ReentrantLock(true);
    /**
     * 업체 지출 한도에 걸린 실행이 없음을 마지막으로 확인한 접수 시각. 서버를 켠 뒤 첫 접수만 전체를 보고, 다음부터는 그 하루 전부터 접수된 것만 본다
     * (실행은 하루를 넘겨 돌지 않는다). 찾으면 이 값을 옮기지 않으므로 풀 때까지 계속 막는다. line을 쥔 채로만 읽고 쓴다
     */
    private LocalDateTime spendCheckedAt;

    public AiRunService(AiEngine engine, ProductQueryService products, AiVersionService versions, AiMapper mapper, AiProperties props, AdminAuthorization authz, NamedLock names, MemberLockSupport memberLocks, MemberGuard members, PolicyValues policies,
                        FieldCipher cipher, Hasher hasher, PlatformTransactionManager tx, Clock clock, ObjectProvider<AiConversationState> states) {
        this.engine = engine;
        this.products = products;
        this.versions = versions;
        this.mapper = mapper;
        this.props = props.closed(engine.definitions().keySet());
        this.authz = authz;
        this.names = names;
        this.policies = policies;
        this.memberLocks = memberLocks;
        this.members = members;
        this.cipher = cipher;
        this.hasher = hasher;
        this.tx = new TransactionTemplate(tx);
        this.clock = clock;
        this.access = new AiAnswerAccess(mapper, authz, engine.definitions());
        this.states = states.orderedStream().toList();
    }

    /** 서버의 설정이 새 요청을 막는 까닭. 접수, 도우미 목록, 운영 상태 조회(ai/services)가 함께 읽는다 */
    public enum Stop {
        /** 1:1을 숨긴 도우미 (관리자글-1 A) */ HIDDEN,
        /** 사진 검색을 닫아 둠 */ PHOTO_CLOSED,
        /** 실제 업체로 사진을 보내지 않음 */ PHOTO_NOT_EXTERNAL,
        /** 실제 모델을 고객에게 아직 열지 않음 */ CUSTOMER_CLOSED
    }

    /** 요청의 어떤 값으로도 바꿀 수 없다. 비어 있어야 받는다 */
    static java.util.Set<Stop> stops(AiProperties props, AiDefinition d) {
        java.util.Set<Stop> out = java.util.EnumSet.noneOf(Stop.class);
        if (props.hiddenChats().contains(d.code())) out.add(Stop.HIDDEN);
        if (d.image() && !props.photoOpen()) out.add(Stop.PHOTO_CLOSED);
        if (photoLocked(d, props.photoExternalEnabled())) out.add(Stop.PHOTO_NOT_EXTERNAL);
        if (closed(d.forAdmin(), d.vendor(), props.openToCustomers())) out.add(Stop.CUSTOMER_CLOSED);
        return out;
    }

    static boolean closed(boolean forAdmin, String vendor, boolean open) { return !forAdmin && !"FAKE".equals(vendor) && !open; }

    private static boolean personal(String text) { return com.shop.ai.engine.AiBodyText.measured(text) || com.shop.ai.engine.AiBodyText.named(text); }

    /** 저장한 질문에서 사람이 본 글만 본다. 단추에 딸린 실행 번호는 무작위라 숫자가 치수로 읽힐 수 있다 (100번에 두 번쯤 앞 답을 버리던 까닭) */
    static boolean askedPersonal(String saved) { return personal(AiAsked.read(saved).text()); }

    /** 지금 쓸 수 있는 도우미: 사용 중인 설정이 있고, 도구를 하나라도 쓸 권한이 있는 것 */
    public List<Agent> agents(AiSubject subject) {
        return engine.definitions().values().stream().filter(d -> allowed(subject, d) && stops(props, d).isEmpty() && versions.usable(d) != null).map(d -> new Agent(d.code(), d.name(), d.examples())).toList();
    }

    /** 사진 도우미가 실제 업체에 이어져 있고 사진을 보내도 된다는 설정이 없다 */
    static boolean photoLocked(AiDefinition d, boolean externalEnabled) { return d.image() && !d.vendor().equals("FAKE") && !externalEnabled; }

    private boolean allowed(AiSubject subject, AiDefinition d) {
        if (d.forAdmin() != subject instanceof AiSubject.Admin) return false;
        if (!(subject instanceof AiSubject.Admin a)) return true;
        return !java.util.Collections.disjoint(d.startPermissions(), authz.permissions(a.adminUserId()));
    }

    public Accepted accept(AiSubject subject, SalesChannel channel, String key, Start req) {
        AiDefinition d = req.agentCd() == null ? null : engine.definitions().get(req.agentCd());
        if (d != null && d.noFreeText()) throw invalid("This assistant doesn't take typed questions.");   // 저장하고 예약하기 전에
        return accepted(subject, channel, key, req);
    }

    /**
     * 정해 둔 물음 하나로 시작한다. 받는 것은 품번과 단추 이름뿐이고 둘 다 우리가 아는 값이어야 한다. 앞선 대화와 이어지지 않는다 (치수-한계 B).
     * 거절할 때 받은 글을 되적지 않는다
     */
    public Accepted ask(AiSubject subject, SalesChannel channel, String key, String agentCd, String styleNo, String topic) {
        AiDefinition d = engine.definitions().get(agentCd);
        if (d == null) throw unavailable();
        String question = d.topics().get(topic);
        if (question == null || !styleNo.matches(STYLE_NO) || products.cards(channel, List.of(styleNo)).isEmpty()) throw invalid("Please choose one of the questions.");
        return accepted(subject, channel, key, new Start(agentCd, null, question, new Context("PRODUCT_DETAIL", styleNo)));
    }

    private Accepted accepted(AiSubject subject, SalesChannel channel, String key, Start req) {
        if (key == null || !key.matches("[A-Za-z0-9_-]{8,64}")) throw invalid("요청 키(Idempotency-Key)는 영문, 숫자, -, _ 8~64자입니다.");
        String text = req.question() == null ? "" : req.question().strip();
        String question = text.isEmpty() && req.image() != null ? "(photo)" : text;   // 사진만 보낸 질문도 받는다
        if (req.follows() && !(subject instanceof AiSubject.Member)) throw invalid("이 도우미에서 쓸 수 없는 값입니다.");
        if (req.choice() != null && (!question.isEmpty() || req.selected() != null)) throw invalid("Please choose an option or type a question, not both.");
        if (!AiAsked.clean(question)) throw invalid("질문에 쓸 수 없는 문자가 있습니다.");
        if (question.isEmpty() && req.choice() == null || question.length() > MAX_QUESTION) throw invalid("질문은 1~" + MAX_QUESTION + "자로 적어 주세요.");
        Context c = req.context() == null ? new Context(null, null) : req.context();
        if (!c.valid()) throw invalid("화면 값이 맞지 않습니다.");
        AiDefinition def = engine.definitions().get(req.agentCd());
        if (def == null) throw unavailable();
        if (!allowed(subject, def)) throw new BusinessException(ErrorCode.AI_NOT_ALLOWED, "이 도우미를 쓸 권한이 없습니다.");
        if (!stops(props, def).isEmpty()) throw unavailable();   // 사진을 읽기 전에 막는다
        if (def.review() && (c.targetNo() == null || !c.targetNo().matches("[A-Z0-9]{8,12}"))) throw invalid("상품 상세 화면에서 시작해 주세요.");
        // 저장하고 보내기 전에 (AI-80, IM-1028, IM-1030)
        if (subject instanceof AiSubject.Member && AiLongNumber.in(question)) throw invalid("For your safety, please don't share card, phone or account numbers here.");
        if (subject instanceof AiSubject.Admin && AiLongNumber.inAdmin(question)) throw invalid("전화번호, 카드번호, 계좌번호는 AI에 보낼 수 없습니다. 전화번호로는 관리자 주문 목록이나 회원 목록에서 찾아 주세요. AI에게는 주문번호나 회원번호로 물어 주세요. 목록에 없는 주문은 AI가 찾지 못할 수 있습니다. 송장번호는 앞에 \"송장\"이라고 적고, 여러 숫자는 쉼표로 나눠 주세요.");
        // 모양으로 알아볼 수 있는 이메일, 인증정보, 주소 (결정 대기 25번 A)
        if (com.shop.ai.engine.AiPrivateText.in(com.shop.ai.engine.AiPhoneNumber.plain(question))) throw invalid(subject instanceof AiSubject.Member
                ? "For your safety, please don't share emails, passwords, codes or addresses here."
                : "이메일, 비밀번호나 인증번호, 주소는 AI에 보낼 수 없습니다. 이메일로는 관리자 회원 목록에서 찾고, AI에게는 주문번호나 회원번호로 물어 주세요.");
        // 몸 치수와 이름: 가려서 보내지 않고 글 전체를 거절한다. 저장하기 전이라 남지 않는다 (치수-글 A)
        if (subject instanceof AiSubject.Member && !def.noFreeText()) {
            if (com.shop.ai.engine.AiBodyText.measured(question)) throw new BusinessException(ErrorCode.AI_MEASUREMENT_NOT_SENT, "Please don't share body measurements here. Open a product and use Find my size to compare your measurements.");
            if (com.shop.ai.engine.AiBodyText.named(question)) throw new BusinessException(ErrorCode.AI_NAME_NOT_SENT, "Please don't share names here. Tell me what you're looking for instead.");
        }
        AiImage image = null;
        if (req.image() != null) {
            if (!def.image()) throw invalid("사진을 받지 않는 도우미입니다.");
            if (!Boolean.TRUE.equals(req.imageSendConfirmed())) throw invalid("Please confirm that this photo can be sent to our AI provider.");
            image = photo(subject, key, req.image());
        }
        AiImage sent = image;
        boolean mine;
        try {
            mine = line.tryLock(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        }
        if (!mine) throw limited("지금 이용이 많습니다. 잠시 뒤 다시 시도해 주세요.");
        try {
            Accepted a = tx.execute(s -> insert(subject, channel, key, req, question, c, def, sent));
            if (a.created()) log.info("AI 실행 접수 {}", a.run().get("runNo"));   // 질문, 회원 번호, 도구 인자는 적지 않는다
            return a;
        } catch (AiRejectedException e) {
            if (e.reason() == AiRejectedException.Reason.SHUTTING_DOWN) throw unavailable();
            throw limited("지금 이용이 많습니다. 잠시 뒤 다시 시도해 주세요.");
        } finally {
            line.unlock();
        }
    }

    /** 지금 사진을 풀고 있는 회원과 관리자 */
    private final java.util.Set<String> reading = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** 사진을 푸는 일은 비싸고 함께 할 수 있는 수가 적다. 어차피 거절할 요청은 풀기 전에 돌려보내고, 한 사람은 한 번에 하나만 푼다. 같은 확인을 접수 트랜잭션이 다시 한다 */
    private AiImage photo(AiSubject subject, String key, String raw) {
        Long memberId = memberId(subject), adminId = adminId(subject);
        String who = memberId + "/" + adminId;
        if (!reading.add(who)) throw limited("앞선 질문에 답하는 중입니다. 끝난 뒤 다시 질문해 주세요.");
        try {
            if (mapper.findByRequestKey(memberId, adminId, key) == null) requireRoom(subject, memberId, adminId, LocalDateTime.now(clock).toLocalDate().atStartOfDay());
            return AiImage.of(raw);
        } catch (IllegalArgumentException e) {
            throw invalid("We couldn't read that photo. Please use a JPEG or PNG under 5 MB.");
        } finally {
            reading.remove(who);
        }
    }

    private void requireRoom(AiSubject subject, Long memberId, Long adminId, LocalDateTime today) {
        if (mapper.countActive(memberId, adminId) > 0) throw limited("앞선 질문에 답하는 중입니다. 끝난 뒤 다시 질문해 주세요.");
        if (mapper.countAcceptedSince(memberId, adminId, today) >= limit(subject instanceof AiSubject.Member ? PolicyKey.AI_MEMBER_DAILY_RUN_LIMIT : PolicyKey.AI_ADMIN_DAILY_RUN_LIMIT).intValue())
            throw limited(noticed(subject) ? props.limitNotice() : "오늘 쓸 수 있는 횟수를 모두 썼습니다.");
    }

    private Accepted insert(AiSubject subject, SalesChannel channel, String key, Start req, String question, Context c, AiDefinition def, AiImage photo) {
        names.lock(List.of("AI_ACCEPT"));
        Long memberId = memberId(subject), adminId = adminId(subject);
        String content = String.join("\n", def.code(), text(req.conversationNo()), text(c.screenCd()), text(c.targetNo()), question);
        if (photo != null) content += "\n" + java.util.HexFormat.of().formatHex(Hasher.sha256(req.image()));
        if (req.follows()) content += "\n" + String.join("\n", text(req.stateToken()), String.valueOf(req.choice()), String.valueOf(req.selected()));
        Run old = mapper.findByRequestKey(memberId, adminId, key);
        if (old != null) {
            // 본문을 지운 뒤(30일)에는 같은 질문인지 알 수 없어 거절한다
            if (old.requestContentHash == null || !MessageDigest.isEqual(old.requestContentHash, hasher.hmac(old.hashKeyVer, content)))
                throw new BusinessException(ErrorCode.AI_REQUEST_KEY_REUSED, "이미 쓴 요청 키입니다. 다시 질문해 주세요.");
            return new Accepted(view(subject, old, def), false);
        }
        LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS), today = now.toLocalDate().atStartOfDay();
        Long versionId = versions.usable(def);
        if (versionId == null) throw unavailable();
        if (mapper.countSpendLimitAfter(props.spendLimitClearedAt(), spendCheckedAt == null ? null : spendCheckedAt.minusDays(1)) > 0) {
            log.error("업체 지출 한도로 AI 접수를 받지 않음. 풀려면 shop.ai.spend-limit-cleared-at을 지금으로");
            throw noticed(subject) ? limited(props.limitNotice()) : unavailable();
        }
        spendCheckedAt = now;
        requireRoom(subject, memberId, adminId, today);
        BigDecimal cost = def.customers() ? BigDecimal.ZERO : def.caps().cost();   // 시험의 부모는 묶음 기록만 한다. 돈은 고객마다 예약한다
        reserve(def.budgetType(), cost, today);

        requireLiveMember(subject, now);
        Conversation conv;
        String target = c.targetNo() != null && c.targetNo().matches("[0-9]{1,18}") ? TARGET_TABLES.get(c.screenCd()) : null;
        Long targetId = target == null ? null : Long.valueOf(c.targetNo());
        if (def.review()) {
            targetId = engine.reviewTarget(adminId, c.targetNo());
            target = targetId == null ? null : "PRD_STYLE";
        }
        List<Run> before = List.of();
        if (req.conversationNo() != null) {
            conv = mapper.findOpenConversation(req.conversationNo(), memberId, adminId, def.code(), now);
            if (conv == null) throw new BusinessException(ErrorCode.AI_NOT_FOUND, "이어 물을 수 없는 대화입니다. 새로 질문해 주세요.");
            AiAnswerAccess.Viewer viewer = access.viewer(subject);
            before = mapper.findPreviousTurns(conv.aiConversationId, PREVIOUS_TURNS).stream().filter(p -> viewer.canSee(p.aiRunId, def.code()))   // 지금 볼 수 없는 옛 답을 모델에 다시 주지 않는다
                    .filter(p -> !(subject instanceof AiSubject.Member) || !askedPersonal(cipher.decryptToString(p.questionEnc))).toList();   // 거절하기 전에 받아 둔 치수도 다시 보내지 않는다
            conv.startedAt = now;
            conv.expiresAt = now.plus(CONVERSATION);
            mapper.addQuestion(conv);
        } else {
            conv = new Conversation();
            conv.conversationNo = UUID.randomUUID().toString();
            conv.aiUserTypeCd = subject instanceof AiSubject.Member ? "MEMBER" : "ADMIN";
            conv.memberId = memberId;
            conv.adminUserId = adminId;
            conv.aiAgentCd = def.code();
            conv.salesChannelCd = subject instanceof AiSubject.Member ? channel.name() : null;
            conv.startScreenFunctionCd = c.screenCd() == null ? "AI_DRAWER" : c.screenCd();
            conv.startTargetTableNm = target;
            conv.startTargetRowId = targetId;
            conv.startedAt = now;
            conv.expiresAt = now.plus(CONVERSATION);
            mapper.insertConversation(conv);
        }
        Turn turn = turn(subject, channel, req, question, conv.conversationNo, before, def, now);
        Run r = new Run();
        r.runNo = UUID.randomUUID().toString();
        r.aiConversationId = conv.aiConversationId;
        r.aiAgentVersionId = versionId;
        r.aiUserTypeCd = subject instanceof AiSubject.Member ? "MEMBER" : "ADMIN";
        r.memberId = memberId;
        r.adminUserId = adminId;
        r.requestKeyVal = key;
        r.hashKeyVer = hasher.currentVersion();
        r.requestContentHash = hasher.hmac(r.hashKeyVer, content);
        r.screenFunctionCd = c.screenCd();
        r.targetTableNm = target;
        r.targetRowId = targetId;
        r.acceptedAt = now;
        r.expiresAt = now.plus(AiRunStore.ALIVE);
        r.aiBudgetTypeCd = def.budgetType();
        r.expectedCostAmt = cost;
        r.questionEnc = cipher.encrypt(turn.asked().write());
        r.piiRetentionBaseDt = now.toLocalDate();
        r.piiRetentionEndDt = now.toLocalDate().plusDays(policies.number(PolicyKey.AI_CONTENT_RETENTION_PERIOD));   // 본문 보관 (AI-80 A)
        mapper.insertRun(r);
        r.aiRunStatusCd = "ACCEPTED";
        if (def.customers()) {
            r.startedAt = now;
            mapper.startRun(r);
            r.aiRunStatusCd = "RUNNING";
            r.toolCallCnt = 0;
        } else engine.submit(r.aiRunId, def, subject, prompt(now, c, before, turn, def), c.targetNo(), photo, new AiTool.Talk(turn.asked().choice() == null ? question : "", def.meeting() ? previousMeeting(before) : turn.state(), req.conversationNo() == null ? "" : earlier(conv.aiConversationId, def.voice() && props.voiceServerText()), new AiTool.Screen(PRODUCT_SCREENS.contains(text(c.screenCd())) ? c.targetNo() : null, turn.sku(), turn.pending(), channel)), turn.state() == null ? a -> a : a -> states(def).keep(turn.state(), a));
        r.conversationNo = conv.conversationNo;
        return new Accepted(view(subject, r, def), true);
    }

    /** 이번 질문. note는 상태에서 읽어 모델에 알려 줄 것 */
    private record Turn(AiAsked asked, Object state, String note, AiTool.Screen.Sku sku, BagPick.Pending pending) {}

    /** 앞선 답에 이어진 것(단추, 상태, 고른 상품)이 이 회원의 이 대화, 마지막 성공한 답의 것인지 본다. 하나라도 아니면 까닭을 가르지 않고 거절한다 */
    private Turn turn(AiSubject subject, SalesChannel channel, Start req, String question, String conversationNo, List<Run> before, AiDefinition def, LocalDateTime now) {
        AiConversationState states = states(def);
        if (!(subject instanceof AiSubject.Member me) || states == null && !req.follows()) return new Turn(new AiAsked(question, null, null), null, "", null, null);
        Run last = before.isEmpty() ? null : before.getFirst();   // 최근 것부터
        JsonNode answer = last == null ? null : AiRunStore.JSON.readTree(cipher.decryptToString(last.answerEnc));
        JsonNode option = null;
        if (req.choice() != null) {
            if (last == null || !last.runNo.equals(req.choice().runNo())) throw changed();
            for (JsonNode o : answer.path("choices").path("options")) if (o.path("optionNo").asInt(0) == req.choice().optionNo()) option = o;
            if (option == null || option.path("label").asString("").isBlank()) throw changed();
        }
        if (states == null && (req.stateToken() != null || req.choice() != null)) throw changed();
        Object state = null;
        if (states != null) try {
            state = states.open(new AiConversationState.Opening(me, req.conversationNo() == null ? null : conversationNo, last == null ? null : last.runNo, answer, req.stateToken(), option, now));
        } catch (AiConversationState.Refused e) {
            throw changed();
        }
        ObjectNode choice = option == null ? null : AiRunStore.JSON.createObjectNode().put("runNo", last.runNo).setAll((ObjectNode) option);
        ObjectNode selected = null;
        AiTool.Screen.Sku picked = null;
        if (req.selected() != null) {
            if (last == null || !last.runNo.equals(req.selected().runNo())) throw changed();
            var sku = products.bagSkus(channel, List.of(req.selected().skuId())).stream().findFirst().orElseThrow(AiRunService::changed);   // 지금 보이는 상품만
            boolean seen = state != null && states.shown(state, sku.styleNo);
            for (JsonNode p : answer.path("products")) seen |= sku.styleNo.equals(p.path("styleNo").asString(""));
            if (!seen) throw changed();
            picked = new AiTool.Screen.Sku(sku.styleNo, sku.colorCd, sku.sizeCd);
            selected = AiRunStore.JSON.createObjectNode().put("skuId", sku.skuId).put("styleNo", sku.styleNo).put("label", String.join(", ", sku.styleNo, sku.styleNm, sku.colorDisplayNm, sku.sizeCd));
        }
        if (def.voice() && picked == null && answer != null && new com.shop.ai.search.SpokenBag(question).more()) {
            for (JsonNode action : answer.path("actions")) {
                if (!"ADD_TO_BAG".equals(action.path("type").asString()) || !action.path("needs").isEmpty()) continue;
                var previous = products.bagSkus(channel, List.of(action.path("skuId").asLong())).stream().findFirst().orElse(null);
                if (previous != null && (req.context() == null || req.context().targetNo() == null || req.context().targetNo().equals(previous.styleNo)))
                    picked = new AiTool.Screen.Sku(previous.styleNo, previous.colorCd, previous.sizeCd);
            }
        }
        return new Turn(new AiAsked(option == null ? question : option.path("label").asString(""), choice, selected), state, state == null ? "" : states.note(state), picked,
                answer != null && answer.path("pending").isObject() ? AiRunStore.JSON.treeToValue(answer.path("pending"), BagPick.Pending.class) : null);
    }

    private AiConversationState states(AiDefinition def) { return states.stream().filter(s -> s.supports(def.code())).findFirst().orElse(null); }

    private static BusinessException changed() { return new BusinessException(ErrorCode.AI_STATE_CHANGED, "Your results have changed. Please check the latest answer and try again."); }

    /** 모델을 부르지 않는 고객 창구(더 보기, 정렬)도 지나는 문: AI가 켜져 있고 지금도 로그인한 회원인지. 비상 정지와 한도는 보지 않는다 */
    public void requireSignedIn(AiSubject.Member me, String agentCd) {
        if (!engine.definitions().containsKey(agentCd)) throw unavailable();
        if (!members.isAlive(me.memberId(), me.deviceId(), LocalDateTime.now(clock))) throw new BusinessException(ErrorCode.AI_NOT_ALLOWED, "Please sign in again.");
    }

    /** @param expiresAt 이 대화에 이어 물을 수 있는 끝 시각 @param answer 저장한 답 본문 */
    public record LastAnswer(String runNo, LocalDateTime expiresAt, JsonNode answer) {}

    /** 모델을 부르지 않는 고객 창구가 바탕으로 삼을 답: 본인의 열린 대화에서 마지막으로 성공한 것. 없거나 끝났거나 남의 것이면 같은 거절이다. 읽기만 한다 */
    public LastAnswer lastAnswer(AiSubject.Member me, String agentCd, String conversationNo) {
        requireSignedIn(me, agentCd);
        Conversation conv = conversationNo == null ? null : mapper.findOpenConversation(conversationNo, me.memberId(), null, agentCd, LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS));
        List<Run> last = conv == null ? List.of() : mapper.findPreviousTurns(conv.aiConversationId, 1);
        if (last.isEmpty()) throw changed();
        return new LastAnswer(last.getFirst().runNo, conv.expiresAt, AiRunStore.JSON.readTree(cipher.decryptToString(last.getFirst().answerEnc)));
    }

    /** 탈퇴 확정이나 로그아웃과 겹쳐도 그 회원의 질문이 남지 않게: 접수 트랜잭션에서 회원 행을 공유 잠금한 뒤 지금도 로그인한 회원인지 본다 */
    void requireLiveMember(AiSubject subject, LocalDateTime now) {
        if (!(subject instanceof AiSubject.Member m)) return;
        memberLocks.lockShared(m.memberId());
        if (!members.isAlive(m.memberId(), m.deviceId(), now)) throw new BusinessException(ErrorCode.AI_NOT_ALLOWED, "Please sign in again.");
    }

    /** 오늘 쓴 돈(끝난 것은 실제, 도는 것은 예약) + 이번 예약이 자기 몫과 전체 한도 안인지. 예산 일자는 접수한 날이다 */
    void reserve(String budgetType, BigDecimal cost, LocalDateTime today) {
        BigDecimal total = BigDecimal.ZERO, own = BigDecimal.ZERO;
        for (AiRows.Spent s : mapper.sumSpentSince(today)) {
            total = total.add(s.amount);
            if (s.aiBudgetTypeCd.equals(budgetType)) own = own.add(s.amount);
        }
        String notice = budgetType.equals("ADMIN") && !text(props.limitNotice()).isBlank() ? props.limitNotice() : "지금은 AI 도우미를 쓸 수 없습니다. 화면의 기존 기능은 그대로 쓸 수 있습니다.";   // 보통은 비용 때문이라고 말하지 않는다
        check(notice, budgetType, own, cost, limit(switch (budgetType) {
            case "CUSTOMER" -> PolicyKey.AI_CUSTOMER_DAILY_COST_LIMIT;
            case "ADMIN" -> PolicyKey.AI_ADMIN_DAILY_COST_LIMIT;
            case "TEST" -> PolicyKey.AI_TEST_DAILY_COST_LIMIT;
            default -> throw new IllegalArgumentException(budgetType);
        }));
        check(notice, "전체", total, cost, limit(PolicyKey.AI_DAILY_COST_LIMIT));
    }

    /** 한도는 캐시(최대 1분 늦음)가 아니라 DB의 지금 값이다: 0으로 낮추면 다음 접수부터 막힌다. 읽을 수 없는 값이면 받지 않는다 */
    private BigDecimal limit(PolicyKey k) {
        String v = mapper.findPolicyValue(k.group, k.code);
        if (PolicyKey.check("DECIMAL", v, "0", null) != null) {
            log.error("AI 정책값이 없거나 틀려 접수하지 않음: {}.{}", k.group, k.code);
            throw unavailable();
        }
        return new BigDecimal(v);
    }

    private static void check(String notice, String name, BigDecimal spent, BigDecimal cost, BigDecimal limit) {
        BigDecimal after = spent.add(cost), alert = limit.multiply(new BigDecimal("0.8"));
        if (after.compareTo(limit) > 0) {
            log.warn("AI 하루 금액 한도로 거절: {} 쓴 돈 {} / {}", name, spent, limit);
            throw limited(notice);
        }
        if (spent.compareTo(alert) < 0 && after.compareTo(alert) >= 0) log.warn("AI 하루 금액이 80%에 닿음: {} {} / {}", name, after, limit);
    }

    /** 지시문은 늘 같아야 하므로 지금 시각과 화면은 질문 앞에 붙인다 (구현 명세 1장) */
    /** 이 대화의 앞선 질문과 답 전부. 번호를 알아보는 데만 쓴다 (AiTool.Talk.earlier) */
    private String earlier(long conversationId, boolean serverVoice) {
        StringBuilder b = new StringBuilder();
        for (Run r : mapper.findPreviousTurns(conversationId, ALL_TURNS))
            b.append(AiAsked.read(cipher.decryptToString(r.questionEnc)).text()).append('\n').append(serverVoice ? "" : AiRunStore.JSON.readTree(cipher.decryptToString(r.answerEnc)).path("text").asString("")).append('\n');
        return b.toString();
    }

    /** 지금도 볼 수 있는 앞 회차의 값. 없으면 null */
    private JsonNode previousMeeting(List<Run> before) { return before.isEmpty() ? null : AiRunStore.JSON.readTree(cipher.decryptToString(before.getFirst().answerEnc)).path("meeting"); }

    /** 회의실의 다음 회차에 넘기는 것: 앞 회차가 찾은 품번과 조회한 값뿐이다. 글은 넘기지 않는다 (회의글-1 A) */
    static String confirmed(JsonNode answer) {
        Map<String, java.util.LinkedHashSet<String>> facts = new LinkedHashMap<>();
        for (JsonNode c : answer.path("meeting").path("conflicts")) for (JsonNode s : c.path("sides"))
            facts.computeIfAbsent(c.path("styleNo").asString(""), k -> new java.util.LinkedHashSet<>()).add(s.path("fact").asString("") + (s.path("stock").isObject() ? ", 모든 옵션을 더한 재고 " + s.path("stock").path("totalQty").asLong() : ""));
        String all = facts.isEmpty() ? "갈린 판단으로 나온 상품 없음" : facts.entrySet().stream().map(e -> e.getKey() + ": " + String.join("; ", e.getValue())).collect(java.util.stream.Collectors.joining(" | "));
        return all.length() > PREVIOUS_ANSWER ? all.substring(0, PREVIOUS_ANSWER) : all;
    }

    private String prompt(LocalDateTime now, Context c, List<Run> before, Turn turn, AiDefinition def) {
        if (def.noFreeText()) return "[상품 " + c.targetNo() + "]\n" + turn.asked().forModel();   // 언제 누가 물어도 같은 글
        StringBuilder b = new StringBuilder();
        List<Run> old = new ArrayList<>(before);
        java.util.Collections.reverse(old);
        for (Run r : old) {
            JsonNode answer = AiRunStore.JSON.readTree(cipher.decryptToString(r.answerEnc));
            if (def.meeting()) {
                b.append("[앞선 질문] ").append(AiAsked.read(cipher.decryptToString(r.questionEnc)).forModel()).append("\n[앞선 회차에서 조회한 값. 그때의 값이라 지금 값은 다시 조회해야 한다] ").append(confirmed(answer)).append('\n');
                continue;
            }
            String a = def.voice() && props.voiceServerText() ? "" : answer.path("text").asString("");
            b.append("[앞선 질문] ").append(AiAsked.read(cipher.decryptToString(r.questionEnc)).forModel()).append("\n[앞선 답] ").append(a.length() > PREVIOUS_ANSWER ? a.substring(0, PREVIOUS_ANSWER) : a).append('\n');
            // "두 번째 거"를 알아듣게 보여 준 차례대로
            StringBuilder shown = new StringBuilder();
            int n = 0;
            for (JsonNode p : answer.path("products")) shown.append(n++ == 0 ? "" : ", ").append(n).append(") ").append(p.path("styleNo").asString(""));
            if (n > 0) b.append("[앞선 답에 보인 상품] ").append(shown).append('\n');
        }
        if (def.voice() && turn.pending() != null) b.append("[담기 대기 상품] ").append(turn.pending().styleNo()).append('\n');
        if (def.voice() && turn.sku() != null) b.append("[고른 담기 상품] ").append(turn.sku().styleNo()).append('\n');
        b.append("[지금 ").append(NOW.format(now)).append(" KST");
        if (c.screenCd() != null) b.append(", 화면 ").append(c.screenCd());
        if (c.targetNo() != null) b.append(' ').append(c.targetNo());
        return b.append("]\n").append(turn.note().isBlank() ? "" : turn.note().strip() + "\n").append(turn.asked().forModel()).toString();
    }

    public Map<String, Object> get(AiSubject subject, String runNo) {
        Run r = own(subject, runNo);
        return view(subject, r, engine.definitions().get(r.aiAgentCd));
    }

    /** 새로 취소를 요청했으면 true, 이미 끝난 실행이면 false. 시작 전이면 바로 취소되고, 도는 중이면 다음 확인 때 멈춘다 */
    public Accepted cancel(AiSubject subject, String runNo) {
        Run r = own(subject, runNo);
        r.cancelRequestedAt = r.endedAt == null ? LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS) : null;
        if (r.cancelRequestedAt == null) return new Accepted(view(subject, r, engine.definitions().get(r.aiAgentCd)), false);
        r.endedAt = r.cancelRequestedAt;
        tx.executeWithoutResult(s -> {
            mapper.requestCancel(r);
            mapper.cancelAccepted(r);
        });
        engine.cancel(r.aiRunId);
        return new Accepted(get(subject, runNo), true);
    }

    /** 남의 것과 없는 번호를 구분하지 않는다. 권한이 회수된 사람에게는 끝난 답도 보이지 않는다 */
    private Run own(AiSubject subject, String runNo) {
        Run r = mapper.findOwn(runNo, memberId(subject), adminId(subject));
        AiDefinition d = r == null ? null : engine.definitions().get(r.aiAgentCd);
        if (d == null) throw new BusinessException(ErrorCode.AI_NOT_FOUND, "이 답을 볼 수 없습니다.");
        if (!allowed(subject, d)) throw new BusinessException(ErrorCode.AI_NOT_ALLOWED, "이 도우미를 쓸 권한이 없습니다.");
        return r;
    }

    /** 화면 계약 frontend/shared/aiRun.ts. 토큰과 비용은 주지 않는다 (회의실의 부분별 값만 SYS_AI 조회 권한자에게) */
    private Map<String, Object> view(AiSubject subject, Run r, AiDefinition def) {
        boolean shut = r.answerEnc != null && props.hiddenChats().contains(r.aiAgentCd == null ? def.code() : r.aiAgentCd);   // 숨기기 전에 받은 답도 열지 않는다 (HX-45). 회의실의 부분으로 나온 답은 회의실이 보인다
        boolean hidden = shut || r.endedAt != null && !access.viewer(subject).canSee(r.aiRunId, r.aiAgentCd == null ? def.code() : r.aiAgentCd);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("runNo", r.runNo);
        m.put("conversationNo", r.conversationNo);
        m.put("status", r.aiRunStatusCd);
        m.put("question", r.questionEnc == null ? null : AiAsked.read(cipher.decryptToString(r.questionEnc)).text());
        boolean running = "RUNNING".equals(r.aiRunStatusCd);
        m.put("progress", running ? Map.of("step", AiCatalog.step(text(r.progressStepCd), def.forAdmin()), "toolCallCnt", r.toolCallCnt) : null);
        if (r.answerEnc != null && !hidden) {
            @SuppressWarnings("unchecked")
            Map<String, Object> a = AiRunStore.JSON.readValue(cipher.decryptToString(r.answerEnc), LinkedHashMap.class);
            m.put("missingParts", a.remove("missingParts"));
            a.remove("pending");   // 서버가 다음 말에 이어 쓰는 것
            a.put("fake", "FAKE".equals(r.modelVendorCd));
            if (!def.forAdmin()) a.put("products", cards(r.salesChannelCd == null ? SalesChannel.PC : SalesChannel.valueOf(r.salesChannelCd), a.get("products")));
            AiConversationState states = states(def);
            if (states != null && subject instanceof AiSubject.Member me) states.present(me, r.conversationNo, r.runNo, r.acceptedAt.plus(CONVERSATION), a);
            m.put("answer", a);
        }
        if (!hidden && (def.review() || def.meeting()) && r.answerEnc == null && "FAILED".equals(r.aiRunStatusCd) && !"SUBJECT_REVOKED".equals(r.failureReasonCd)) {
            // 서버가 꺼져 합치지 못했어도 검사가 찾은 목록은 자식 행에 남아 있다
            List<AiAnswer> found = mapper.findChildAnswers(r.aiRunId).stream().map(k -> AiRunStore.JSON.readValue(cipher.decryptToString(k.answerEnc), AiAnswer.class)).toList();
            if (!found.isEmpty()) {
                @SuppressWarnings("unchecked")
                Map<String, Object> a = AiRunStore.JSON.convertValue(AiReview.merge(found, List.of("설명 일부")), LinkedHashMap.class);
                m.put("missingParts", a.remove("missingParts"));
                a.put("fake", "FAKE".equals(r.modelVendorCd));
                m.put("answer", a);
            }
        }
        if (def.meeting() && !"SUBJECT_REVOKED".equals(r.failureReasonCd)) {
            List<Map<String, Object>> l = children((AiSubject.Admin) subject, r.aiRunId);
            for (Map<String, Object> c : l) if (r.startedAt != null && c.get("startedAt") instanceof LocalDateTime s) c.put("startedMs", java.time.Duration.between(r.startedAt, s).toMillis());
            m.put("children", l);
            // 총괄이 이번에 부르지 않은 도우미: 실패도 권한 없음도 아니다
            java.util.Set<Object> called = l.stream().map(c -> c.get("agentCd")).collect(java.util.stream.Collectors.toSet());
            if (!l.isEmpty()) m.put("absent", AiMeeting.MEMBERS.stream().filter(c -> !called.contains(c) && engine.definitions().get(c) != null).map(c -> Map.of("agentCd", c, "name", engine.definitions().get(c).name())).toList());
            if (r.startedAt != null && r.endedAt != null) {
                long all = java.time.Duration.between(r.startedAt, r.endedAt).toMillis();
                m.put("elapsedMs", all);
                // 부분이 전체보다 길거나 밖에 있으면 어느 하나가 틀린 값이다: 보이지 않는다
                for (Map<String, Object> c : l) if (c.get("elapsedMs") instanceof Long part && (!(c.get("startedMs") instanceof Long from) || from < 0 || from + part > all)) c.put("elapsedMs", null);
            }
        }
        if (r.failureReasonCd != null) {
            m.put("failure", r.failureReasonCd.equals("SPEND_LIMIT") && noticed(subject) ? Map.of("code", "SPEND_LIMIT", "message", props.limitNotice()) : failure(r.failureReasonCd, r.startedAt != null, def.forAdmin()));
            if (def.meeting() && "INTERNAL".equals(r.failureReasonCd) && mapper.findChildViews(r.aiRunId).stream().allMatch(c -> AiMeeting.Skip.is(c.failureReasonCd)))
                m.put("failure", Map.of("code", "INTERNAL", "message", "시작한 부분이 없습니다. 볼 수 있는 메뉴와 도우미 설정을 확인하거나 다시 질문해 주세요."));
        }
        if (shut) m.put("failure", Map.of("code", "CHAT_CLOSED", "message", "지금은 이 도우미의 답을 열지 않습니다."));
        else if (hidden) m.put("failure", Map.of("code", "NOT_PERMITTED", "message", "권한이 바뀌어 이 답을 볼 수 없습니다."));
        m.put("acceptedAt", r.acceptedAt);
        m.put("startedAt", r.startedAt);
        m.put("finishedAt", r.endedAt);
        return m;
    }

    /** 회의실의 부분별 상태와 답. 저장하지 않고 볼 때 자식 행에서 읽는다(도는 중에도). 지금 그 부분을 볼 권한이 없으면 내용은 주지 않는다 */
    List<Map<String, Object>> children(AiSubject.Admin me, long parentId) {
        java.util.Collection<String> mine = authz.permissions(me.adminUserId());
        boolean usage = mine.contains("SYS_AI:READ");
        List<Map<String, Object>> out = new ArrayList<>();
        AiAnswerAccess.Viewer viewer = access.viewer(me);
        Map<Long, List<AiReading.Call>> calls = mapper.findChildCalls(parentId).stream().collect(java.util.stream.Collectors.groupingBy(t -> t.aiRunId, java.util.stream.Collectors.mapping(
                t -> new AiReading.Call(t.callSn, t.toolCd, t.toolCallStatusCd, t.rejectionReasonCd, t.failureReasonCd, t.resultCnt, t.appliedScopeJson), java.util.stream.Collectors.toList())));
        for (Run c : mapper.findChildViews(parentId)) {
            AiDefinition d = engine.definitions().get(c.aiAgentCd);
            if (d != null && AiMeeting.Skip.is(c.failureReasonCd)) {   // 시작하지 못한 부분: 그때의 까닭만
                out.add(child(d.code(), d.name(), c.failureReasonCd));
                continue;
            }
            if (d == null || !allowed(me, d) || !viewer.canSee(c.aiRunId, c.aiAgentCd)) {
                out.add(child(c.aiAgentCd, d == null ? c.aiAgentCd : d.name(), "NOT_PERMITTED"));
                continue;
            }
            Map<String, Object> m = child(d.code(), d.name(), c.aiRunStatusCd);
            m.put("reading", AiReading.of(c.aiRunStatusCd, calls.getOrDefault(c.aiRunId, List.of())));
            m.put("question", c.questionEnc == null ? null : cipher.decryptToString(c.questionEnc));
            if (c.answerEnc != null) {
                AiAnswer a = AiRunStore.JSON.readValue(cipher.decryptToString(c.answerEnc), AiAnswer.class);
                m.put("text", a.text());
                m.put("tables", a.tables());
                m.put("checkPoints", a.checkPoints());
                m.put("sources", a.sources());
                m.put("facts", a.meeting() == null || a.meeting().products() == null ? List.of() : a.meeting().products());
                m.put("fake", "FAKE".equals(c.modelVendorCd));
            }
            if ("FAILED".equals(c.aiRunStatusCd)) m.put("failure", message(c.failureReasonCd, true));
            m.put("startedAt", c.startedAt);
            if (c.endedAt != null) m.put("elapsedMs", java.time.Duration.between(c.startedAt, c.endedAt).toMillis());
            if (usage) {
                m.put("inputTokens", c.inputTokens);
                m.put("outputTokens", c.outputTokens);
                m.put("costUsd", c.actualCostAmt);
            }
            out.add(m);
        }
        return out;
    }

    private static Map<String, Object> child(String code, String name, String status) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("agentCd", code);
        m.put("name", name);
        m.put("status", status);
        for (String k : List.of("question", "text")) m.put(k, null);
        for (String k : List.of("tables", "checkPoints", "sources", "facts")) m.put(k, List.of());
        for (String k : List.of("failure", "elapsedMs", "inputTokens", "outputTokens", "costUsd")) m.put(k, null);
        return m;
    }

    /** 저장한 것은 품번과 까닭뿐이다. 가격과 품절은 볼 때마다 지금의 상품 카드로 준다. 이제 보이지 않는 상품은 뺀다 */
    private List<Map<String, Object>> cards(SalesChannel channel, Object saved) {
        Map<String, Map<?, ?>> why = new LinkedHashMap<>();
        for (Object o : (List<?>) saved) why.put((String) ((Map<?, ?>) o).get("styleNo"), (Map<?, ?>) o);
        return products.cards(channel, List.copyOf(why.keySet())).stream().map(c -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = AiRunStore.JSON.convertValue(c, LinkedHashMap.class);
            m.put("why", why.get(c.styleNo).get("why"));
            if (why.get(c.styleNo).get("colorCd") != null) m.put("colorCd", why.get(c.styleNo).get("colorCd"));   // 조건에 맞은 컬러: 화면이 카드를 이 색으로 연다
            return m;
        }).toList();
    }

    /** 화면에 줄 실패 코드와 문구. 시작하지 못한 시간 초과는 차례가 오지 않은 것이다 (AI-95 B) */
    static Map<String, Object> failure(String reason, boolean started, boolean admin) {
        String code = reason.equals("TIMEOUT") && !started ? "QUEUE_TIMEOUT" : reason;
        return Map.of("code", code, "message", message(code, admin));
    }

    private static String message(String failure, boolean admin) {
        if (!admin) return failure.equals("QUEUE_TIMEOUT") ? "It's busy right now. Please try again in a moment." : "Sorry, something went wrong. Please try again.";
        return switch (failure) {
            case "QUEUE_TIMEOUT" -> "지금은 요청이 많습니다. 잠시 뒤 다시 물어보세요.";
            case "TIMEOUT" -> "시간 안에 답을 만들지 못했습니다. 다시 질문해 주세요.";
            case "TOKEN_LIMIT", "COST_LIMIT", "CALL_LIMIT", "ANSWER_CUT" -> "한 번에 답하기에는 내용이 많습니다. 질문을 나눠 다시 물어보세요.";
            case "MODEL_REFUSED" -> "이 질문에는 답할 수 없습니다.";
            case "SUBJECT_REVOKED" -> "로그인이 끝났거나 권한이 바뀌어 멈췄습니다.";
            case "SERVER_STOPPED" -> "서버가 다시 시작되어 답을 끝내지 못했습니다.";
            case "SPEND_LIMIT" -> "지금은 AI 도우미를 쓸 수 없습니다.";
            default -> "답을 만들지 못했습니다. 다시 질문해 주세요.";
        };
    }

    private static Long memberId(AiSubject s) { return s instanceof AiSubject.Member m ? (Long) m.memberId() : null; }

    private static Long adminId(AiSubject s) { return s instanceof AiSubject.Admin a ? (Long) a.adminUserId() : null; }

    private static String text(String s) { return s == null ? "" : s; }

    static BusinessException invalid(String m) { return new BusinessException(ErrorCode.AI_INPUT_INVALID, m); }

    static BusinessException limited(String m) { return new BusinessException(ErrorCode.AI_LIMITED, m); }

    private boolean noticed(AiSubject s) { return s instanceof AiSubject.Admin && !text(props.limitNotice()).isBlank(); }

    private static BusinessException unavailable() { return new BusinessException(ErrorCode.AI_UNAVAILABLE, "지금은 AI 도우미를 쓸 수 없습니다."); }
}
