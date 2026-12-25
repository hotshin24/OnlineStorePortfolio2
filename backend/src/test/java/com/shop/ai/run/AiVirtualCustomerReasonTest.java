package com.shop.ai.run;

import com.shop.TestcontainersConfiguration;
import com.shop.ai.tool.AiSubject;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** HX-7의 재현 (12번): 열려 있는 시험에서 네 명 상한에 걸렸는데 화면의 까닭이 "시험 차례가 닫힘"이다. 고치면 통과한다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import({TestcontainersConfiguration.class, AiVirtualCustomerTest.Config.class})
class AiVirtualCustomerReasonTest extends AiHostileBase {

    @Autowired AiVirtualCustomers customers;
    @Autowired AiTestRunService tests;

    @Test
    @DisplayName("HX-7 네 명 상한에 걸린 고객의 까닭은 사람 수여야 한다 (시험은 아직 열려 있다)")
    void fifthCustomer() {
        AiSubject.Admin root = now();
        String parent = (String) as(root, () -> runs.accept(root, null, "vc-reason-1", new AiRunService.Start("VIRTUAL_CUSTOMER", null, "시험", null))).run().get("runNo");
        List<String> nos = List.of("P1", "P4", "P5", "P7").stream().map(p -> (String) as(root, () -> customers.start(root, parent, new AiVirtualCustomers.Customer(p, "S01", false))).get("runNo")).toList();
        try {
            assertThat(catchThrowableOfType(BusinessException.class, () -> as(root, () -> customers.start(root, parent, new AiVirtualCustomers.Customer("P2", "S02", false)))).code()).isEqualTo(ErrorCode.AI_LIMITED);
            assertThat(jdbc.queryForObject("SELECT AI_RUN_STATUS_CD FROM SYS_AI_RUN WHERE RUN_NO = ?", String.class, parent)).as("시험은 열려 있다").isEqualTo("RUNNING");
            assertThat(((List<?>) tests.get(parent).get("notStarted")).stream().map(x -> String.valueOf(((Map<?, ?>) x).get("reasonCd"))).toList()).containsExactly("CUSTOMER_LIMIT");
        } finally {
            nos.forEach(no -> as(root, () -> customers.cancel(root, no)));
            as(root, () -> runs.cancel(root, parent));
            waitUntil(() -> one("SELECT COUNT(*) FROM SYS_AI_RUN WHERE CHILD_SN > 0 AND ENDED_AT IS NULL") == 0);
            jdbc.update("DELETE FROM SYS_AI_RUN WHERE CHILD_SN > 0");
            jdbc.update("DELETE FROM SYS_AI_RUN");
        }
    }

    /** 이 설정은 시계를 고정하지 않으므로 로그인도 지금 시각으로 */
    private AiSubject.Admin now() {
        LocalDateTime t = LocalDateTime.now();
        jdbc.update("UPDATE SYS_ADMIN_SESSION SET ISSUED_AT = ?, ABSOLUTE_EXPIRES_AT = ?, LAST_ACTIVITY_AT = ?, SECOND_FACTOR_VERIFIED_AT = ? WHERE CREATED_BY = 'ai-test'", t, t.plusHours(8), t, t);
        jdbc.update("UPDATE SYS_ADMIN_USER SET PASSWORD_CHANGED_AT = ? WHERE ADMIN_USER_ID = 1", t);
        return new AiSubject.Admin(1, one("SELECT MAX(ADMIN_SESSION_ID) FROM SYS_ADMIN_SESSION WHERE ADMIN_USER_ID = 1"));
    }
}
