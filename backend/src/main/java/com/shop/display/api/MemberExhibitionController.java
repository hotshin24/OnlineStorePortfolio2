package com.shop.display.api;

import com.shop.common.web.SalesChannel;
import com.shop.display.service.DisplayQueryService;
import com.shop.display.service.DisplayQueryService.*;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 로그인한 회원의 기획전. 대상을 정한 기획전은 회원마다 응답이 달라 나눠 쓰는 캐시에 두지 않는다. 로그인 없는 주소(/api/exhibitions)는 비회원으로 본다 */
@RestController
@RequestMapping("/api/members/exhibitions")
public class MemberExhibitionController {

    private final DisplayQueryService queries;

    public MemberExhibitionController(DisplayQueryService queries) {
        this.queries = queries;
    }

    @GetMapping
    public ResponseEntity<Page<ExhibitionView>> exhibitions(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestParam(required = false) String cursor,
                                                            @RequestParam(required = false) Integer size) {
        return own(queries.exhibitions(channel, cursor, size, id(jwt)));
    }

    @GetMapping("/{exhibitionNo}")
    public ResponseEntity<ExhibitionDetail> exhibition(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String exhibitionNo) {
        return own(queries.exhibition(channel, exhibitionNo, id(jwt)));
    }

    @GetMapping("/{exhibitionNo}/sections/{sectionId}/products")
    public ResponseEntity<CardPage> products(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String exhibitionNo, @PathVariable long sectionId,
                                             @RequestParam(required = false) Sort sort, @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer size) {
        return own(queries.products(channel, exhibitionNo, sectionId, sort, cursor, size, id(jwt)));
    }

    @GetMapping("/of-product/{styleNo}")
    public ResponseEntity<List<Link>> ofProduct(@AuthenticationPrincipal Jwt jwt, @RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String styleNo) {
        return own(queries.ofProduct(channel, styleNo, id(jwt)));
    }

    private static <T> ResponseEntity<T> own(T body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }

    private static long id(Jwt jwt) { return Long.parseLong(jwt.getSubject()); }
}
