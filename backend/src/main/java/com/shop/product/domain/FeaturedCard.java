package com.shop.product.domain;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/** 상품 카드와 먼저 골라 보일 컬러. 카드 칸은 목록 카드와 같은 자리에 펼친다. 그 컬러가 지금 보이지 않거나 컬러를 주지 않았으면 null */
public record FeaturedCard(@JsonUnwrapped ProductCard card, Long featuredStyleColorId) {}
