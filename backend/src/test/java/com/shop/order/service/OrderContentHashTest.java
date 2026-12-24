package com.shop.order.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 주문 요청 내용 해시 (OC-81 A, 구현 IM-1110). DB 없음 */
class OrderContentHashTest {

    private static byte[] hash(long amount, String path, String name, String phone, String postal, String road, String detail, OrderCreateRequest.Line... lines) {
        return OrderCreateService.contentHash(new OrderCreateRequest(path, "IOS", List.of(lines), amount,
                new OrderCreateRequest.Address(name, phone, postal, road, null, detail, "DOOR", "FREE_ACCESS", null, null, null), "T"));
    }

    private static OrderCreateRequest.Line line(long sku, int qty) { return new OrderCreateRequest.Line(sku, qty); }

    @Test
    @DisplayName("이름, 휴대폰, 우편번호, 주소가 달라도 해시가 같다. 줄의 순서도 상관없다")
    void personalDataIsNotInHash() {
        byte[] h = hash(100, "CART", "가", "010-0000-0001", "06236", "길 1", "101호", line(1, 1), line(2, 2));
        assertThat(hash(100, "CART", "나", "010-0000-0002", "04524", "길 2", "202호", line(2, 2), line(1, 1))).isEqualTo(h);
    }

    @Test
    @DisplayName("상품, 수량, 금액, 진입 경로가 다르면 해시가 다르다")
    void contentIsInHash() {
        byte[] h = hash(100, "CART", "가", "010-0000-0001", "06236", "길 1", "101호", line(1, 1));
        assertThat(hash(100, "CART", "가", "010-0000-0001", "06236", "길 1", "101호", line(2, 1))).isNotEqualTo(h);
        assertThat(hash(100, "CART", "가", "010-0000-0001", "06236", "길 1", "101호", line(1, 2))).isNotEqualTo(h);
        assertThat(hash(101, "CART", "가", "010-0000-0001", "06236", "길 1", "101호", line(1, 1))).isNotEqualTo(h);
        assertThat(hash(100, "BUY_NOW", "가", "010-0000-0001", "06236", "길 1", "101호", line(1, 1))).isNotEqualTo(h);
    }
}
