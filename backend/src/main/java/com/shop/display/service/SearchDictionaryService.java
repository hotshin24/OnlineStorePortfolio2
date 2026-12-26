package com.shop.display.service;

import com.shop.admin.web.AdminWorkLog;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.persistence.LockConflictRetry;
import com.shop.display.domain.BannedWords;
import com.shop.display.domain.DictionaryRow;
import com.shop.display.mapper.SearchDictionaryMapper;
import com.shop.display.service.ExhibitionService.Page;
import com.shop.review.domain.PersonalInfoPatterns;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * 검색 사전: 동의어, 추천 검색어, 금칙어 (PM-83 A, IM-1421 A).
 * 내용은 고치지 않고 새 행으로 다시 낸다. 금칙어의 새 행은 넣은 사람이 아닌 관리자가 승인해야 쓰이고, 그동안 앞 행이 그대로 쓰인다.
 * 되돌리기는 지금 행을 끝내고 앞 행을 다시 쓴다. 앞 행은 이미 승인받은 것이라 다시 승인받지 않는다.
 * 잠금은 행 번호 순. 앞 행과 새 행을 함께 바꾸는 처리(승인, 되돌리기)가 서로 엇갈리지 않는다.
 */
@Service
public class SearchDictionaryService {

    public static final String MENU = "PRM_SEARCH_DICTIONARY";
    static final String BLOCKED = "BLOCKED", SYNONYM = "SYNONYM", RECOMMEND = "RECOMMEND";
    static final String REQUESTED = "REVIEW_REQUESTED", ACTIVE = "ACTIVE", REJECTED = "REJECTED", ENDED = "ENDED";
    private static final Set<String> TYPES = Set.of(BLOCKED, SYNONYM, RECOMMEND), REASONS = Set.of("PROFANITY", "SEXUAL", "HATE", "ILLEGAL_ADVERTISEMENT"), USES = Set.of("REVIEW", "QNA", "INQUIRY", "SEARCH");
    private static final int IMPACT_POSTS = 1000, SAMPLES = 3, SAMPLE_LENGTH = 80, WORD_MAX = 34, LIST_MAX = 20;   // 구현 상수
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** 금칙어: reason, method, exceptions, uses, why. 동의어: targets, bidirectional. 추천 검색어: sort, startAt, endAt. previousId는 고치는 행 */
    public record Input(String type, String keyword, List<String> targets, Boolean bidirectional, String reason, String method, List<String> exceptions, List<String> uses,
                        String why, Integer sort, LocalDateTime startAt, LocalDateTime endAt, Long previousId, Integer previousRowVersion) {}
    /** samples는 개인정보 모양이 없는 글만, 걸린 말의 둘레 80자 */
    public record Impact(int checkedCnt, int matchedCnt, List<String> samples) {}

    private final SearchDictionaryMapper mapper;
    private final AdminWorkLog workLog;
    private final Clock clock;
    private final TransactionTemplate tx;

    public SearchDictionaryService(SearchDictionaryMapper mapper, AdminWorkLog workLog, Clock clock, PlatformTransactionManager tm) {
        this.mapper = mapper;
        this.workLog = workLog;
        this.clock = clock;
        this.tx = new TransactionTemplate(tm);
    }

    // ---------------------------------------------------------------- 조회

    public Page search(String type, String use, String status, String keyword, Integer page, Integer size) {
        int p = page == null ? 0 : Math.max(0, page), s = size == null ? 50 : Math.clamp(size, 1, 100);
        String word = keyword == null ? null : BannedWords.normalize(keyword);
        return new Page(mapper.search(type, use, status, word, p * s, s).stream().map(SearchDictionaryService::view).toList(), mapper.countSearch(type, use, status, word), p, s);
    }

    /** 이 행과 앞 행들. 앞 행마다 되돌릴 수 있는지, 승인하는 사람에게는 걸리는 글의 예문을 함께 준다 */
    public Map<String, Object> detail(long id, long adminUserId, Set<String> permissions) {
        DictionaryRow r = require(mapper.find(id));
        Map<String, Object> out = new LinkedHashMap<>(view(r));
        List<Map<String, Object>> history = new ArrayList<>();
        boolean write = permissions.contains(MENU + ":WRITE");
        Set<Long> seen = new HashSet<>(Set.of(id));
        for (Long prev = r.previousSearchDictionaryId; prev != null && seen.add(prev) && history.size() < LIST_MAX; ) {
            DictionaryRow h = mapper.find(prev);
            Map<String, Object> v = view(h);
            v.put("restorable", write && ACTIVE.equals(r.dictionaryStatusCd) && restorable(h));
            history.add(v);
            prev = h.previousSearchDictionaryId;
        }
        out.put("history", history);
        List<String> actions = new ArrayList<>();
        boolean mine = r.registeredByAdminUserId == adminUserId;
        if (REQUESTED.equals(r.dictionaryStatusCd)) {
            if (permissions.contains(MENU + ":APPROVE") && !mine) actions.addAll(List.of("APPROVE", "REJECT"));
            if (write) actions.add("WITHDRAW");
            out.put("impact", impact(r));
        } else if (write && ACTIVE.equals(r.dictionaryStatusCd)) actions.addAll(List.of("CHANGE", "END"));
        out.put("actions", actions);
        return out;
    }

    /** 넣기 전에 최근 글에 견줘 본다. 저장하지 않는다 */
    public Impact preview(Input in) {
        DictionaryRow r = row(in);
        if (!BLOCKED.equals(r.dictionaryTypeCd)) throw invalid("금칙어만 미리 볼 수 있습니다.");
        return impact(r);
    }

    // ---------------------------------------------------------------- 바꾸기

    public long create(Input in, long adminUserId) {
        // 같은 단어의 고유 키 충돌이 교착으로 끝나도, 되돌린 트랜잭션 밖에서 처음부터 다시 읽는다.
        return LockConflictRetry.run("검색 사전 등록", () -> tx.execute(status -> createInTransaction(in, adminUserId)));
    }

    private long createInTransaction(Input in, long adminUserId) {
        DictionaryRow r = row(in);
        LocalDateTime now = now();
        boolean blocked = BLOCKED.equals(r.dictionaryTypeCd);
        if (in.previousId() != null) {
            DictionaryRow prev = lock(in.previousId(), in.previousRowVersion());
            if (!prev.dictionaryTypeCd.equals(r.dictionaryTypeCd)) throw invalid("유형은 바꿀 수 없습니다.");
            if (!ACTIVE.equals(prev.dictionaryStatusCd)) throw state("쓰는 중인 것만 고칩니다.");
            r.previousSearchDictionaryId = prev.searchDictionaryId;
            if (!blocked) change(prev, ENDED, now);
        }
        for (DictionaryRow same : mapper.findSameWord(r.dictionaryTypeCd, r.normalizedKeywordVal)) {
            if (REQUESTED.equals(same.dictionaryStatusCd)) throw duplicate("같은 말이 이미 승인을 기다립니다.", same);
            if (!same.searchDictionaryId.equals(in.previousId())) throw duplicate("이미 쓰는 말입니다. 그 말을 골라 고쳐 주세요.", same);
        }
        r.registeredByAdminUserId = adminUserId;
        r.dictionaryStatusCd = blocked ? REQUESTED : ACTIVE;
        r.statusChangedAt = now;
        if (blocked) {
            Impact i = impact(r);
            r.impactCheckedAt = now;
            r.impactCheckedCnt = i.checkedCnt();
            r.impactMatchedCnt = i.matchedCnt();
        }
        try {
            mapper.insert(r);
        } catch (DuplicateKeyException e) {   // 같은 때 다른 관리자가 먼저 넣음
            throw duplicate("같은 말을 다른 관리자가 먼저 넣었습니다.", null);
        }
        log(adminUserId, r, blocked ? "금칙어 승인 요청" : "검색 사전 등록", in.why());
        return r.searchDictionaryId;
    }

    @Transactional
    public void approve(long id, Integer rowVersion, long adminUserId) {
        DictionaryRow seen = require(mapper.find(id));
        DictionaryRow prev = seen.previousSearchDictionaryId == null ? null : mapper.lock(seen.previousSearchDictionaryId);   // 앞 행의 번호가 늘 작다
        DictionaryRow r = lock(id, rowVersion);
        requireRequested(r);
        requireOther(r, adminUserId);
        LocalDateTime now = now();
        if (prev != null && !ACTIVE.equals(prev.dictionaryStatusCd)) throw state("고치려던 앞 판이 그사이 끝났거나 바뀌었습니다. 돌려보낸 뒤 지금 판에서 다시 고쳐 주세요.");
        if (prev != null) change(prev, ENDED, now);
        r.reviewedByAdminUserId = adminUserId;
        r.reviewedAt = now;
        try {
            change(r, ACTIVE, now);
        } catch (DuplicateKeyException e) {
            throw duplicate("같은 말이 이미 쓰이고 있습니다. 그 말을 그만 쓴 뒤 승인해 주세요.", null);
        }
        log(adminUserId, r, "금칙어 승인", null);
    }

    @Transactional
    public void reject(long id, Integer rowVersion, String reason, long adminUserId) {
        String why = DisplayFlowService.text(reason, 167, "반려 사유");
        DictionaryRow r = lock(id, rowVersion);
        requireRequested(r);
        requireOther(r, adminUserId);
        LocalDateTime now = now();
        r.reviewedByAdminUserId = adminUserId;
        r.reviewedAt = now;
        r.rejectionReasonCn = why;
        change(r, REJECTED, now);
        log(adminUserId, r, "금칙어 반려", why);
    }

    /** 그만 쓰기와 승인 요청 거두기. 막힌 정당한 글을 바로 풀 수 있도록 승인 없이 된다 (IM-1421 A) */
    @Transactional
    public void end(long id, Integer rowVersion, String reason, long adminUserId) {
        String why = DisplayFlowService.text(reason, 167, "까닭");
        DictionaryRow r = lock(id, rowVersion);
        if (!Set.of(ACTIVE, REQUESTED).contains(r.dictionaryStatusCd)) throw state("이미 끝난 것입니다.");
        String work = ACTIVE.equals(r.dictionaryStatusCd) ? "검색 사전 그만 쓰기" : "금칙어 승인 요청 거두기";
        change(r, ENDED, now());
        log(adminUserId, r, work, why);
    }

    /** targetId로 되돌린다. id는 화면에서 본 지금 쓰는 행이고 targetId는 그 앞의 행이어야 한다 */
    @Transactional
    public void restore(long id, Integer rowVersion, long targetId, String reason, long adminUserId) {
        String why = DisplayFlowService.text(reason, 167, "까닭");
        if (!isAncestor(targetId, id)) throw invalid("이 말의 앞 판이 아닙니다.");
        DictionaryRow target = require(mapper.lock(targetId));
        DictionaryRow r = lock(id, rowVersion);
        if (!ACTIVE.equals(r.dictionaryStatusCd)) throw state("쓰는 중인 것만 되돌립니다.");
        if (!restorable(target)) throw state("승인받은 적이 있는 앞 판으로만 되돌립니다.");
        LocalDateTime now = now();
        change(r, ENDED, now);
        try {
            change(target, ACTIVE, now);
        } catch (DuplicateKeyException e) {
            throw duplicate("앞 판의 말이 다른 행에서 쓰이고 있습니다.", null);
        }
        log(adminUserId, target, "검색 사전 되돌리기", why);
    }

    // ---------------------------------------------------------------- 도우미

    /** 상품평과 상품 Q&A에 견준다. 1:1 문의와 검색은 막는 곳이 아니라서 세지 않는다 */
    private Impact impact(DictionaryRow r) {
        List<Map<String, Object>> posts = new ArrayList<>();
        if ("Y".equals(r.reviewAppliedYn)) posts.addAll(mapper.findRecentReviewTexts(IMPACT_POSTS));
        if ("Y".equals(r.qnaAppliedYn)) posts.addAll(mapper.findRecentQnaTexts(IMPACT_POSTS));
        List<BannedWords.Rule> rule = List.of(BannedWordChecker.rule(r));
        int matched = 0;
        List<String> samples = new ArrayList<>();
        for (Map<String, Object> p : posts) {
            String hit = null;
            for (String k : List.of("BODY", "REPLY")) {
                String t = (String) p.get(k);
                if (t == null || hit != null || BannedWords.find(t, rule).isEmpty()) continue;
                hit = t;
            }
            if (hit == null) continue;
            matched++;
            if (samples.size() < SAMPLES && !PersonalInfoPatterns.found(hit)) samples.add(around(hit, BannedWords.find(hit, rule).getFirst().matched()));
        }
        return new Impact(posts.size(), matched, samples);
    }

    private static String around(String text, String matched) {
        String t = text.strip().replaceAll("\\s+", " ");
        if (t.length() <= SAMPLE_LENGTH) return t;
        int at = Math.max(0, t.toLowerCase(Locale.ROOT).indexOf(matched.split(" ")[0]));
        int from = Math.clamp(at - SAMPLE_LENGTH / 2, 0, t.length() - SAMPLE_LENGTH);
        return (from > 0 ? "…" : "") + t.substring(from, from + SAMPLE_LENGTH) + (from + SAMPLE_LENGTH < t.length() ? "…" : "");
    }

    private static DictionaryRow row(Input in) {
        if (in.type() == null || !TYPES.contains(in.type())) throw invalid("유형을 골라 주세요.");
        DictionaryRow r = new DictionaryRow();
        r.dictionaryTypeCd = in.type();
        r.keywordVal = DisplayFlowService.text(in.keyword(), WORD_MAX, "낱말");
        r.normalizedKeywordVal = BannedWords.normalize(r.keywordVal);
        if (r.normalizedKeywordVal.isEmpty() || r.normalizedKeywordVal.length() > WORD_MAX) throw invalid("낱말을 다시 적어 주세요.");
        r.registrationReasonCn = DisplayFlowService.optional(in.why(), 167, "까닭");
        boolean blocked = BLOCKED.equals(in.type());
        if (!SYNONYM.equals(in.type()) && (in.targets() != null && !in.targets().isEmpty() || Boolean.TRUE.equals(in.bidirectional()))) throw invalid("바꿔 찾을 말은 동의어에만 적습니다.");
        if (!blocked && (in.reason() != null || in.method() != null || in.uses() != null && !in.uses().isEmpty() || in.exceptions() != null && !in.exceptions().isEmpty())) throw invalid("막는 까닭과 쓰는 곳은 금칙어에만 정합니다.");
        if (!RECOMMEND.equals(in.type()) && (in.startAt() != null || in.endAt() != null || in.sort() != null && in.sort() != 0)) throw invalid("순서와 보이는 기간은 추천 검색어에만 정합니다.");
        switch (in.type()) {
            case SYNONYM -> {
                r.targetKeywordJson = JSON.writeValueAsString(words(in.targets(), "바꿔 찾을 말", true));
                r.bidirectionalYn = Boolean.TRUE.equals(in.bidirectional()) ? "Y" : "N";
            }
            case RECOMMEND -> {
                r.sortSn = in.sort() == null ? 0 : in.sort();
                if (r.sortSn < 0) throw invalid("순서는 0 이상입니다.");
                if (in.endAt() != null && in.startAt() == null) throw invalid("시작 시각을 정해 주세요.");
                DisplayFlowService.period(in.startAt(), in.endAt(), "보이는 기간");
                r.displayStartAt = in.startAt();
                r.displayEndAt = in.endAt();
            }
            default -> {
                if (r.normalizedKeywordVal.length() < 2) throw invalid("금칙어는 두 글자 이상입니다. 한 글자는 정당한 글을 너무 많이 막습니다.");
                if (in.reason() == null || !REASONS.contains(in.reason())) throw invalid("막는 까닭을 골라 주세요.");
                if (r.registrationReasonCn == null) throw invalid("왜 막는지 적어 주세요.");
                if (in.method() == null || !Set.of("EXACT_WORD", "CONTAINS").contains(in.method())) throw invalid("찾는 방법을 골라 주세요.");
                if (in.uses() == null || in.uses().isEmpty() || !USES.containsAll(in.uses())) throw invalid("쓰는 곳을 하나 이상 골라 주세요.");
                r.blockedReasonCd = in.reason();
                r.matchMethodCd = in.method();
                List<String> except = words(in.exceptions(), "예외 낱말", false);
                for (String e : except) if (!BannedWords.normalize(e).contains(r.normalizedKeywordVal)) throw invalid("예외 낱말에는 금칙어가 들어 있어야 합니다: " + e);
                if (except.stream().anyMatch(e -> BannedWords.normalize(e).equals(r.normalizedKeywordVal))) throw invalid("금칙어와 같은 말은 예외로 둘 수 없습니다.");
                r.exceptionKeywordJson = except.isEmpty() ? null : JSON.writeValueAsString(except);
                r.reviewAppliedYn = in.uses().contains("REVIEW") ? "Y" : "N";
                r.qnaAppliedYn = in.uses().contains("QNA") ? "Y" : "N";
                r.inquiryAppliedYn = in.uses().contains("INQUIRY") ? "Y" : "N";
                r.searchAppliedYn = in.uses().contains("SEARCH") ? "Y" : "N";
            }
        }
        return r;
    }

    private static List<String> words(List<String> raw, String name, boolean required) {
        List<String> out = raw == null ? List.of() : raw.stream().filter(w -> w != null && !w.isBlank()).map(w -> DisplayFlowService.text(w, WORD_MAX, name)).distinct().toList();
        if (required && out.isEmpty()) throw invalid(name + "을 적어 주세요.");
        if (out.size() > LIST_MAX) throw invalid(name + "은 " + LIST_MAX + "개까지입니다.");
        return out;
    }

    private boolean isAncestor(long targetId, long id) {
        Set<Long> seen = new HashSet<>();
        for (Long at = require(mapper.find(id)).previousSearchDictionaryId; at != null && seen.add(at); at = mapper.find(at).previousSearchDictionaryId) if (at == targetId) return true;
        return false;
    }

    private static boolean restorable(DictionaryRow h) {
        return ENDED.equals(h.dictionaryStatusCd) && (!BLOCKED.equals(h.dictionaryTypeCd) || h.reviewedAt != null);
    }

    private void change(DictionaryRow r, String to, LocalDateTime now) {
        String from = r.dictionaryStatusCd;
        r.dictionaryStatusCd = to;
        r.statusChangedAt = now;
        if (mapper.changeStatus(r, from) == 0) throw changed();
        r.rowVer++;
    }

    private DictionaryRow lock(long id, Integer rowVersion) {
        if (rowVersion == null) throw invalid("화면에서 본 행 버전이 필요합니다.");
        DictionaryRow r = require(mapper.lock(id));
        if (r.rowVer != rowVersion) throw changed();
        return r;
    }

    private static void requireRequested(DictionaryRow r) {
        if (!REQUESTED.equals(r.dictionaryStatusCd)) throw state("승인을 기다리는 것이 아닙니다.");
    }

    private static void requireOther(DictionaryRow r, long adminUserId) {
        if (r.registeredByAdminUserId == adminUserId) throw new BusinessException(ErrorCode.DISPLAY_SAME_ADMIN, "자기가 넣은 금칙어는 다른 관리자가 승인하거나 돌려보냅니다.");
    }

    private void log(long adminUserId, DictionaryRow r, String work, String reason) {
        workLog.together(adminUserId, MENU, MENU, r.searchDictionaryId, work, reason == null || reason.isBlank() ? null : reason.strip(), Map.of("유형", r.dictionaryTypeCd, "낱말", r.keywordVal));
    }

    private static Map<String, Object> view(DictionaryRow r) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", r.searchDictionaryId);
        v.put("type", r.dictionaryTypeCd);
        v.put("keyword", r.keywordVal);
        v.put("status", r.dictionaryStatusCd);
        v.put("statusChangedAt", r.statusChangedAt);
        v.put("rowVersion", r.rowVer);
        v.put("why", r.registrationReasonCn);
        v.put("registeredBy", r.registeredByAdminNm);
        v.put("registeredAt", r.getCreatedAt());
        v.put("previousId", r.previousSearchDictionaryId);
        if (BLOCKED.equals(r.dictionaryTypeCd)) {
            v.put("reason", r.blockedReasonCd);
            v.put("method", r.matchMethodCd);
            v.put("exceptions", list(r.exceptionKeywordJson));
            List<String> uses = new ArrayList<>();
            if ("Y".equals(r.reviewAppliedYn)) uses.add("REVIEW");
            if ("Y".equals(r.qnaAppliedYn)) uses.add("QNA");
            if ("Y".equals(r.inquiryAppliedYn)) uses.add("INQUIRY");
            if ("Y".equals(r.searchAppliedYn)) uses.add("SEARCH");
            v.put("uses", uses);
            v.put("impactCheckedAt", r.impactCheckedAt);
            v.put("impactCheckedCnt", r.impactCheckedCnt);
            v.put("impactMatchedCnt", r.impactMatchedCnt);
            v.put("reviewedBy", r.reviewedByAdminNm);
            v.put("reviewedAt", r.reviewedAt);
            v.put("rejectionReason", r.rejectionReasonCn);
        } else if (SYNONYM.equals(r.dictionaryTypeCd)) {
            v.put("targets", list(r.targetKeywordJson));
            v.put("bidirectional", "Y".equals(r.bidirectionalYn));
        } else {
            v.put("sort", r.sortSn);
            v.put("startAt", r.displayStartAt);
            v.put("endAt", r.displayEndAt);
        }
        return v;
    }

    private static List<String> list(String json) {
        return json == null ? List.of() : List.of(JSON.readValue(json, String[].class));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static DictionaryRow require(DictionaryRow r) {
        if (r == null) throw new BusinessException(ErrorCode.DICTIONARY_NOT_FOUND, "없는 낱말입니다.");
        return r;
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.DISPLAY_INPUT_INVALID, message);
    }

    private static BusinessException state(String message) {
        return new BusinessException(ErrorCode.DISPLAY_STATE_CONFLICT, message);
    }

    private static BusinessException changed() {
        return state("다른 관리자가 먼저 바꿨습니다. 다시 불러와 주세요.");
    }

    private static BusinessException duplicate(String message, DictionaryRow same) {
        return new BusinessException(ErrorCode.DICTIONARY_DUPLICATE, message, same == null ? Map.of() : Map.of("id", same.searchDictionaryId));
    }
}
