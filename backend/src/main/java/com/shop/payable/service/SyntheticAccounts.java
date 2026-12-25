package com.shop.payable.service;

import java.util.Set;

/**
 * 쓸 수 있는 가짜 계좌번호 (WC-428 C, 2026-12-25 사용자 조건 10). 이 목록과 정확히 같은 번호만 등록된다. 앞자리 모양으로 판단하지 않는다.
 * 실제 계좌를 등록하거나 은행에 연결하는 기능은 없다
 */
final class SyntheticAccounts {

    private static final Set<String> NUMBERS = Set.of(
            "00000000101234", "00000000202345", "00000000303456", "00000000404567", "00000000505678", "00000000606789",
            "DEMOUSD00010001", "DEMOUSD00020002", "DEMOUSD00030003", "DEMOCNY00010001", "DEMOVND00010001", "DEMOEUR00010001", "DEMOJPY00010001");

    private SyntheticAccounts() {}

    static boolean contains(String normalized) { return NUMBERS.contains(normalized); }
}
