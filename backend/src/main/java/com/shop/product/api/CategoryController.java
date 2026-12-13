package com.shop.product.api;

import com.shop.common.web.SalesChannel;
import com.shop.product.domain.CategoryNode;
import com.shop.product.service.ProductQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 고객 메뉴용 관리 분류 트리 (구현 IM-350 A, 화면 상품목록 ①). 로그인 없이 열리고 판매 채널 헤더가 필요하다 (IM-36 A). */
@RestController
public class CategoryController {

    private final ProductQueryService service;

    public CategoryController(ProductQueryService service) {
        this.service = service;
    }

    @GetMapping("/api/categories")
    public List<CategoryNode> categories(@RequestHeader(SalesChannel.HEADER) SalesChannel channel) {
        return service.categories(channel);
    }
}
