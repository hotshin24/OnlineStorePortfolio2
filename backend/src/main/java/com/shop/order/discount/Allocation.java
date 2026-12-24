package com.shop.order.discount;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/** 할인 하나를 주문 상품에 나누기 (주문 6-4 A, OC-391 A) */
final class Allocation {

    private Allocation() {}

    /**
     * 할인 전 상품 금액의 비율로 나누고 원 미만은 버린다. 상한을 넘는 몫과 남는 원은 금액이 큰 상품부터(같으면 번호가 빠른 것) 상한까지 더한다.
     * 그래서 나눈 합은 언제나 할인액과 같다.
     *
     * @param saleAmts 주문 상품 번호 순서의 할인 전 금액
     * @param caps     상품마다 더 깎을 수 있는 금액
     */
    static long[] allocate(long discountAmt, long[] saleAmts, long[] caps) {
        long room = 0, total = 0;
        for (int i = 0; i < caps.length; i++) {
            if (caps[i] < 0 || caps[i] > saleAmts[i]) throw new IllegalArgumentException("상한은 0부터 상품 금액까지다");
            room = Math.addExact(room, caps[i]);
            total = Math.addExact(total, saleAmts[i]);
        }
        if (discountAmt < 0 || discountAmt > room) throw new IllegalArgumentException("할인은 깎을 수 있는 금액의 합을 넘지 못한다");
        long[] out = new long[caps.length];
        if (discountAmt == 0) return out;
        long left = discountAmt;
        for (int i = 0; i < out.length; i++) {
            long share = BigInteger.valueOf(discountAmt).multiply(BigInteger.valueOf(saleAmts[i])).divide(BigInteger.valueOf(total)).longValueExact();
            out[i] = Math.min(share, caps[i]);
            left -= out[i];
        }
        List<Integer> order = new ArrayList<>(IntStream.range(0, out.length).boxed().toList());
        order.sort(Comparator.comparingLong((Integer i) -> saleAmts[i]).reversed().thenComparing(Comparator.naturalOrder()));
        for (int i : order) {
            long add = Math.min(left, caps[i] - out[i]);
            out[i] += add;
            left -= add;
        }
        return out;
    }
}
