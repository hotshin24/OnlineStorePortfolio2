package com.shop.review.api;

import com.shop.common.web.SalesChannel;
import com.shop.review.service.ReviewQueryService;
import com.shop.review.service.ReviewQueryService.ListPage;
import com.shop.review.service.ReviewQueryService.Sort;
import com.shop.review.service.ReviewQueryService.SummaryView;
import org.springframework.web.bind.annotation.*;

/** 상품 화면의 상품평. 로그인 없이 열리고 모두에게 같은 응답을 준다. "내가 신고했나"는 회원 API로 따로 묻는다 */
@RestController
@RequestMapping("/api/products/{styleNo}/reviews")
public class ProductReviewController {

    private final ReviewQueryService queries;

    public ProductReviewController(ReviewQueryService queries) {
        this.queries = queries;
    }

    @GetMapping
    public ListPage list(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String styleNo, @RequestParam(defaultValue = "NEW") Sort sort,
                         @RequestParam(required = false) Long colorId, @RequestParam(required = false) String sizeCd, @RequestParam(defaultValue = "false") boolean photoOnly,
                         @RequestParam(required = false) String cursor, @RequestParam(defaultValue = "10") int size) {
        return queries.list(channel, styleNo, sort, colorId, sizeCd, photoOnly, cursor, size);
    }

    @GetMapping("/summary")
    public SummaryView summary(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String styleNo) {
        return queries.summary(channel, styleNo);
    }
}
