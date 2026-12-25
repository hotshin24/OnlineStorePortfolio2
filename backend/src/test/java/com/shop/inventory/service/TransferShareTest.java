package com.shop.inventory.service;

import com.shop.inventory.domain.TransferCommitment;
import com.shop.inventory.service.StockTransferService.Share;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 창고 이동 검수 결과를 기다리는 주문 확보에 나누는 규칙 (재고 정책명세 43조 9항, IC-471 A, IC-473 A). DB 없이 규칙만 본다 */
class TransferShareTest {

    private static List<TransferCommitment> waiting(String qtys) {
        List<TransferCommitment> out = new ArrayList<>();
        for (String q : qtys.trim().split(" ")) {
            TransferCommitment c = new TransferCommitment();
            c.stockCommitmentId = out.size() + 1;
            c.remainingCommittedQty = Integer.parseInt(q);
            out.add(c);
        }
        return out;
    }

    @ParameterizedTest(name = "기다림 {0}, 양품 {1}, 더 올 {2} → 전환 {3}, 해제 {4}")
    @DisplayName("넘는 만큼만 뒤에서부터 풀고 나머지는 전환하거나 계속 기다린다")
    @CsvSource({
            "3 2, 4, 1, 3 1, 0 1",     // 정책 예시: 5장 출발·4장 도착, A 3장·B 2장 → B 1장만 해제
            "3 2, 4, 0, 3 1, 0 1",     // 나머지 1장이 불량
            "2, 1, 0, 1, 1",           // 2장 중 양품 1·불량 1
            "2, 0, 0, 0, 2",           // 모두 불량
            "3 2, 5, 0, 3 2, 0 0",     // 모두 양품
            "3, 2, 1, 2, 1",           // 3장 중 2장 먼저 도착: 확보를 나눌 수 없어 적게 푸는 쪽
            "10, 1, 9, 0, 1",          // 1장만 먼저 도착: 1장만 풀고 9장은 계속 기다림
            "2, 1, 3, 0, 0",           // 더 올 수량이 충분하면 기다림
            "3 2, 2, 3, 0 2, 0 0",     // 앞 주문에는 모자라고 뒤 주문에는 맞음
            "1 2, 2, 1, 0 2, 0 0",     // 대기-31 B: 앞 1장이 먼저 가면 뒤 주문의 1장이 취소되므로 뒤 2장을 먼저
            "1 1 2, 3, 1, 1 0 2, 0 0 0", // 여러 차례가 되면 기한이 이른 주문을 먼저
            "1 2 2, 4, 1, 0 2 2, 0 0 0",
            "2 2, 3, 1, 2 1, 0 1",     // 어떤 차례로도 피할 수 없음: 정책 예시대로 뒤 주문의 1장
            "2 2 2, 3, 0, 2 1 0, 0 1 2"})
    void cases(String waiting, int normal, int capacity, String convert, String release) {
        List<Share> s = StockTransferService.share(waiting(waiting), normal, capacity, Set.of());
        assertThat(String.join(" ", s.stream().map(x -> "" + x.convert).toList())).isEqualTo(convert);
        assertThat(String.join(" ", s.stream().map(x -> "" + x.release).toList())).isEqualTo(release);
    }

    @ParameterizedTest(name = "기다림 {0}, 양품 {1}, 더 올 {2}, 급한 확보 {3} → 전환 {4}, 해제 {5}")
    @DisplayName("나머지를 기다리면 기한을 넘기는 주문은 뒤로 미루지 않는다 (대기-31 B 단서)")
    @CsvSource({
            "1 2, 2, 1, 1, 1 1, 0 1",  // 앞 주문이 기다리면 늦으므로 먼저. 뒤 주문은 남은 1장만
            "1 2, 2, 1, 2, 0 2, 0 0",  // 뒤 주문이 급함
            "2 1 2, 3, 2, 2, 2 1 0, 0 0 0",
            "3 2, 2, 3, 1, 0 2, 0 0"}) // 급해도 양품이 모자라면 기다릴 수밖에 없음
    void urgentFirst(String waiting, int normal, int capacity, long urgent, String convert, String release) {
        List<Share> s = StockTransferService.share(waiting(waiting), normal, capacity, Set.of(urgent));
        assertThat(String.join(" ", s.stream().map(x -> "" + x.convert).toList())).isEqualTo(convert);
        assertThat(String.join(" ", s.stream().map(x -> "" + x.release).toList())).isEqualTo(release);
    }

    @Test
    @DisplayName("모든 작은 조합: 전환 ≤ 양품, 남은 기다림 ≤ 더 올 수량, 전환은 확보 전체, 접수 종료면 양품을 남긴 채 결품을 내지 않는다")
    void invariants() {
        int n = 0;
        for (int a = 1; a <= 5; a++) for (int b = 0; b <= 5; b++) for (int c = 0; c <= (b == 0 ? 0 : 5); c++)
            for (int normal = 0; normal <= 8; normal++) for (int capacity = 0; capacity <= 8; capacity++) {
                String q = a + (b == 0 ? "" : " " + b) + (c == 0 ? "" : " " + c);
                List<Share> s = StockTransferService.share(waiting(q), normal, capacity, Set.of());
                String at = q + " / " + normal + " / " + capacity;
                int total = a + b + c, convert = 0, release = 0, left = 0;
                for (Share x : s) {
                    assertThat(x.release).as(at).isGreaterThanOrEqualTo(0);
                    assertThat(x.waiting()).as(at).isGreaterThanOrEqualTo(0);
                    if (x.convert > 0) {
                        assertThat(x.waiting()).as(at).isZero();
                        assertThat(x.convert).as(at).isLessThanOrEqualTo(x.normalLeft);   // 이력 CHECK
                    }
                    convert += x.convert;
                    release += x.release;
                    left += x.waiting();
                }
                assertThat(convert + release + left).as(at).isEqualTo(total);
                assertThat(convert).as(at).isLessThanOrEqualTo(normal);
                assertThat(left).as(at).isLessThanOrEqualTo(capacity);
                if (capacity == 0) assertThat(release).as(at).isEqualTo(Math.max(total - normal, 0));
                if (avoidable(new int[]{a, b, c}, normal, capacity)) assertThat(release).as("취소를 피할 수 있는데 냄 " + at).isZero();
                if (total <= normal) assertThat(release).as(at).isZero();
                n++;
            }
        assertThat(n).isGreaterThan(5000);
    }

    /** 모든 묶음을 세어 본 답: 합이 양품 안이고 남는 것이 더 올 수량 안인 묶음이 있는가 */
    private static boolean avoidable(int[] q, int normal, int capacity) {
        int total = q[0] + q[1] + q[2];
        for (int m = 0; m < 8; m++) {
            int sum = 0;
            for (int i = 0; i < 3; i++) if ((m >> i & 1) == 1) sum += q[i];
            if (sum <= normal && total - sum <= capacity) return true;
        }
        return false;
    }

    @Test
    @DisplayName("검수 대기로 두는 방식 (STB-109, 이동불량 B): 아무것도 풀지 않는다. 채울 수 있으면 모자란 수량이 0이고, 끝내 모자라면 남은 양품을 모두 둔다. 모자란 몫이 걸린 뒤 주문은 앞질러 가지 않는다")
    void hold() {
        for (int a = 0; a <= 4; a++) for (int b = 0; b <= 4; b++) for (int c = 0; c <= 4; c++)
            for (int normal = 0; normal <= 7; normal++) for (int cap = 0; cap <= 6; cap++) {
                List<StockTransferService.Share> s = StockTransferService.share(waiting(a + " " + b + " " + c), normal, cap, Set.of(), true);
                int all = a + b + c, converted = s.stream().mapToInt(x -> x.convert).sum(), left = StockTransferService.waiting(s);
                String at = a + " " + b + " " + c + ", 양품 " + normal + ", 더 올 " + cap;
                assertThat(s).as(at).allMatch(x -> x.release == 0);
                assertThat(converted + left).as(at).isEqualTo(all);
                assertThat(converted).as(at).isLessThanOrEqualTo(normal);
                int hold = Math.min(Math.max(left - cap, 0), normal - converted), missing = left - cap - hold;
                assertThat(Math.max(missing, 0)).as(at).isEqualTo(Math.max(all - normal - cap, 0));
                if (missing > 0) assertThat(hold).as(at).isEqualTo(normal - converted);
            }
        List<StockTransferService.Share> s = StockTransferService.share(waiting("3 1 1"), 2, 2, Set.of(), true);
        assertThat(s).extracting(x -> x.convert).as("모자란 1장은 맨 뒤 주문의 몫이라 그 주문을 먼저 보내지 않는다").containsExactly(0, 1, 0);
    }

}
