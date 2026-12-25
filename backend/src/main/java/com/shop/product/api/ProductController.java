package com.shop.product.api;

import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductDetail;
import com.shop.product.service.ProductQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 고객 상품 조회 (IM-32 B). 로그인 없이 열리고, 판매 채널 헤더가 필요하다 (IM-36 A). */
@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final ProductQueryService service;

    private final com.shop.product.relation.RelationService relations;

    public ProductController(ProductQueryService service, com.shop.product.relation.RelationService relations) {
        this.relations = relations;
        this.service = service;
    }

    /** 목록: category = 관리 분류 경로 키(`TOP`, `TOP/KNIT`), gender = MALE·FEMALE(그 성별만, 공용 제외, IM-363 B), sort = NEW(신상품순)·PRICE_ASC(낮은 가격순), cursor = 이전 응답의 nextCursor */
    @GetMapping
    public ProductQueryService.Page list(@RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                         @RequestParam(required = false) String category,
                                         @RequestParam(required = false) ProductQueryService.Gender gender,
                                         @RequestParam(defaultValue = "NEW") ProductQueryService.Sort sort,
                                         @RequestParam(required = false) String cursor,
                                         @RequestParam(defaultValue = "40") int size) {
        return service.list(channel, category, gender, sort, cursor, size);
    }

    /** 장바구니 줄 (구현 IM-383 A): ids = SKU ID 쉼표 목록, 최대 50개 (OC-369 A). 경로 `/skus`는 품번 경로보다 먼저 맞는다 */
    @GetMapping("/skus")
    public java.util.List<com.shop.product.domain.BagSku> skus(@RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                                               @RequestParam java.util.List<Long> ids) {
        return service.bagSkus(channel, ids);
    }

    /** 장바구니 쪽 배송비·반품 안내 (구현 IM-451 A). 금액은 주문 생성과 같은 설정값이고 등급 무료배송·도서산간은 주문서에서 */
    @GetMapping("/delivery-policy")
    public ProductQueryService.DeliveryPolicy deliveryPolicy() {
        return service.deliveryPolicy();
    }

    /** 화면이 정한 상품의 카드 (최근 본 상품). items=품번:컬러 코드,… 최대 30개 */
    @GetMapping("/cards")
    public java.util.List<com.shop.product.domain.FeaturedCard> cards(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestParam String items) {
        return service.featuredCards(channel, items);
    }

    /** 담당자가 고른 어울리는 상품. 고른 것이 없거나 지금 살 수 없으면 빈 목록이고, 화면이 같은 분류의 신상품을 대신 보인다 (PC-403 A, PC-406 A) */
    @GetMapping("/{styleNo}/pairings")
    public java.util.List<com.shop.product.relation.RelationService.Group> pairings(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String styleNo) {
        return relations.pairings(channel, styleNo);
    }

    @GetMapping("/{styleNo}")
    public ProductDetail detail(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String styleNo) {
        return service.detail(channel, styleNo);
    }
}
