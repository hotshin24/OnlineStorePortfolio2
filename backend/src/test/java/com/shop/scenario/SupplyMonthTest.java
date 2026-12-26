package com.shop.scenario;

import com.shop.TestcontainersConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 한 달 정산 시험(S-9)의 매입 부분만 먼저 돌린다 (27번): 2027-01-05 납품, 01-25 지급, 02-03 납품(2월에 치르지 않음). 금액은 시험_한달정산_S-9.md 2장의 값이다.
 * 정산(원가 평균, 은행 대사, 마감)은 여기서 보지 않는다. 통과해도 S-9가 통과한 것이 아니다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("testdata")
@Import({com.shop.EvidencePdfTestConfiguration.class, TestcontainersConfiguration.class, Phase2Shop.Clocks.class})
@TestPropertySource(properties = "shop.admin.cookie-secure=false")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@DirtiesContext
class SupplyMonthTest extends SupplyShop {

    @Test
    @DisplayName("한빛어패럴이 니트 90장을 22,500원에 납품하면 재고 90장, 원가와 매입 2,025,000원. 1-25에 부가세 202,500원과 함께 2,227,500원을 치르고, 요청한 사람은 승인하지 못한다. 2-03에 30,000원짜리 10장이 더 와도 1월 값은 그대로다")
    void deliverAndPay() {
        grantSupplyRoles();
        clock.set(day(14, 10, 0));
        long sp = supplier("한빛어패럴");
        String order = purchaseOrder(sp, styleNo, skuId, 90, 22_500, LocalDate.of(2027, 1, 5));

        clock.set(day(36, 10, 0));   // 2027-01-05
        Received r = receive(order, 90, "202612");
        expectedNormal += 90;
        stockIs(0, 0);
        assertThat(r.ledgerAmt()).isEqualTo(2_025_000);
        assertThat(r.costAmt()).isEqualTo(2_025_000);

        clock.set(day(56, 10, 0));   // 2027-01-25
        String pay = requestPayment(sp, List.of(r.ledgerId()), 2_025_000, LocalDate.of(2027, 1, 25), LocalDate.of(2027, 1, 5));
        JsonNode p = admin(BOSS, "GET", "/supplier-payments/" + pay, null, 200);
        admin(CLERK, "POST", "/supplier-payments/" + pay + "/approve", Map.of("rowVer", ver(p)), 403);
        p = approveAndPay(pay);
        assertThat(p.get("supplierPaymentStatusCd").asString()).isEqualTo("PAID");
        assertThat(p.get("paymentKrwAmt").asLong()).isEqualTo(2_227_500);
        assertThat(count("SELECT COUNT(*) FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_PAYMENT_NO = ? AND DATE(PAID_AT) = '2027-01-25' AND REQUESTED_BY_ADMIN_USER_ID <> APPROVED_BY_ADMIN_USER_ID", pay)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? AND SUPPLIER_PAYMENT_ID IS NULL", sp)).as("갚을 돈이 남지 않음").isZero();
        assertThat(supplyViolations()).isEmpty();

        clock.set(day(57, 10, 0));   // 2027-01-26
        String second = purchaseOrder(sp, styleNo, skuId, 10, 30_000, LocalDate.of(2027, 2, 3));
        clock.set(day(65, 10, 0));   // 2027-02-03
        Received later = receive(second, 10, "202701");
        expectedNormal += 10;
        stockIs(0, 0);
        assertThat(List.of(later.ledgerAmt(), later.costAmt())).containsExactly(300_000L, 300_000L);
        assertThat(count("SELECT SUM(KRW_AMT) FROM SCM_PURCHASE_LEDGER WHERE SUPPLIER_VENDOR_ID = ? AND SUPPLIER_PAYMENT_ID IS NULL", sp)).as("2월 안에 치르지 않는 돈").isEqualTo(300_000);
        assertThat(count("SELECT COUNT(*) FROM SCM_SUPPLIER_PAYMENT WHERE SUPPLIER_VENDOR_ID = ? AND PAYMENT_KRW_AMT = 2227500", sp)).as("1월의 지급은 그대로").isEqualTo(1);
        assertThat(supplyViolations()).isEmpty();
    }
}
