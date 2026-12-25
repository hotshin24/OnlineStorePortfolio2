package com.shop.display.service;

import com.shop.admin.web.ActionView;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.history.StatusHistory;
import com.shop.common.persistence.DbErrors;
import com.shop.common.persistence.NamedLock;
import com.shop.common.persistence.RowVersionConflictException;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.display.domain.DisplayRows.Flow;
import com.shop.display.domain.DisplayRows.Kind;
import com.shop.display.domain.HomeRows.*;
import com.shop.display.mapper.DisplayMapper;
import com.shop.display.mapper.HomeMapper;
import com.shop.display.mapper.MenuMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 메인 화면의 판 (PM-199 A). 승인한 판은 고치지 않는다: 고치려면 베낀 새 판을 만들고 다른 관리자가 한 화면 전체를 승인한다.
 * 그래서 게시 버전을 따로 만들지 않고, 되돌리기는 예전 판을 베낀 새 판이다.
 */
@Service
public class HomePageService {

    private static final Kind KIND = Kind.PAGE;
    /** 구현 상수 */
    private static final int SECTION_MAX = 30, ITEM_MAX = 40;
    private static final Set<String> TYPES = Set.of("BANNER", "PRODUCT_LIST", "AUTO", "EXHIBITION_LIST", "TEXT"), LAYOUTS = Set.of("HERO", "IMAGE_LEFT", "IMAGE_RIGHT", "TILE"), GENDERS = Set.of("MALE", "FEMALE", "UNISEX");
    private static final Pattern INSIDE = Pattern.compile("/([A-Za-z0-9?#_-]\\S*)?"), LINK = Pattern.compile("(/([A-Za-z0-9?#_-]\\S*)?|https://\\S+)");

    /** 여는 곳은 상품, 기획전, 콘텐츠, 메뉴, 주소 가운데 하나 */
    public record ItemInput(Long styleId, Long styleColorId, Long exhibitionId, Long contentId, Long menuId, String url, String title, String text, String button, String pcImage, String mobileImage, String alt,
                            LocalDateTime startAt, LocalDateTime endAt) {}
    public record SectionInput(String type, String layout, String title, String text, String moreUrl, Long menuId, String gender, Integer limit, LocalDateTime startAt, LocalDateTime endAt, List<String> channels, List<ItemInput> items) {}
    public record Input(Integer rowVersion, String name, String changeReason, String metaTitle, String metaDescription, String shareImage, LocalDateTime startAt, LocalDateTime endAt, List<SectionInput> sections) {}

    private final HomeMapper mapper;
    private final DisplayMapper display;
    private final MenuMapper menus;
    private final DisplayFlowService flow;
    private final StatusHistory history;
    private final NamedLock locks;

    public HomePageService(HomeMapper mapper, DisplayMapper display, MenuMapper menus, DisplayFlowService flow, StatusHistory history, NamedLock locks) {
        this.mapper = mapper;
        this.display = display;
        this.menus = menus;
        this.flow = flow;
        this.history = history;
        this.locks = locks;
    }

    // ---------------------------------------------------------------- 저장

    /** @param copyOf 베낄 판. 없으면 지금 보이는 판, 그것도 없으면 빈 판 */
    @Transactional
    public long create(Long copyOf, long adminUserId) {
        locks.lock(List.of("DISPLAY_PAGE:HOME"));
        LocalDateTime now = flow.now();
        Long from = copyOf != null ? copyOf : mapper.findShown(now);
        HomePage old = from == null ? null : load(from);
        HomePage p = new HomePage();
        p.pageVer = mapper.maxVer() + 1;
        p.pageNm = "메인 " + p.pageVer + "판";
        p.writtenByAdminUserId = adminUserId;
        if (old != null) {
            p.previousDisplayPageId = from;
            p.metaTitleNm = old.metaTitleNm;
            p.metaDesc = old.metaDesc;
            p.shareImageUrl = old.shareImageUrl;
        }
        mapper.insert(p);
        if (old != null) insert(p.displayPageId, old.sections, now);
        flow.logWrite(KIND, p.displayPageId, adminUserId, DisplayFlowService.CREATED);
        return p.displayPageId;
    }

    /** 구역과 칸은 통째로 바꾼다. 작성 상태에서만 */
    @Transactional
    public void update(long id, Input in, long adminUserId) {
        LocalDateTime now = flow.now();
        Flow f = flow.lock(KIND, id, in.rowVersion());
        if (!"DRAFT".equals(f.status)) throw DisplayFlowService.state("작성 중인 판만 고칠 수 있습니다. 승인한 판은 베껴서 새 판을 만들어 주세요.");
        HomePage p = mapper.find(id);
        p.pageNm = DisplayFlowService.text(in.name(), 100, "이름");
        p.changeReasonCn = DisplayFlowService.optional(in.changeReason(), 167, "바꾼 내용과 이유");
        p.metaTitleNm = DisplayFlowService.optional(in.metaTitle(), 100, "검색용 제목");
        p.metaDesc = DisplayFlowService.optional(in.metaDescription(), 200, "검색용 설명");
        p.shareImageUrl = ContentService.image(in.shareImage());
        if (in.endAt() != null && in.startAt() == null) throw DisplayFlowService.invalid("끝나는 시각을 정하려면 시작 시각도 필요합니다.");
        DisplayFlowService.period(in.startAt(), in.endAt(), "노출 기간");
        p.displayStartAt = in.startAt();
        p.displayEndAt = in.endAt();
        List<HomeSection> sections = sections(in.sections());
        mapper.update(p);
        mapper.deleteItems(id);
        mapper.deleteSections(id);
        insert(id, sections, now);
        f.writtenBy = adminUserId;
        save(f, now);
        flow.logWrite(KIND, id, adminUserId, DisplayFlowService.UPDATED);
    }

    private void insert(long id, List<HomeSection> sections, LocalDateTime now) {
        Actor by = ActorContext.current();
        for (HomeSection s : sections) {
            s.displaySectionId = null;
            s.displayPageId = id;
            mapper.insertSection(s);
            if (!s.items.isEmpty()) mapper.insertItems(s.displaySectionId, s.sectionTypeCd, s.items, by.type().name(), by.id(), now);
        }
    }

    private List<HomeSection> sections(List<SectionInput> input) {
        List<SectionInput> list = input == null ? List.of() : input;
        if (list.size() > SECTION_MAX) throw DisplayFlowService.invalid("구역은 " + SECTION_MAX + "개까지입니다.");
        List<HomeSection> out = new ArrayList<>();
        for (SectionInput i : list) {
            if (i == null || i.type() == null || !TYPES.contains(i.type())) throw DisplayFlowService.invalid("구역의 종류를 골라 주세요.");
            boolean banner = "BANNER".equals(i.type()), auto = "AUTO".equals(i.type());
            HomeSection s = new HomeSection();
            s.sectionTypeCd = i.type();
            if (banner ? i.layout() == null || !LAYOUTS.contains(i.layout()) : i.layout() != null) throw DisplayFlowService.invalid("배너의 모양을 골라 주세요. 모양은 배너에만 있습니다.");
            s.bannerLayoutCd = i.layout();
            s.sectionTitleNm = DisplayFlowService.optional(i.title(), 50, "구역 제목");
            s.sectionTextCn = "TEXT".equals(i.type()) ? DisplayFlowService.text(i.text(), 667, "글") : DisplayFlowService.optional(i.text(), 667, "글");
            s.moreLinkUrl = url(i.moreUrl(), INSIDE, "전체 보기는 우리 사이트 안의 주소(/로 시작)만 넣을 수 있습니다.");
            if (auto ? i.limit() == null || i.limit() < 1 || i.limit() > 40 : i.limit() != null || i.menuId() != null || i.gender() != null) throw DisplayFlowService.invalid("신상품 줄의 개수는 1부터 40까지입니다. 개수, 메뉴, 성별은 신상품 줄에만 있습니다.");
            if (i.gender() != null && !GENDERS.contains(i.gender())) throw DisplayFlowService.invalid("성별을 골라 주세요.");
            s.autoSourceDisplayCategoryId = i.menuId();
            s.autoTargetGenderCd = i.gender();
            s.autoItemLimitCnt = i.limit();
            if (i.endAt() != null && i.startAt() == null) throw DisplayFlowService.invalid("구역이 끝나는 시각을 정하려면 시작 시각도 필요합니다.");
            DisplayFlowService.period(i.startAt(), i.endAt(), "구역 기간");
            s.displayStartAt = i.startAt();
            s.displayEndAt = i.endAt();
            s.displayChannelJson = ExhibitionService.channels(i.channels());
            s.sortSn = out.size();
            List<ItemInput> items = i.items() == null ? List.of() : i.items();
            if (items.size() > ITEM_MAX) throw DisplayFlowService.invalid("한 구역의 칸은 " + ITEM_MAX + "개까지입니다.");
            if (!items.isEmpty() && (auto || "TEXT".equals(i.type()))) throw DisplayFlowService.invalid("신상품 줄과 글에는 칸을 넣지 않습니다.");
            for (ItemInput x : items) s.items.add(item(i.type(), x, s.items.size()));
            out.add(s);
        }
        requireTargets(out);
        return out;
    }

    private static HomeItem item(String type, ItemInput i, int sort) {
        if (i == null) throw DisplayFlowService.invalid("빈 칸이 있습니다.");
        long targets = java.util.stream.Stream.of(i.styleId(), i.exhibitionId(), i.contentId(), i.menuId(), i.url()).filter(Objects::nonNull).count();
        if (targets != 1 || i.styleColorId() != null && i.styleId() == null) throw DisplayFlowService.invalid("칸이 여는 곳을 하나만 정해 주세요.");
        if ("PRODUCT_LIST".equals(type) && i.styleId() == null) throw DisplayFlowService.invalid("상품 줄에는 상품만 넣습니다.");
        if ("EXHIBITION_LIST".equals(type) && i.exhibitionId() == null) throw DisplayFlowService.invalid("기획전 줄에는 기획전만 넣습니다.");
        HomeItem x = new HomeItem();
        x.styleId = i.styleId();
        x.styleColorId = i.styleColorId();
        x.exhibitionId = i.exhibitionId();
        x.displayContentId = i.contentId();
        x.linkDisplayCategoryId = i.menuId();
        x.linkUrl = url(i.url(), LINK, "주소는 우리 사이트 안의 주소(/로 시작)나 https:// 로 시작하는 주소입니다.");
        x.itemTitleNm = DisplayFlowService.optional(i.title(), 100, "문구");
        x.itemTextCn = DisplayFlowService.optional(i.text(), 667, "글");
        x.buttonLabelNm = DisplayFlowService.optional(i.button(), 50, "단추 글자");
        x.pcImageUrl = ContentService.image(i.pcImage());
        x.mobileImageUrl = ContentService.image(i.mobileImage());
        x.alternativeTextCn = DisplayFlowService.optional(i.alt(), 167, "사진의 설명");
        if ("BANNER".equals(type) && (x.pcImageUrl == null || x.mobileImageUrl == null)) throw DisplayFlowService.invalid("배너에는 PC 사진과 모바일 사진이 모두 필요합니다.");
        if ((x.pcImageUrl != null || x.mobileImageUrl != null) && x.alternativeTextCn == null) throw DisplayFlowService.invalid("사진의 설명을 적어 주세요.");
        if (i.endAt() != null && i.startAt() == null) throw DisplayFlowService.invalid("칸이 끝나는 시각을 정하려면 시작 시각도 필요합니다.");
        DisplayFlowService.period(i.startAt(), i.endAt(), "칸의 기간");
        x.displayStartAt = i.startAt();
        x.displayEndAt = i.endAt();
        x.sortSn = sort;
        return x;
    }

    private static String url(String raw, Pattern allowed, String message) {
        if (raw == null || raw.isBlank()) return null;
        String u = raw.strip();
        if (u.length() > 500 || !allowed.matcher(u).matches()) throw DisplayFlowService.invalid(message);
        return u;
    }

    private void requireTargets(List<HomeSection> sections) {
        List<HomeItem> items = sections.stream().flatMap(s -> s.items.stream()).toList();
        exist("STYLE", items.stream().map(i -> i.styleId));
        exist("EXHIBITION", items.stream().map(i -> i.exhibitionId));
        exist("CONTENT", items.stream().map(i -> i.displayContentId));
        exist("MENU", java.util.stream.Stream.concat(items.stream().map(i -> i.linkDisplayCategoryId), sections.stream().map(s -> s.autoSourceDisplayCategoryId)));
        List<HomeItem> colored = items.stream().filter(i -> i.styleColorId != null).toList();
        if (colored.isEmpty()) return;
        Set<String> pairs = display.findPairs(colored.stream().map(i -> i.styleId).distinct().toList()).stream().map(p -> p.get("styleId") + ":" + p.get("styleColorId")).collect(Collectors.toSet());
        if (colored.stream().anyMatch(i -> !pairs.contains(i.styleId + ":" + i.styleColorId))) throw DisplayFlowService.invalid("그 상품의 컬러가 아닙니다.");
    }

    private void exist(String type, java.util.stream.Stream<Long> ids) {
        Set<Long> all = ids.filter(Objects::nonNull).collect(Collectors.toSet());
        if (!all.isEmpty() && menus.existing(type, all).size() != all.size()) throw DisplayFlowService.invalid("없는 상품이나 기획전, 콘텐츠, 메뉴가 있습니다.");
    }

    // ---------------------------------------------------------------- 처리

    @Transactional
    public void requestReview(long id, Integer rowVersion) {
        Flow f = flow.lock(KIND, id, rowVersion);
        if (!Set.of("DRAFT", "EMERGENCY_HIDDEN").contains(f.status)) throw DisplayFlowService.state("검수를 요청할 수 없는 상태입니다.");
        requireReady(load(id));
        LocalDateTime now = flow.now();
        requireAhead(f, now);
        f.reviewRequestedAt = now;
        f.rejectionReason = null;
        f.revocationReason = null;
        change(f, "IN_REVIEW", null, now);
    }

    @Transactional
    public void reject(long id, Integer rowVersion, String reason) {
        flow.reject(KIND, flow.lock(KIND, id, rowVersion), reason, flow.now());
    }

    @Transactional
    public void approve(long id, Integer rowVersion, long adminUserId) {
        locks.lock(List.of("DISPLAY_PAGE:HOME"));   // 두 판을 함께 승인할 때 어느 것이 보일지 차례로 정한다
        Flow f = flow.lock(KIND, id, rowVersion);
        flow.requireApprovable(KIND, f, adminUserId);
        requireReady(load(id));
        LocalDateTime now = flow.now();
        requireAhead(f, now);
        if (!f.startAt.isAfter(now) && mapper.covered(id, f.startAt, now)) throw DisplayFlowService.state("더 늦게 시작한 판이 보이고 있어 승인해도 보이지 않습니다. 반려하고 시작 시각을 고쳐 주세요.");
        f.approvedBy = adminUserId;
        f.approvedAt = now;
        try {
            change(f, f.startAt.isAfter(now) ? "SCHEDULED" : "PUBLISHED", null, now);
        } catch (DuplicateKeyException e) {
            if (!"UK_PRM_DISPLAY_PAGE_APPROVED_START".equals(DbErrors.constraintName(e))) throw e;
            throw DisplayFlowService.state("같은 시각에 시작하는 승인된 판이 있습니다. 시작 시각을 바꿔 주세요.");
        }
    }

    @Transactional
    public void unschedule(long id, Integer rowVersion) {
        Flow f = flow.lock(KIND, id, rowVersion);
        LocalDateTime now = flow.now();
        if (!"SCHEDULED".equals(f.status) || !f.startAt.isAfter(now)) throw DisplayFlowService.state("아직 시작하지 않은 예약만 거둘 수 있습니다.");
        f.approvedBy = null;
        f.approvedAt = null;
        change(f, "DRAFT", null, now);
    }

    /** 승인 없이 바로 숨긴다. 그 앞 판이 보이고, 다시 보이려면 새로 승인받는다 */
    @Transactional
    public void emergencyHide(long id, Integer rowVersion, String reason) {
        Flow f = flow.lock(KIND, id, rowVersion);
        LocalDateTime now = flow.now();
        String text = DisplayFlowService.text(reason, DisplayFlowService.REASON_MAX, "숨기는 까닭");
        if (!open(f, now)) throw DisplayFlowService.state("보이고 있거나 보일 차례인 판이 아닙니다.");
        f.revocationReason = text;
        f.approvedBy = null;
        f.approvedAt = null;
        change(f, "EMERGENCY_HIDDEN", text, now);
    }

    @Transactional
    public void revoke(long id, Integer rowVersion, String reason) {
        Flow f = flow.lock(KIND, id, rowVersion);
        String text = DisplayFlowService.text(reason, DisplayFlowService.REASON_MAX, "철회 까닭");
        if (Set.of("DRAFT", "ENDED", "REVOKED").contains(f.status)) throw DisplayFlowService.state("작성 중이거나 이미 끝난 판은 철회할 수 없습니다.");
        f.revocationReason = text;
        change(f, "REVOKED", text, flow.now());
    }

    @Transactional
    public void delete(long id, Integer rowVersion, long adminUserId) {
        Flow f = flow.lock(KIND, id, rowVersion);
        if (!"DRAFT".equals(f.status)) throw DisplayFlowService.state("작성 중인 판만 지울 수 있습니다.");
        if (display.softDelete(KIND, id, f.rowVer, adminUserId, flow.now()) == 0) throw new RowVersionConflictException(KIND.table, id);
    }

    /** 때가 된 예약의 상태 이름만 맞춘다. 고객에게는 이미 보이고 있다 */
    boolean open(long id, LocalDateTime now) {
        Flow f = display.lockFlow(KIND, id);
        if (f == null || !"SCHEDULED".equals(f.status) || f.startAt.isAfter(now) || f.endAt != null && !f.endAt.isAfter(now)) return false;
        f.versionStep = 0;
        change(f, "PUBLISHED", null, now);
        return true;
    }

    boolean end(long id, LocalDateTime now) {
        Flow f = display.lockFlow(KIND, id);
        if (f == null || !Set.of("SCHEDULED", "PUBLISHED").contains(f.status) || !mapper.shouldEnd(id, now)) return false;
        f.versionStep = 0;
        change(f, "ENDED", null, now);
        return true;
    }

    boolean purge(long id) {
        mapper.forget(id);
        mapper.deleteItems(id);
        mapper.deleteSections(id);
        display.deleteHistory(KIND.table, id);
        return display.delete(KIND, id) > 0;
    }

    private static boolean open(Flow f, LocalDateTime now) {
        return Set.of("SCHEDULED", "PUBLISHED").contains(f.status) && !f.startAt.isAfter(now) && (f.endAt == null || f.endAt.isAfter(now));
    }

    private static void requireAhead(Flow f, LocalDateTime now) {
        if (f.endAt != null && !f.endAt.isAfter(now)) throw DisplayFlowService.invalid("끝나는 시각이 이미 지났습니다.");
    }

    private void change(Flow f, String status, String reason, LocalDateTime now) {
        String before = f.status;
        f.status = status;
        f.statusChangedAt = now;
        save(f, now);
        history.record(KIND.table, f.id, "DISPLAY_STATUS_CD", before, status, reason, now);
    }

    private void save(Flow f, LocalDateTime now) {
        Actor by = ActorContext.current();
        if (display.saveFlow(KIND, f, by.type().name(), by.id(), now) == 0) throw new RowVersionConflictException(KIND.table, f.id);
    }

    private static List<String> missing(HomePage p) {
        List<String> out = new ArrayList<>();
        if (p.displayStartAt == null) out.add("startAt");
        if (p.changeReasonCn == null) out.add("changeReason");
        if (p.sections.isEmpty()) out.add("sections");
        for (HomeSection s : p.sections) if (s.items.isEmpty() && Set.of("BANNER", "PRODUCT_LIST", "EXHIBITION_LIST").contains(s.sectionTypeCd)) out.add("sections." + s.sortSn + ".items");
        return out;
    }

    private static void requireReady(HomePage p) {
        List<String> missing = missing(p);
        if (!missing.isEmpty()) throw new BusinessException(ErrorCode.DISPLAY_INCOMPLETE, "아직 채우지 않은 칸이 있습니다.", Map.of("missing", missing));
    }

    // ---------------------------------------------------------------- 조회

    HomePage load(long id) {
        HomePage p = mapper.find(id);
        if (p == null) throw DisplayFlowService.notFound(KIND);
        p.sections = mapper.findSections(id);
        Map<Long, HomeSection> byId = p.sections.stream().collect(Collectors.toMap(s -> s.displaySectionId, Function.identity()));
        for (HomeItem i : mapper.findItems(id)) byId.get(i.displaySectionId).items.add(i);
        return p;
    }

    @Transactional(readOnly = true)
    public ExhibitionService.Page search(String status, Integer page, Integer size) {
        int p = page == null ? 1 : Math.max(1, page), n = size == null ? 50 : Math.clamp(size, 1, 100);
        Long shown = mapper.findShown(flow.now());
        List<Map<String, Object>> rows = mapper.search(status, Math.multiplyExact(p - 1, n), n);
        for (Map<String, Object> r : rows) r.put("visible", shown != null && ((Number) r.get("pageId")).longValue() == shown);
        return new ExhibitionService.Page(rows, mapper.countSearch(status), p, n);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> detail(long id, long adminUserId, List<String> permissions) {
        Flow f = display.findFlow(KIND, id);
        if (f == null) throw DisplayFlowService.notFound(KIND);
        HomePage p = load(id);
        LocalDateTime now = flow.now();
        Long shown = mapper.findShown(now);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("pageId", id);
        out.put("version", p.pageVer);
        out.put("name", p.pageNm);
        out.put("previousPageId", p.previousDisplayPageId);
        out.put("changeReason", p.changeReasonCn);
        out.put("metaTitle", p.metaTitleNm);
        out.put("metaDescription", p.metaDesc);
        out.put("shareImage", p.shareImageUrl);
        out.put("rowVersion", f.rowVer);
        out.put("status", f.status);
        out.put("visible", shown != null && shown == id);
        out.put("startAt", f.startAt);
        out.put("endAt", f.endAt);
        out.put("rejectionReason", f.rejectionReason);
        out.put("revocationReason", f.revocationReason);
        out.put("writtenByName", display.findAdminNm(f.writtenBy));
        out.put("reviewRequestedAt", f.reviewRequestedAt);
        out.put("approvedByName", f.approvedBy == null ? null : display.findAdminNm(f.approvedBy));
        out.put("approvedAt", f.approvedAt);
        out.put("missing", missing(p));
        out.put("sections", p.sections.stream().map(HomePageService::view).toList());
        out.put("actions", actions(f, adminUserId, permissions, now));
        out.put("history", display.findHistory(KIND.table, id));
        return out;
    }

    private static Map<String, Object> view(HomeSection s) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("type", s.sectionTypeCd);
        x.put("layout", s.bannerLayoutCd);
        x.put("title", s.sectionTitleNm);
        x.put("text", s.sectionTextCn);
        x.put("moreUrl", s.moreLinkUrl);
        x.put("menuId", s.autoSourceDisplayCategoryId);
        x.put("gender", s.autoTargetGenderCd);
        x.put("limit", s.autoItemLimitCnt);
        x.put("startAt", s.displayStartAt);
        x.put("endAt", s.displayEndAt);
        x.put("channels", ExhibitionService.tree(s.displayChannelJson));
        x.put("items", s.items.stream().map(i -> {
            Map<String, Object> y = new LinkedHashMap<>();
            y.put("styleId", i.styleId);
            y.put("styleColorId", i.styleColorId);
            y.put("exhibitionId", i.exhibitionId);
            y.put("contentId", i.displayContentId);
            y.put("menuId", i.linkDisplayCategoryId);
            y.put("url", i.linkUrl);
            y.put("targetNo", i.styleNo != null ? i.styleNo : i.exhibitionNo != null ? i.exhibitionNo : i.contentNo);
            y.put("targetName", i.styleNm != null ? i.styleNm : i.exhibitionNm != null ? i.exhibitionNm : i.contentTitleNm != null ? i.contentTitleNm : i.menuNm);
            y.put("colorName", i.colorNm);
            y.put("title", i.itemTitleNm);
            y.put("text", i.itemTextCn);
            y.put("button", i.buttonLabelNm);
            y.put("pcImage", i.pcImageUrl);
            y.put("mobileImage", i.mobileImageUrl);
            y.put("alt", i.alternativeTextCn);
            y.put("startAt", i.displayStartAt);
            y.put("endAt", i.displayEndAt);
            return y;
        }).toList());
        return x;
    }

    private List<ActionView> actions(Flow f, long adminUserId, List<String> permissions, LocalDateTime now) {
        String write = permissions.contains(KIND.table + ":WRITE") ? null : "NO_PERMISSION", approve = permissions.contains(KIND.table + ":APPROVE") ? null : "NO_PERMISSION";
        boolean draft = "DRAFT".equals(f.status), review = "IN_REVIEW".equals(f.status);
        return List.of(ActionView.of("EDIT", write, state(draft)), ActionView.of("DELETE", write, state(draft)), ActionView.of("REQUEST_REVIEW", write, state(draft || "EMERGENCY_HIDDEN".equals(f.status))),
                ActionView.of("REJECT", approve, state(review)), ActionView.of("APPROVE", approve, state(review), review && flow.wrote(KIND, f, adminUserId) ? "SAME_ADMIN" : null),
                ActionView.of("UNSCHEDULE", write, state("SCHEDULED".equals(f.status) && f.startAt.isAfter(now))), ActionView.of("EMERGENCY_HIDE", write, state(open(f, now))),
                ActionView.of("REVOKE", write, state(!Set.of("DRAFT", "ENDED", "REVOKED").contains(f.status))), ActionView.of("COPY", write));
    }

    private static String state(boolean allowed) {
        return allowed ? null : "STATE";
    }
}
