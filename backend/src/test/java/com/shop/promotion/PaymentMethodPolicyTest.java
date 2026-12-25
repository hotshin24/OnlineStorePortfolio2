package com.shop.promotion;

import com.shop.TestcontainersConfiguration;
import com.shop.common.actor.Actor;
import com.shop.common.actor.ActorContext;
import com.shop.common.web.BusinessException;
import com.shop.promotion.service.DiscountPolicyService;
import com.shop.promotion.service.DiscountPolicyService.Detail;
import com.shop.promotion.service.DiscountPolicyService.PolicyInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 결제 수단 할인 정책의 등록과 결재 (PYC-254 A, PM-27 A). 스위치가 꺼졌을 때 거절하는 것은 CouponPolicyTest.instantDiscount가 본다 */
@SpringBootTest(properties = "shop.order.payment-method-discount-enabled=true")
@ActiveProfiles("testdata")
@Import(TestcontainersConfiguration.class)
@Transactional
class PaymentMethodPolicyTest {

    static final LocalDateTime START = LocalDateTime.now().plusDays(3).withNano(0), END = START.plusDays(10);
    static final long MD = 7, APPROVER = 1;

    @Autowired DiscountPolicyService policies;

    @Test
    @DisplayName("조건: 카드와 간편결제만. 카드사는 카드에만, 간편결제사는 간편결제에만 적고 비우면 아무거나다. 다른 할인에는 적을 수 없고, 쿠폰 칸이나 배송비 무료도 거절한다")
    void conditions() {
        assertThat(create(in("PAYMENT_METHOD_DISCOUNT", "CARD", "SHINHAN", null, 5, 1_000_000L)).policy()).satisfies(p ->
                assertThat(p.conditionPaymentMethodCd + "/" + p.conditionCardCompanyCd + "/" + p.conditionEasyPayProviderCd).isEqualTo("CARD/SHINHAN/null"));
        assertThat(create(in("PAYMENT_METHOD_DISCOUNT", "CARD", " ", null, 5, 1_000_000L)).policy().conditionCardCompanyCd).isNull();
        assertThat(create(in("PAYMENT_METHOD_DISCOUNT", "EASY_PAY", null, "KAKAO_PAY", 5, 1_000_000L)).policy().conditionEasyPayProviderCd).isEqualTo("KAKAO_PAY");
        for (PolicyInput bad : List.of(in("PAYMENT_METHOD_DISCOUNT", null, null, null, 5, 1_000_000L), in("PAYMENT_METHOD_DISCOUNT", "VIRTUAL_ACCOUNT", null, null, 5, 1_000_000L),
                in("PAYMENT_METHOD_DISCOUNT", "MOBILE_PHONE", null, null, 5, 1_000_000L), in("PAYMENT_METHOD_DISCOUNT", "CARD", null, "KAKAO_PAY", 5, 1_000_000L),
                in("PAYMENT_METHOD_DISCOUNT", "EASY_PAY", "SHINHAN", null, 5, 1_000_000L), in("PAYMENT_METHOD_DISCOUNT", "CARD", "OTHER", null, 5, 1_000_000L),
                in("INSTANT_DISCOUNT", "CARD", null, null, 5, 1_000_000L))) refused(bad);
        refused(new PolicyInput("PAYMENT_METHOD_DISCOUNT", "관리", "이름", null, "FREE_SHIPPING", null, null, null, 0, START, END, true, true, null, false, false, false,
                null, null, null, null, null, null, null, null, 1_000_000L, List.of(), null, "CARD", null, null));
        refused(new PolicyInput("PAYMENT_METHOD_DISCOUNT", "관리", "이름", null, "RATE", null, BigDecimal.valueOf(5), null, 0, START, END, true, true, null, false, false, false,
                null, null, null, null, null, 10, null, null, 1_000_000L, List.of(), null, "CARD", null, null));
    }

    @Test
    @DisplayName("결재받은 뒤 조건을 바꾸면 다시 결재받는다: 카드사를 빼서 넓히거나, 다른 카드사나 수단으로 바꿔도 같다. 이름만 바꾸면 승인이 그대로다. 결재 이력에 조건이 남는다")
    void changedConditionNeedsApproval() {
        Detail d = create(in("PAYMENT_METHOD_DISCOUNT", "CARD", "SHINHAN", null, 60, 20_000_000L));
        String no = d.policy().discountPolicyNo;
        assertThat(d.policy().approvalStatusCd).isEqualTo("PENDING");
        assertThat(d.approvals().getFirst().ruleJson.replace(": ", ":"))   // MySQL은 JSON을 읽을 때 쌍점 뒤를 띄운다
               .contains("\"conditionPaymentMethodCd\":\"CARD\"").contains("\"conditionCardCompanyCd\":\"SHINHAN\"");
        d = as(APPROVER, () -> policies.approve(APPROVER, no, rowVer(no), "확인", null));
        assertThat(d.policy().approvalStatusCd).isEqualTo("APPROVED");
        d = as(MD, () -> policies.update(MD, no, rowVer(no), in("PAYMENT_METHOD_DISCOUNT", "CARD", "SHINHAN", null, 60, 20_000_000L), null));
        assertThat(d.policy().approvalStatusCd).as("같은 조건").isEqualTo("APPROVED");
        for (String[] c : new String[][]{{"CARD", null, null}, {"CARD", "SAMSUNG", null}, {"EASY_PAY", null, "KAKAO_PAY"}}) {
            Detail u = as(MD, () -> policies.update(MD, no, rowVer(no), in("PAYMENT_METHOD_DISCOUNT", c[0], c[1], c[2], 60, 20_000_000L), null));
            assertThat(u.policy().approvalStatusCd).as(String.join("/", c[0], String.valueOf(c[1]), String.valueOf(c[2]))).isEqualTo("PENDING");
            assertThat(u.policy().conditionPaymentMethodCd + "/" + u.policy().conditionCardCompanyCd + "/" + u.policy().conditionEasyPayProviderCd).isEqualTo(c[0] + "/" + c[1] + "/" + c[2]);
            as(MD, () -> policies.revokeRequest(MD, no, rowVer(no), null));
        }
    }

    private static PolicyInput in(String type, String method, String card, String easy, int rate, Long budget) {
        return new PolicyInput(type, "관리", "카드 할인", null, "RATE", null, BigDecimal.valueOf(rate), null, 0, START, END, true, true, null, false, false, false,
                null, null, null, null, null, null, null, null, budget, List.of(), "연말 행사", method, card, easy);
    }

    private Detail create(PolicyInput in) { return as(MD, () -> policies.create(MD, in, null)); }

    private void refused(PolicyInput in) { assertThatThrownBy(() -> create(in)).as(in.toString()).isInstanceOf(BusinessException.class); }

    private long rowVer(String no) { return policies.detail(no).policy().rowVer; }

    private static <T> T as(long admin, java.util.function.Supplier<T> work) { return ActorContext.callAs(Actor.admin(admin), work); }
}
