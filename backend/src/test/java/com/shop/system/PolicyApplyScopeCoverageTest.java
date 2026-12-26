package com.shop.system;

import com.shop.common.code.PolicyKey;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** DB 없이 실제 서버가 읽는 적용 구분에 새 정책 키가 빠지는 것을 잡는다. */
class PolicyApplyScopeCoverageTest {
    // 근거 없음: 전체 PolicyKey에 적용 구분을 요구하는 독립 정책은 미확인(C34-022·025); 1번/31번 판정 전 기대값 유지.
    @Test
    void everyRuntimePolicyHasAnApplicationScope() throws Exception {
        try (var in = getClass().getResourceAsStream("/ops/policy_apply_scope.tsv")) {
            assertThat(in).isNotNull();
            Map<String, String> scopes = Arrays.stream(new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n"))
                    .map(line -> line.split("\t"))
                    .collect(Collectors.toMap(c -> c[0] + "." + c[1], c -> c[2]));
            for (PolicyKey key : PolicyKey.values()) {
                assertThat(scopes).as(key.group + "." + key.code).containsKey(key.group + "." + key.code);
                assertThat(scopes.get(key.group + "." + key.code))
                        .isIn("NEW_TRANSACTION", "NEXT_DECISION", "EXISTING_RECORD");
            }
        }
    }
}
