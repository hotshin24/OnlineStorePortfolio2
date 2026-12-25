package com.shop.display.api;

import com.shop.common.web.SalesChannel;
import com.shop.display.service.DisplayQueryService;
import com.shop.display.service.DisplayQueryService.*;
import com.shop.display.service.HomeQueryService;
import com.shop.display.service.MenuService;
import com.shop.display.service.StoryQueryService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 고객의 기획전과 공지. 로그인 없이 본다 */
@RestController
public class DisplayController {

    private final DisplayQueryService queries;

    private final StoryQueryService stories;
    private final HomeQueryService homes;
    private final MenuService menus;

    public DisplayController(DisplayQueryService queries, StoryQueryService stories, HomeQueryService homes, MenuService menus) {
        this.homes = homes;
        this.menus = menus;
        this.queries = queries;
        this.stories = stories;
    }

    @GetMapping("/api/home")
    public HomeQueryService.Home home(@RequestHeader(SalesChannel.HEADER) SalesChannel channel) {
        return homes.home(channel);
    }

    @GetMapping("/api/menus")
    public List<MenuService.MenuNode> menus(@RequestHeader(SalesChannel.HEADER) SalesChannel channel) {
        return menus.tree(channel);
    }

    @GetMapping("/api/menus/redirect")
    public MenuService.Redirect redirect(@RequestParam String path) {
        return menus.redirect(path);
    }

    @GetMapping("/api/stories")
    public StoryQueryService.StoryPage stories(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestParam(required = false) String type, @RequestParam(required = false) String cursor,
                                               @RequestParam(required = false) Integer size) {
        return stories.list(channel, type, cursor, size);
    }

    @GetMapping("/api/stories/{contentNo}")
    public StoryQueryService.StoryDetail story(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String contentNo) {
        return stories.story(channel, contentNo);
    }

    @GetMapping("/api/products/{styleNo}/stories")
    public List<StoryQueryService.StoryLink> storiesOfProduct(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String styleNo) {
        return stories.ofProduct(channel, styleNo);
    }

    @GetMapping("/api/exhibitions")
    public Page<ExhibitionView> exhibitions(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer size) {
        return queries.exhibitions(channel, cursor, size);
    }

    @GetMapping("/api/exhibitions/{exhibitionNo}")
    public ExhibitionDetail exhibition(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String exhibitionNo) {
        return queries.exhibition(channel, exhibitionNo);
    }

    @GetMapping("/api/exhibitions/{exhibitionNo}/sections/{sectionId}/products")
    public CardPage products(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String exhibitionNo, @PathVariable long sectionId, @RequestParam(required = false) Sort sort,
                             @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer size) {
        return queries.products(channel, exhibitionNo, sectionId, sort, cursor, size);
    }

    @GetMapping("/api/products/{styleNo}/exhibitions")
    public List<Link> ofProduct(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String styleNo) {
        return queries.ofProduct(channel, styleNo);
    }

    @GetMapping("/api/notices")
    public Page<NoticeView> notices(@RequestParam(required = false) String cursor, @RequestParam(required = false) Integer size) {
        return queries.notices(cursor, size);
    }

    @GetMapping("/api/notices/important")
    public List<NoticeLink> important() {
        return queries.important();
    }

    @GetMapping("/api/notices/{noticeId}")
    public NoticeDetail notice(@PathVariable long noticeId) {
        return queries.notice(noticeId);
    }
}
