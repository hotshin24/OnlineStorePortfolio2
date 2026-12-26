package com.shop.product.search;

import com.shop.common.web.SalesChannel;
import com.shop.product.service.ProductQueryService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 고객 상품 검색. 로그인 없이 열리고 판매 채널 머리글이 필요하다 */
@RestController
@RequestMapping("/api/search")
public class ProductSearchController {

    private final ProductSearchService service;

    public ProductSearchController(ProductSearchService service) { this.service = service; }

    /** 찾기: q 100자까지, gender = MALE·FEMALE, sort = RELEVANCE(잘 맞는 순)·NEW·PRICE_ASC, cursor = 앞 답의 nextCursor */
    @GetMapping
    public ResponseEntity<ProductSearchService.Page> search(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestParam String q, @RequestParam(required = false) ProductQueryService.Gender gender,
                                                            @RequestParam(defaultValue = "RELEVANCE") StyleFinder.Sort sort, @RequestParam(required = false) String cursor,
                                                            @RequestParam(defaultValue = "40") int size, HttpServletRequest req) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.search(channel, q, gender, sort, cursor, size, req.getRemoteAddr()));
    }

    /** 적는 동안의 상품 5개까지. 꺼져 있으면 404 */
    @GetMapping("/preview")
    public ResponseEntity<ProductSearchService.Preview> preview(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestParam String q, HttpServletRequest req) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.preview(channel, q, req.getRemoteAddr()));
    }
}
