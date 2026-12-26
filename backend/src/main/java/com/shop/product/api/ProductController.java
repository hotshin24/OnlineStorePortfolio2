package com.shop.product.api;

import com.shop.common.web.SalesChannel;
import com.shop.product.domain.ProductDetail;
import com.shop.product.service.ProductQueryService;
import com.shop.product.service.StyleRelationService;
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
    private final com.shop.product.service.SizeCheckService sizes;
    private final com.shop.display.service.MenuService menus;
    private final StyleRelationService relations;
    private final com.shop.product.service.FunctionalClaimService claims;

    public ProductController(ProductQueryService service, com.shop.display.service.MenuService menus, StyleRelationService relations, com.shop.product.service.FunctionalClaimService claims, com.shop.product.service.SizeCheckService sizes) {
        this.claims = claims;
        this.relations = relations;
        this.menus = menus;
        this.service = service;
        this.sizes = sizes;
    }

    /** 목록: category = 관리 분류 경로 키(`TOP`, `TOP/KNIT`), gender = MALE·FEMALE(그 성별만, 공용 제외, IM-363 B), menu = 고객 메뉴의 주소(`outer/coat`, 있으면 category보다 앞서고 sort를 빼면 그 메뉴의 기본 정렬), sort = NEW(신상품순)·PRICE_ASC(낮은 가격순), cursor = 이전 응답의 nextCursor */
    @GetMapping
    public ProductQueryService.Page list(@RequestHeader(SalesChannel.HEADER) SalesChannel channel,
                                         @RequestParam(required = false) String category,
                                         @RequestParam(required = false) ProductQueryService.Gender gender,
                                         @RequestParam(required = false) String menu,
                                         @RequestParam(required = false) ProductQueryService.Sort sort,
                                         @RequestParam(required = false) String cursor,
                                         @RequestParam(defaultValue = "40") int size) {
        if (menu != null && !menu.isBlank()) return menus.products(channel, menu, gender, sort, cursor, size);
        return service.list(channel, category, gender, sort == null ? ProductQueryService.Sort.NEW : sort, cursor, size);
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

    /** 담당자가 고른 연관 상품 (PC-403 A): 컬러 코드 → 보일 줄 */
    @GetMapping("/{styleNo}/related")
    public java.util.Map<String, java.util.List<StyleRelationService.Related>> related(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String styleNo) {
        return relations.related(channel, styleNo);
    }

    /** 화면이 정한 상품의 카드 (최근 본 상품). items=품번:컬러 코드,… 최대 30개 */
    @GetMapping("/cards")
    public java.util.List<com.shop.product.domain.FeaturedCard> cards(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @RequestParam String items) {
        return service.featuredCards(channel, items);
    }

    /** 게시 중인 기능성 표시의 시험성적서 PDF */
    @GetMapping("/{styleNo}/claims/{claimId}/report")
    public org.springframework.http.ResponseEntity<byte[]> report(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String styleNo, @PathVariable long claimId) {
        return com.shop.product.api.PdfDownload.of(claims.publicReport(channel, styleNo, claimId), "test-report-" + claimId + ".pdf");
    }

    @GetMapping("/{styleNo}")
    public ProductDetail detail(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String styleNo, @RequestParam(required = false) String menu) {
        ProductDetail d = service.detail(channel, styleNo);
        d.functionalClaims = claims.posted(d.styleId);
        d.menuPathKey = menus.pathOf(channel, styleNo, menu);
        return d;
    }

    /** 고객의 치수와 견준다. 주소는 접속 기록에 남을 수 있어 치수는 본문으로만 받는다. AI를 부르지 않고 저장하지 않는다 (치수-한계 B) */
    @org.springframework.web.bind.annotation.PostMapping("/{styleNo}/size-check")
    public org.springframework.http.ResponseEntity<com.shop.product.service.SizeCheckService.Result> sizeCheck(@RequestHeader(SalesChannel.HEADER) SalesChannel channel, @PathVariable String styleNo,
            @org.springframework.web.bind.annotation.RequestBody com.shop.product.service.SizeCheckService.Request body, jakarta.servlet.http.HttpServletRequest http) {
        return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(sizes.check(channel, styleNo, body, http.getRemoteAddr()));
    }
}
