package com.shop.inventory.service;

import com.shop.inventory.domain.TransferCommitment;
import com.shop.inventory.service.StockTransferService.Share;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/** 23번: 나눠 도착한 이동의 차례를, 가능한 묶음을 모두 만들어 고른 답과 견준다 (주문 1~5건, 1~3장, DB 없음) */
class TransferShareIndependentTest {

    @Test
    @DisplayName("[23] 실제로 모자라지 않을 때: 급한 주문을 미루지 않는 묶음 가운데 취소 없는 것이 있으면 그 가운데 기한이 가장 이른 것을 고르고 취소가 0이다")
    void everyCombination() {
        int cases = 0, avoided = 0, unavoidable = 0;
        for (int n = 1; n <= 5; n++) for (int code = 0; code < Math.pow(3, n); code++) {
            int[] q = new int[n]; int total = 0;
            for (int i = 0, c = code; i < n; i++, c /= 3) { q[i] = 1 + c % 3; total += q[i]; }
            for (int urgentN = 0; urgentN <= n; urgentN++)           // 기한 순이라 급한 것은 앞에서부터다
                for (int normal = 0; normal <= total + 1; normal++) for (int capacity = Math.max(0, total - normal); capacity <= total; capacity++) {
                    Set<Long> urgent = new HashSet<>();
                    List<TransferCommitment> in = new ArrayList<>();
                    for (int i = 0; i < n; i++) {
                        TransferCommitment t = new TransferCommitment();
                        t.stockCommitmentId = i + 1; t.remainingCommittedQty = q[i];
                        in.add(t);
                        if (i < urgentN) urgent.add((long) i + 1);
                    }
                    // 급한 것 가운데 앞에서부터 들어가는 것은 꼭 넣는다
                    int must = 0, room = normal;
                    for (int i = 0; i < urgentN; i++) if (q[i] <= room) { must |= 1 << i; room -= q[i]; }
                    Integer best = null;
                    for (int m = 0; m < 1 << n; m++) {
                        if ((m & must) != must) continue;
                        int sum = 0;
                        for (int i = 0; i < n; i++) if ((m >> i & 1) == 1) sum += q[i];
                        if (sum > normal || total - sum > capacity) continue;
                        if (best == null || earlier(m, best, n)) best = m;
                    }
                    List<Share> s = StockTransferService.share(in, normal, capacity, urgent);
                    String at = Arrays.toString(q) + " 급함 " + urgentN + " 양품 " + normal + " 더 올 " + capacity;
                    int got = 0, release = 0, left = 0;
                    for (int i = 0; i < n; i++) { if (s.get(i).convert > 0) got |= 1 << i; release += s.get(i).release; left += s.get(i).waiting(); }
                    assertThat(left).as(at).isLessThanOrEqualTo(capacity);
                    if (best != null) { assertThat(release).as(at + " 취소").isZero(); assertThat(got).as(at + " 고른 주문").isEqualTo(best); avoided++; }
                    else unavoidable++;
                    cases++;
                }
        }
        System.out.println("[23] 조합 " + cases + ", 취소 없는 차례가 있음 " + avoided + ", 없음 " + unavoidable);
        assertThat(cases).isGreaterThan(20_000);
    }

    /** 앞 주문부터 견주어 먼저 받는 쪽 */
    private static boolean earlier(int a, int b, int n) {
        for (int i = 0; i < n; i++) if ((a >> i & 1) != (b >> i & 1)) return (a >> i & 1) == 1;
        return false;
    }
}
