package com.shop.order;

import com.shop.TestcontainersConfiguration;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.common.web.SalesChannel;
import com.shop.member.service.GuardianConsentService;
import com.shop.order.service.OrderCreateRequest;
import com.shop.order.service.OrderCreateService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** 운영 기본값: 법정대리인 자격을 확인하는 기능이 없어 동의를 받지 않는다 (C-339 A의 조건). 테스트 데이터의 회원 2에게는 유효한 동의 행이 있다 */
@SpringBootTest
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
class GuardianConsentClosedTest {

    @Autowired GuardianConsentService guardians;
    @Autowired OrderCreateService orders;

    @Test
    @DisplayName("꺼져 있으면: 새 동의를 받지 않고, 있던 동의로도 미성년 주문이 되지 않고, 화면에 받지 않는다고 알림")
    void closed() {
        assertThat(guardians.view(2)).satisfies(v -> { assertThat(v.open()).isFalse(); assertThat(v.active()).isTrue(); assertThat(v.required()).isTrue(); });
        assertThat(catchThrowableOfType(BusinessException.class, () -> guardians.consent(2, null, "FATHER", null, true, null)).code()).isEqualTo(ErrorCode.GUARDIAN_CONSENT_CLOSED);
        assertThat(catchThrowableOfType(BusinessException.class, () -> orders.quote(2, SalesChannel.APP,
                new OrderCreateService.QuoteRequest("BUY_NOW", List.of(new OrderCreateRequest.Line(1L, 1))))).code()).isEqualTo(ErrorCode.MINOR_ORDER_NOT_ALLOWED);
    }
}
