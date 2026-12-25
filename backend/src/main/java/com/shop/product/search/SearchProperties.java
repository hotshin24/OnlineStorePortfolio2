package com.shop.product.search;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 상품 검색 (검색-방식 수정 B, IM-1575 조건부 B).
 *
 * @param previewEnabled     적는 동안 상품 5개를 보이는 주소. 끄면 404이고 화면은 엔터를 눌러 찾는 방식만 남는다. 성능 시험을 통과하기 전에는 끈 채로 둔다
 * @param searchPerMinute    접속 주소 하나가 1분에 찾을 수 있는 횟수
 * @param previewPerMinute   접속 주소 하나가 1분에 미리 볼 수 있는 횟수. 찾기와 따로 센다
 */
@ConfigurationProperties("shop.search")
public record SearchProperties(@DefaultValue("false") boolean previewEnabled, @DefaultValue("60") int searchPerMinute, @DefaultValue("120") int previewPerMinute) {}
