package com.shop.display.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.shop.common.web.SalesChannel;
import com.shop.display.domain.DisplayRows.Kind;
import com.shop.display.domain.DisplayRows.Version;
import com.shop.display.domain.HomeRows.*;
import com.shop.display.domain.MenuRows.Menu;
import com.shop.display.mapper.DisplayMapper;
import com.shop.display.mapper.HomeMapper;
import com.shop.display.mapper.MenuMapper;
import com.shop.display.service.DisplayQueryService.Card;
import com.shop.display.service.DisplayQueryService.ExhibitionView;
import com.shop.product.domain.ProductCard;
import com.shop.product.service.ProductQueryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.shop.display.service.DisplayQueryService.*;

/**
 * 고객이 보는 메인 화면. 승인한 뒤에도 상품과 기획전은 바뀌므로 읽을 때마다 여는 곳을 다시 본다: 보이지 않는 것을 여는 칸은 빼고, 남은 칸이 없는 구역은 그리지 않는다.
 * 보일 판이 없으면 구역이 비어 오고 화면은 앱의 설정값을 보인다.
 */
@Service
@Transactional(readOnly = true)
public class HomeQueryService {

    public record Banner(String title, String text, String pcImageUrl, String mobileImageUrl, String alt, String href, String ctaLabel) {}
    /** 종류마다 쓰는 칸이 다르다. BANNER banners, PRODUCTS·NEW_IN products, EXHIBITIONS exhibitions */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Section(String kind, String layout, String title, String text, String moreHref, List<Banner> banners, List<Card> products, List<ExhibitionView> exhibitions) {}
    public record Home(Integer version, String metaTitle, String metaDescription, String shareImageUrl, List<Section> sections) {}

    private final HomeMapper mapper;
    private final HomePageService pages;
    private final DisplayMapper display;
    private final MenuMapper menuRows;
    private final MenuService menus;
    private final ProductQueryService products;
    private final DisplayFlowService flow;

    public HomeQueryService(HomeMapper mapper, HomePageService pages, DisplayMapper display, MenuMapper menuRows, MenuService menus, ProductQueryService products, DisplayFlowService flow) {
        this.mapper = mapper;
        this.pages = pages;
        this.display = display;
        this.menuRows = menuRows;
        this.menus = menus;
        this.products = products;
        this.flow = flow;
    }

    public Home home(SalesChannel channel) {
        LocalDateTime now = flow.now();
        Long id = mapper.findShown(now);
        return id == null ? new Home(null, null, null, null, List.of()) : build(channel, pages.load(id), now);
    }

    /** 승인하기 전에 그 시각의 화면을 본다. 상품과 기획전은 지금의 것이다 */
    public Home preview(long id, SalesChannel channel, LocalDateTime at) {
        HomePage p = pages.load(id);
        LocalDateTime now = flow.now();
        return build(channel, p, at != null ? at : p.displayStartAt != null && p.displayStartAt.isAfter(now) ? p.displayStartAt : now);
    }

    private Home build(SalesChannel channel, HomePage p, LocalDateTime at) {
        List<HomeSection> sections = p.sections.stream().filter(s -> in(s.displayStartAt, s.displayEndAt, at) && (s.displayChannelJson == null || s.displayChannelJson.contains("\"" + channel.name() + "\""))).toList();
        List<HomeItem> items = sections.stream().flatMap(s -> s.items.stream()).filter(i -> in(i.displayStartAt, i.displayEndAt, at)).toList();
        Map<String, ProductCard> cards = products.cards(channel, items.stream().map(i -> i.styleNo).filter(Objects::nonNull).distinct().toList()).stream().collect(Collectors.toMap(c -> c.styleNo, Function.identity()));
        Map<Long, ExhibitionView> exhibitions = new HashMap<>();
        if (items.stream().anyMatch(i -> i.exhibitionId != null)) for (Version v : display.findOpenAll(Kind.EXHIBITION, flow.now())) {
            JsonNode c = json(v);
            if (on(c, channel)) exhibitions.put(v.exhibitionId, head(c));
        }
        Map<Long, JsonNode> contents = new HashMap<>();
        if (items.stream().anyMatch(i -> i.displayContentId != null)) for (Version v : display.findOpenAll(Kind.CONTENT, flow.now())) {
            JsonNode c = json(v);
            if (on(c, channel)) contents.put(v.displayContentId, c);
        }
        List<Section> out = new ArrayList<>();
        for (HomeSection s : sections) {
            List<HomeItem> live = s.items.stream().filter(i -> in(i.displayStartAt, i.displayEndAt, at)).toList();
            Section x = switch (s.sectionTypeCd) {
                case "BANNER" -> section("BANNER", s, live.stream().map(i -> banner(i, cards, exhibitions, contents)).filter(Objects::nonNull).toList(), null, null);
                case "PRODUCT_LIST" -> section("PRODUCTS", s, null, live.stream().filter(i -> card(i, cards) != null).map(i -> new Card(card(i, cards), i.styleColorId)).toList(), null);
                case "AUTO" -> section("NEW_IN", s, null, menus.newest(channel, s.autoSourceDisplayCategoryId, s.autoTargetGenderCd, s.autoItemLimitCnt, flow.now()).stream().map(c -> new Card(c, null)).toList(), null);
                case "EXHIBITION_LIST" -> section("EXHIBITIONS", s, null, null, live.stream().map(i -> exhibition(i, exhibitions.get(i.exhibitionId))).filter(Objects::nonNull).toList());
                default -> section("TEXT", s, null, null, null);
            };
            if (empty(x.banners) || empty(x.products) || empty(x.exhibitions)) continue;
            out.add(x);
        }
        return new Home(p.pageVer, p.metaTitleNm, p.metaDesc, url(p.shareImageUrl), out);
    }

    private static boolean empty(List<?> l) {
        return l != null && l.isEmpty();
    }

    private static Section section(String kind, HomeSection s, List<Banner> banners, List<Card> products, List<ExhibitionView> exhibitions) {
        return new Section(kind, s.bannerLayoutCd, s.sectionTitleNm, s.sectionTextCn, s.moreLinkUrl, banners, products, exhibitions);
    }

    /** @return 여는 곳이 보이지 않으면 null */
    private Banner banner(HomeItem i, Map<String, ProductCard> cards, Map<Long, ExhibitionView> exhibitions, Map<Long, JsonNode> contents) {
        String href, name = null;
        if (i.styleId != null) {
            ProductCard c = card(i, cards);
            if (c == null) return null;
            href = "/products/" + c.styleNo + (i.colorCd == null ? "" : "?color=" + i.colorCd);
            name = c.styleNm;
        } else if (i.exhibitionId != null) {
            ExhibitionView e = exhibitions.get(i.exhibitionId);
            if (e == null) return null;
            href = "/exhibition/" + e.exhibitionNo();
            name = e.name();
        } else if (i.displayContentId != null) {
            JsonNode c = contents.get(i.displayContentId);
            if (c == null) return null;
            href = "/stories/" + str(c, "contentNo");
            name = str(c, "title");
        } else if (i.linkDisplayCategoryId != null) {
            Menu m = menuRows.find(i.linkDisplayCategoryId);
            String path = menus.resolve(m);
            if (path == null) return null;
            href = "/category/" + path;
            name = m.displayCategoryEnNm;
        } else href = i.linkUrl;
        return new Banner(i.itemTitleNm != null ? i.itemTitleNm : name, i.itemTextCn, url(i.pcImageUrl), url(i.mobileImageUrl), i.alternativeTextCn, href, i.buttonLabelNm);
    }

    private static ProductCard card(HomeItem i, Map<String, ProductCard> cards) {
        ProductCard c = cards.get(i.styleNo);
        return c == null || i.styleColorId == null || c.colors.stream().anyMatch(x -> x.styleColorId.equals(i.styleColorId)) ? c : null;
    }

    private static ExhibitionView exhibition(HomeItem i, ExhibitionView e) {
        return e == null || i.pcImageUrl == null && i.mobileImageUrl == null && i.itemTitleNm == null ? e : new ExhibitionView(e.exhibitionNo(), e.type(), i.itemTitleNm != null ? i.itemTitleNm : e.name(), e.summary(),
                i.pcImageUrl != null ? url(i.pcImageUrl) : e.pcImageUrl(), i.mobileImageUrl != null ? url(i.mobileImageUrl) : e.mobileImageUrl(), e.startAt(), e.endAt());
    }

    private static boolean in(LocalDateTime start, LocalDateTime end, LocalDateTime at) {
        return (start == null || !at.isBefore(start)) && (end == null || at.isBefore(end));
    }

    private static String url(String path) {
        return path == null ? null : "/media/" + path;
    }
}
