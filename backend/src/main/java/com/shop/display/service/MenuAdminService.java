package com.shop.display.service;

import com.shop.admin.web.AdminWorkLog;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.persistence.NamedLock;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.display.domain.MenuRows.*;
import com.shop.display.mapper.DisplayMapper;
import com.shop.display.mapper.MenuMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 고객 메뉴의 관리 (PM-401 A). 승인 없이 바로 바뀌므로 바꾼 사람과 앞뒤 값을 작업 로그에 함께 커밋한다 */
@Service
public class MenuAdminService {

    static final String TABLE = "PRM_DISPLAY_CATEGORY";
    private static final Pattern CODE = Pattern.compile("[a-z0-9-]{2,20}");
    private static final Set<String> SORTS = Set.of("NEW", "PRICE_ASC"), STOPS = Set.of("MERGED", "RESTRUCTURED", "SEASON_END", "OTHER"), TYPES = Set.of("CATEGORY", "GENDER", "BRAND", "SEASON"),
            GENDERS = Set.of("MALE", "FEMALE", "UNISEX"), INCLUSIONS = Set.of("INCLUDE", "EXCLUDE");
    /** 구현 상수 */
    private static final int RULE_MAX = 50, ITEM_MAX = 500, PIN_MAX = 20;

    public record MenuInput(Integer rowVersion, String parentPath, String code, String name, String nameEn, Integer sort, String defaultSort, Long responsibleAdminUserId) {}
    public record StopInput(Integer rowVersion, String reason, String detail, Long successorId) {}
    /** targetId는 관리 분류·브랜드·시즌의 번호, 성별이면 gender */
    public record RuleInput(String type, String inclusion, Long targetId, String gender, LocalDateTime startAt, LocalDateTime endAt, Boolean on, String reason) {}
    public record RulesInput(Integer rowVersion, List<RuleInput> rules) {}
    public record ItemInput(Long styleId, String inclusion, Integer pin, LocalDateTime pinStartAt, LocalDateTime pinEndAt, LocalDateTime endAt, String reason) {}
    public record ItemsInput(Integer rowVersion, List<ItemInput> items) {}

    private final MenuMapper mapper;
    private final DisplayMapper display;
    private final MenuService menus;
    private final DisplayFlowService flow;
    private final NamedLock locks;
    private final AdminWorkLog workLog;

    public MenuAdminService(MenuMapper mapper, DisplayMapper display, MenuService menus, DisplayFlowService flow, NamedLock locks, AdminWorkLog workLog) {
        this.mapper = mapper;
        this.display = display;
        this.menus = menus;
        this.flow = flow;
        this.locks = locks;
        this.workLog = workLog;
    }

    // ---------------------------------------------------------------- 조회

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list() {
        LocalDateTime now = flow.now();
        List<MenuStyle> visible = mapper.findVisibleStyles(now, SalesChannel.PC.name());
        Map<Long, List<Rule>> rules = mapper.findRules(null).stream().collect(Collectors.groupingBy(r -> r.displayCategoryId));
        Map<Long, List<MenuItem>> items = mapper.findItems(null).stream().collect(Collectors.groupingBy(i -> i.displayCategoryId));
        List<Map<String, Object>> out = new ArrayList<>();
        for (Menu m : mapper.findMenus()) {
            Map<String, Object> x = head(m);
            List<Rule> mine = rules.getOrDefault(m.displayCategoryId, List.of());
            x.put("liveRuleCnt", mine.stream().filter(r -> MenuService.on(r, now)).count());
            x.put("productCnt", MenuService.select(visible, mine, items.getOrDefault(m.displayCategoryId, List.of()), now).stream().filter(s -> s.hasColor).count());
            out.add(x);
        }
        return out;
    }

    private static Map<String, Object> head(Menu m) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("menuId", m.displayCategoryId);
        x.put("path", m.displayCategoryPathKeyVal);
        x.put("parentPath", m.parentPathKeyVal);
        x.put("level", MenuService.level(m));
        x.put("name", m.displayCategoryNm);
        x.put("nameEn", m.displayCategoryEnNm);
        x.put("sort", m.sortSn);
        x.put("used", "Y".equals(m.useYn));
        x.put("rowVersion", m.rowVer);
        return x;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(long id) {
        Menu m = mapper.find(id);
        if (m == null) throw none();
        LocalDateTime now = flow.now();
        List<Rule> rules = mapper.findRules(List.of(id));
        List<MenuItem> items = mapper.findItems(List.of(id));
        List<MenuStyle> chosen = MenuService.select(mapper.findVisibleStyles(now, SalesChannel.PC.name()), rules, items, now);
        Set<Long> shown = chosen.stream().map(s -> s.styleId).collect(Collectors.toSet());
        Map<String, Object> x = head(m);
        x.put("defaultSort", m.defaultSortMethodCd);
        x.put("statusChangedAt", m.useStatusChangedAt);
        x.put("stopReason", m.stopReasonCd);
        x.put("stopDetail", m.stopReasonCn);
        x.put("successorId", m.successorDisplayCategoryId);
        Menu next = m.successorDisplayCategoryId == null ? null : mapper.find(m.successorDisplayCategoryId);
        x.put("successorPath", next == null ? null : next.displayCategoryPathKeyVal);
        x.put("redirectPath", "Y".equals(m.useYn) ? null : menus.resolve(m));
        x.put("responsibleAdminUserId", m.responsibleAdminUserId);
        x.put("responsibleAdminName", m.responsibleAdminUserId == null ? null : display.findAdminNm(m.responsibleAdminUserId));
        x.put("productCnt", chosen.stream().filter(s -> s.hasColor).count());
        x.put("rules", rules.stream().map(r -> {
            Map<String, Object> y = new LinkedHashMap<>();
            y.put("type", r.ruleConditionTypeCd);
            y.put("inclusion", r.inclusionTypeCd);
            y.put("targetId", r.categoryId != null ? r.categoryId : r.brandId != null ? r.brandId : r.seasonId);
            y.put("gender", r.targetGenderCd);
            y.put("targetName", r.targetNm);
            y.put("startAt", r.applyStartAt);
            y.put("endAt", r.applyEndAt);
            y.put("on", "Y".equals(r.useYn));
            y.put("live", MenuService.on(r, now));
            y.put("reason", r.registrationReasonCn);
            y.put("registeredByName", r.registeredByAdminUserId == null ? null : display.findAdminNm(r.registeredByAdminUserId));
            return y;
        }).toList());
        x.put("items", items.stream().map(i -> {
            Map<String, Object> y = new LinkedHashMap<>();
            y.put("styleId", i.styleId);
            y.put("styleNo", i.styleNo);
            y.put("styleName", i.styleNm);
            y.put("inclusion", i.inclusionTypeCd);
            y.put("pin", i.pinSn);
            y.put("pinStartAt", i.pinStartAt);
            y.put("pinEndAt", i.pinEndAt);
            y.put("endAt", i.applyEndAt);
            y.put("reason", i.exceptionReasonCn);
            y.put("visible", shown.contains(i.styleId));
            return y;
        }).toList());
        return x;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> options() {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("categories", mapper.findCategoryOptions());
        x.put("brands", mapper.findBrandOptions());
        x.put("seasons", mapper.findSeasonOptions());
        x.put("admins", mapper.findAdminOptions());
        x.put("defaultSorts", List.of("NEW", "PRICE_ASC"));
        return x;
    }

    /** 저장하기 전에 몇 개가 되는지 본다 */
    @Transactional(readOnly = true)
    public Map<String, Object> preview(long id, List<RuleInput> input) {
        if (mapper.find(id) == null) throw none();
        LocalDateTime now = flow.now();
        List<Rule> rules = rules(id, input, List.of(), 0);
        Map<Long, String> paths = mapper.findCategoryOptions().stream().collect(Collectors.toMap(c -> ((Number) c.get("id")).longValue(), c -> String.valueOf(c.get("path"))));
        rules.forEach(r -> r.categoryPath = r.categoryId == null ? null : paths.getOrDefault(r.categoryId, "-"));
        List<MenuStyle> chosen = MenuService.select(mapper.findVisibleStyles(now, SalesChannel.PC.name()), rules, mapper.findItems(List.of(id)), now);
        return Map.of("productCnt", chosen.stream().filter(s -> s.hasColor).count(), "styleNos", chosen.stream().limit(20).map(s -> s.styleNo).toList());
    }

    // ---------------------------------------------------------------- 메뉴

    @Transactional
    public long create(MenuInput in, long adminUserId) {
        locks.lock(List.of("DISPLAY_MENU"));   // 같은 경로를 두 번 만드는 것과, 만드는 사이 위의 메뉴가 중지되는 것을 막는다
        if (in.code() == null || !CODE.matcher(in.code()).matches()) throw DisplayFlowService.invalid("주소는 영문 소문자, 숫자, 하이픈으로 2자에서 20자까지입니다.");
        Menu m = new Menu();
        String parent = in.parentPath() == null || in.parentPath().isBlank() ? null : in.parentPath();
        if (parent == null) m.depth1Cd = in.code();
        else {
            Menu p = mapper.findByPath(parent);
            if (p == null || MenuService.level(p) == 3) throw DisplayFlowService.invalid("위의 메뉴가 없거나 더 내려갈 수 없습니다. 메뉴는 3단계까지입니다.");
            if (!"Y".equals(p.useYn)) throw DisplayFlowService.state("위의 메뉴가 중지됐습니다.");
            m.depth1Cd = p.depth1Cd;
            m.depth2Cd = p.depth2Cd == null ? in.code() : p.depth2Cd;
            m.depth3Cd = p.depth2Cd == null ? null : in.code();
        }
        if (mapper.findByPath((parent == null ? "" : parent + "/") + in.code()) != null) throw DisplayFlowService.state("이미 있는 주소입니다.");
        fill(m, in);
        mapper.insert(m);
        log(adminUserId, m.displayCategoryId, "메뉴 만들기", null, Map.of("주소", (parent == null ? "" : parent + "/") + in.code()));
        return m.displayCategoryId;
    }

    /** 주소는 만든 뒤 바꾸지 않는다: 즐겨찾기와 검색 결과가 끊긴다 */
    @Transactional
    public void update(long id, MenuInput in, long adminUserId) {
        Menu m = lock(id, in.rowVersion());
        Map<String, Object> before = view(m);
        fill(m, in);
        save(m);
        log(adminUserId, id, "메뉴 수정", null, Map.of("전", before, "후", view(m)));
    }

    private void fill(Menu m, MenuInput in) {
        m.displayCategoryNm = DisplayFlowService.text(in.name(), 34, "이름");
        m.displayCategoryEnNm = DisplayFlowService.text(in.nameEn(), 50, "고객에게 보일 영문 이름");
        m.sortSn = in.sort() == null ? 0 : in.sort();
        if (m.sortSn < 0) throw DisplayFlowService.invalid("순서는 0부터입니다.");
        m.defaultSortMethodCd = in.defaultSort() == null ? "NEW" : in.defaultSort();
        if (!SORTS.contains(m.defaultSortMethodCd)) throw DisplayFlowService.invalid("기본 정렬은 신상품순이나 낮은 가격순입니다.");
        if (in.responsibleAdminUserId() != null && mapper.countActiveAdmin(in.responsibleAdminUserId()) == 0) throw DisplayFlowService.invalid("담당자로 정할 수 없는 관리자입니다.");
        m.responsibleAdminUserId = in.responsibleAdminUserId();
    }

    private static Map<String, Object> view(Menu m) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("이름", m.displayCategoryNm);
        x.put("영문 이름", m.displayCategoryEnNm);
        x.put("순서", m.sortSn);
        x.put("기본 정렬", m.defaultSortMethodCd);
        x.put("담당", m.responsibleAdminUserId);
        return x;
    }

    @Transactional
    public void stop(long id, StopInput in, long adminUserId) {
        locks.lock(List.of("DISPLAY_MENU"));
        Menu m = lock(id, in.rowVersion());
        if (!"Y".equals(m.useYn)) throw DisplayFlowService.state("이미 중지한 메뉴입니다.");
        if (in.reason() == null || !STOPS.contains(in.reason())) throw DisplayFlowService.invalid("중지하는 까닭을 골라 주세요.");
        if (mapper.findMenus().stream().anyMatch(x -> m.displayCategoryPathKeyVal.equals(x.parentPathKeyVal) && "Y".equals(x.useYn))) throw DisplayFlowService.state("아래 메뉴를 먼저 중지해 주세요.");
        if (in.successorId() != null) {
            Menu next = mapper.find(in.successorId());
            if (next == null || next.displayCategoryId == id || !"Y".equals(next.useYn)) throw DisplayFlowService.invalid("대신 열 메뉴는 쓰는 중인 다른 메뉴여야 합니다.");
        }
        m.useYn = "N";
        m.useStatusChangedAt = flow.now();
        m.stopReasonCd = in.reason();
        m.stopReasonCn = "OTHER".equals(in.reason()) ? DisplayFlowService.text(in.detail(), 167, "중지하는 까닭") : DisplayFlowService.optional(in.detail(), 167, "중지하는 까닭");
        m.successorDisplayCategoryId = in.successorId();
        save(m);
        Map<String, Object> more = new LinkedHashMap<>();
        more.put("까닭", m.stopReasonCd);
        more.put("대신 열 메뉴", m.successorDisplayCategoryId);
        log(adminUserId, id, "메뉴 중지", m.stopReasonCn, more);
    }

    @Transactional
    public void resume(long id, Integer rowVersion, long adminUserId) {
        locks.lock(List.of("DISPLAY_MENU"));
        Menu m = lock(id, rowVersion);
        if ("Y".equals(m.useYn)) throw DisplayFlowService.state("쓰는 중인 메뉴입니다.");
        if (m.parentPathKeyVal != null && !"Y".equals(mapper.findByPath(m.parentPathKeyVal).useYn)) throw DisplayFlowService.state("위의 메뉴를 먼저 다시 써 주세요.");
        m.useYn = "Y";
        m.useStatusChangedAt = flow.now();
        m.stopReasonCd = null;
        m.stopReasonCn = null;
        m.successorDisplayCategoryId = null;
        save(m);
        log(adminUserId, id, "메뉴 다시 쓰기", null, Map.of());
    }

    // ---------------------------------------------------------------- 조건과 직접 고른 상품. 통째로 바꾼다

    @Transactional
    public void rules(long id, RulesInput in, long adminUserId) {
        Menu m = lock(id, in.rowVersion());
        List<Rule> before = mapper.findRules(List.of(id)), after = rules(id, in.rules(), before, adminUserId);
        save(m);
        mapper.deleteRules(id);
        Actor by = ActorContext.current();
        if (!after.isEmpty()) mapper.insertRules(after, by.type().name(), by.id(), flow.now());
        log(adminUserId, id, "메뉴 조건 바꾸기", null, Map.of("전", before.stream().map(MenuAdminService::view).toList(), "후", after.stream().map(MenuAdminService::view).toList()));
    }

    private static Map<String, Object> view(Rule r) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("종류", r.ruleConditionTypeCd);
        x.put("넣기/빼기", r.inclusionTypeCd);
        x.put("대상", key(r));
        x.put("시작", r.applyStartAt == null ? null : r.applyStartAt.toString());
        x.put("끝", r.applyEndAt == null ? null : r.applyEndAt.toString());
        x.put("켬", r.useYn);
        x.put("까닭", r.registrationReasonCn);
        return x;
    }

    private static String key(Rule r) {
        return r.targetGenderCd != null ? r.targetGenderCd : String.valueOf(r.categoryId != null ? r.categoryId : r.brandId != null ? r.brandId : r.seasonId);
    }

    private List<Rule> rules(long id, List<RuleInput> input, List<Rule> before, long adminUserId) {
        List<RuleInput> list = input == null ? List.of() : input;
        if (list.size() > RULE_MAX) throw DisplayFlowService.invalid("조건은 " + RULE_MAX + "개까지입니다.");
        Map<String, Rule> old = before.stream().collect(Collectors.toMap(r -> r.ruleConditionTypeCd + ":" + key(r), Function.identity()));
        Map<String, Rule> out = new LinkedHashMap<>();
        for (RuleInput i : list) {
            if (i == null || i.type() == null || !TYPES.contains(i.type()) || i.inclusion() == null || !INCLUSIONS.contains(i.inclusion())) throw DisplayFlowService.invalid("조건의 종류와 넣기·빼기를 골라 주세요.");
            Rule r = new Rule();
            r.displayCategoryId = id;
            r.ruleConditionTypeCd = i.type();
            r.inclusionTypeCd = i.inclusion();
            if ("GENDER".equals(i.type()) ? i.gender() == null || !GENDERS.contains(i.gender()) : i.targetId() == null) throw DisplayFlowService.invalid("조건의 대상을 골라 주세요.");
            switch (i.type()) {
                case "CATEGORY" -> r.categoryId = i.targetId();
                case "GENDER" -> r.targetGenderCd = i.gender();
                case "BRAND" -> r.brandId = i.targetId();
                default -> r.seasonId = i.targetId();
            }
            DisplayFlowService.period(i.startAt(), i.endAt(), "조건의 기간");
            r.applyStartAt = i.startAt();
            r.applyEndAt = i.endAt();
            r.useYn = Boolean.FALSE.equals(i.on()) ? "N" : "Y";
            r.registrationReasonCn = "EXCLUDE".equals(i.inclusion()) ? DisplayFlowService.text(i.reason(), 167, "빼는 까닭") : DisplayFlowService.optional(i.reason(), 167, "까닭");
            String k = i.type() + ":" + key(r);
            r.registeredByAdminUserId = old.containsKey(k) ? old.get(k).registeredByAdminUserId : Long.valueOf(adminUserId);   // 처음 넣은 사람을 남긴다
            if (out.put(k, r) != null) throw DisplayFlowService.invalid("같은 조건이 두 번 있습니다.");
        }
        for (String type : List.of("CATEGORY", "BRAND", "SEASON")) {
            Set<Long> ids = list.stream().filter(i -> type.equals(i.type())).map(RuleInput::targetId).collect(Collectors.toSet());
            if (!ids.isEmpty() && mapper.existing(type, ids).size() != ids.size()) throw DisplayFlowService.invalid("없는 대상이 있습니다.");
        }
        return List.copyOf(out.values());
    }

    @Transactional
    public void items(long id, ItemsInput in, long adminUserId) {
        Menu m = lock(id, in.rowVersion());
        List<ItemInput> list = in.items() == null ? List.of() : in.items();
        if (list.size() > ITEM_MAX) throw DisplayFlowService.invalid("직접 고르는 상품은 " + ITEM_MAX + "개까지입니다.");
        Set<Long> styles = new HashSet<>();
        List<MenuItem> after = new ArrayList<>();
        for (ItemInput i : list) {
            if (i == null || i.styleId() == null || i.inclusion() == null || !INCLUSIONS.contains(i.inclusion())) throw DisplayFlowService.invalid("상품과 넣기·빼기를 골라 주세요.");
            if (!styles.add(i.styleId())) throw DisplayFlowService.invalid("같은 상품이 두 번 있습니다.");
            if (i.pin() == null ? i.pinStartAt() != null || i.pinEndAt() != null : i.pin() < 1 || i.pin() > PIN_MAX || "EXCLUDE".equals(i.inclusion())) throw DisplayFlowService.invalid("맨 앞 고정은 넣은 상품에 1부터 " + PIN_MAX + "까지 정합니다.");
            DisplayFlowService.period(i.pinStartAt(), i.pinEndAt(), "고정 기간");
            MenuItem x = new MenuItem();
            x.displayCategoryId = id;
            x.styleId = i.styleId();
            x.inclusionTypeCd = i.inclusion();
            x.pinSn = i.pin();
            x.pinStartAt = i.pinStartAt();
            x.pinEndAt = i.pinEndAt();
            x.applyEndAt = i.endAt();
            x.exceptionReasonCn = "EXCLUDE".equals(i.inclusion()) ? DisplayFlowService.text(i.reason(), 167, "빼는 까닭") : DisplayFlowService.optional(i.reason(), 167, "까닭");
            for (MenuItem y : after) if (x.pinSn != null && x.pinSn.equals(y.pinSn) && before(x.pinStartAt, y.pinEndAt) && before(y.pinStartAt, x.pinEndAt)) throw DisplayFlowService.invalid("같은 자리에 고정한 기간이 겹칩니다.");
            after.add(x);
        }
        if (!styles.isEmpty() && mapper.existing("STYLE", styles).size() != styles.size()) throw DisplayFlowService.invalid("없는 상품이 있습니다.");
        List<MenuItem> before = mapper.findItems(List.of(id));
        save(m);
        mapper.deleteItems(id);
        Actor by = ActorContext.current();
        if (!after.isEmpty()) mapper.insertItems(after, by.type().name(), by.id(), flow.now());
        log(adminUserId, id, "메뉴 상품 바꾸기", null, Map.of("전", before.stream().map(MenuAdminService::view).toList(), "후", after.stream().map(MenuAdminService::view).toList()));
    }

    private static boolean before(LocalDateTime start, LocalDateTime end) {
        return start == null || end == null || start.isBefore(end);
    }

    private static String view(MenuItem i) {
        return i.styleId + " " + i.inclusionTypeCd + (i.pinSn == null ? "" : " 고정 " + i.pinSn);
    }

    // ----------------------------------------------------------------

    private Menu lock(long id, Integer rowVersion) {
        if (rowVersion == null) throw DisplayFlowService.invalid("화면을 다시 불러온 뒤 처리해 주세요.");
        Menu m = mapper.lock(id);
        if (m == null) throw none();
        if (m.rowVer != rowVersion) throw new RowVersionConflictException(TABLE, id);
        return m;
    }

    private void save(Menu m) {
        if (mapper.update(m) == 0) throw new RowVersionConflictException(TABLE, m.displayCategoryId);
    }

    private void log(long adminUserId, long id, String work, String reason, Map<String, Object> more) {
        workLog.together(adminUserId, TABLE, TABLE, id, work, reason, more);
    }

    private static BusinessException none() {
        return new BusinessException(ErrorCode.MENU_NOT_FOUND, "메뉴가 없습니다.");
    }
}
