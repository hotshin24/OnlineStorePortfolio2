package com.shop.stat;

import com.shop.stat.service.SalesCompare;
import com.shop.stat.service.SalesCompare.Item;
import com.shop.stat.service.SalesCompare.Mover;
import com.shop.stat.service.SalesCompare.Parts;
import com.shop.stat.service.SalesCompare.Range;
import com.shop.stat.service.SalesCompare.Totals;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/** 비교 기간의 규칙과 몫 계산. 정답은 docs/AI서비스검토/08_기술검토.md 4장과 7-6에서 손으로 푼 값이다 */
class SalesCompareTest {

    @ParameterizedTest(name = "{0}~{1} → {2}~{3}")
    @DisplayName("비교할 앞 기간: 7일까지는 같은 요일, 달은 같은 날짜, 그 밖에는 바로 앞")
    @CsvSource({
            "2026-12-21, 2026-12-23, 2026-12-14, 2026-12-16",   // 월~수 → 지난주 월~수
            "2026-12-17, 2026-12-23, 2026-12-10, 2026-12-16",   // 7일은 바로 앞 7일과 같다
            "2026-12-14, 2026-12-20, 2026-12-07, 2026-12-13",
            "2026-12-01, 2026-12-07, 2026-11-24, 2026-11-30",   // 1일에 시작해도 7일까지는 요일로 맞춘다
            "2026-12-01, 2026-12-23, 2026-11-01, 2026-11-23",
            "2027-03-01, 2027-03-31, 2027-02-01, 2027-02-28",   // 달 전체끼리
            "2027-03-01, 2027-03-30, 2027-02-01, 2027-02-28",   // 지난달에 그 날짜가 없음
            "2028-03-01, 2028-03-29, 2028-02-01, 2028-02-29",
            "2027-02-01, 2027-02-28, 2027-01-01, 2027-01-31",   // 짧은 달 전체 → 긴 달 전체
            "2027-01-01, 2027-01-20, 2026-12-01, 2026-12-20",   // 해가 바뀜
            "2026-12-28, 2027-01-01, 2026-12-21, 2026-12-25",
            "2026-11-24, 2026-12-23, 2026-10-25, 2026-11-23",   // 30일 → 앞 30일
            "2026-12-02, 2026-12-23, 2026-11-10, 2026-12-01",
            "2026-11-01, 2026-12-23, 2026-09-09, 2026-10-31"})  // 두 달에 걸치면 달로 보지 않음
    void before(LocalDate from, LocalDate to, LocalDate expectedFrom, LocalDate expectedTo) {
        assertThat(SalesCompare.before(new Range(from, to), false)).isEqualTo(new Range(expectedFrom, expectedTo));
    }

    @Test
    @DisplayName("이번 달이라고 물으면 7일이 안 되어도 지난달 같은 날짜와 비교한다")
    void thisMonth() {
        assertThat(SalesCompare.before(new Range(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5)), true)).isEqualTo(new Range(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 5)));
    }

    @Test
    @DisplayName("어떤 기간이든 두 기간이 겹치지 않는다")
    void neverOverlaps() {
        for (LocalDate f = LocalDate.of(2027, 12, 1); f.isBefore(LocalDate.of(2028, 4, 1)); f = f.plusDays(1))
            for (int n = 0; n < 92; n++) {
                Range now = new Range(f, f.plusDays(n)), b = SalesCompare.before(now, false);
                assertThat(b.to()).as(now.toString()).isBefore(now.from());
                assertThat(b.days()).as(now.toString()).isPositive();
            }
    }

    @Test
    @DisplayName("순매출 차이를 주문 수, 주문당 금액, 취소의 몫으로 나누고 더하면 차이와 같다")
    void parts() {
        Totals b = new Totals(20, 10_000_000, 500_000), n = new Totals(17, 8_840_000, 900_000);
        assertThat(n.netSales() - b.netSales()).isEqualTo(-1_560_000);
        assertThat(SalesCompare.parts(b, n)).isEqualTo(new Parts(-1_500_000, 340_000, -400_000));
        assertThat(SalesCompare.parts(new Totals(3, 100_000, 0), new Totals(4, 150_000, 0))).isEqualTo(new Parts(33_333, 16_667, 0));
        assertThat(SalesCompare.parts(new Totals(0, 0, 30_000), n)).isNull();
        assertThat(SalesCompare.parts(b, new Totals(0, 0, 0))).isEqualTo(new Parts(-10_000_000, 0, 500_000));
        Random r = new Random(8);
        for (int i = 0; i < 2000; i++) {
            Totals x = new Totals(1 + r.nextInt(500), r.nextInt(900_000_000), r.nextInt(90_000_000)), y = new Totals(r.nextInt(500), r.nextInt(900_000_000), r.nextInt(90_000_000));
            Parts p = SalesCompare.parts(x, y);
            assertThat(p.order() + p.perOrder() + p.cancel()).isEqualTo(y.netSales() - x.netSales());
        }
    }

    @Test
    @DisplayName("한쪽이라도 주문이 10건보다 적으면 적다고 표시한다")
    void few() {
        assertThat(SalesCompare.few(new Totals(9, 1, 0), new Totals(12, 1, 0))).isTrue();
        assertThat(SalesCompare.few(new Totals(12, 1, 0), new Totals(9, 1, 0))).isTrue();
        assertThat(SalesCompare.few(new Totals(10, 1, 0), new Totals(10, 1, 0))).isFalse();
    }

    @Test
    @DisplayName("큰 변화 셋: 늘고 준 것을 크기로 줄 세우고, 앞 기간에만 팔린 상품도 넣는다")
    void movers() {
        List<Item> b = List.of(new Item(1, "A", "가", 100), new Item(2, "B", "나", 800_000), new Item(3, "C", "다", 500), new Item(4, "D", "라", 70));
        List<Item> n = List.of(new Item(5, "E", "마", 300_000), new Item(1, "A", "가", 200_100), new Item(3, "C", "다", 500), new Item(4, "D", "라", 71));
        assertThat(SalesCompare.movers(b, n, true)).containsExactly(new Mover("B", "나", 800_000, 0), new Mover("E", "마", 0, 300_000), new Mover("A", "가", 100, 200_100));
        // 끝까지 읽지 못한 목록이면 한쪽에만 있는 상품은 0원이라고 하지 않고 뺀다
        assertThat(SalesCompare.movers(b, n, false)).containsExactly(new Mover("A", "가", 100, 200_100), new Mover("D", "라", 70, 71));
        assertThat(SalesCompare.movers(List.of(new Item(1, "A", "나", 5), new Item(2, "B", "가", 9)), List.of(new Item(1, "A", "나", 9), new Item(2, "B", "가", 5)), true)).extracting(Mover::name).containsExactly("가", "나");
        assertThat(SalesCompare.movers(b, b, true)).isEmpty();
    }
}
