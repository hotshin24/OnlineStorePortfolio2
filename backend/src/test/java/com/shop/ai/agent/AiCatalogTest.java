package com.shop.ai.agent;

import com.shop.batch.SumChecks;
import com.shop.ai.answer.AiScreen;
import com.shop.delivery.service.DeliveryDailyCheckService;
import com.shop.inventory.service.InventoryReconService;
import com.shop.member.service.MemberWithdrawalBatchService;
import com.shop.order.service.OrderDailyCheckService;
import com.shop.payment.service.PaymentDailyCheckService;
import com.shop.product.service.ProductDisplayBatchService;
import com.shop.system.service.CodeDailyCheckService;
import com.shop.system.service.SystemDailyCheckService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class AiCatalogTest {

    @Test
    @DisplayName("규칙 설명표: 코드의 매일 검증 규칙이 하나도 빠짐없이 있고, 없어진 규칙이 남아 있지 않으며, 화면 코드가 맞다")
    void ruleGuide() {
        Map<String, BatchTools.Guide> guides = AiCatalog.guides();
        Set<String> rules = new HashSet<>(Set.of("INTERNAL_RECONCILIATION_COMMITMENT", "INTERNAL_RECONCILIATION_INBOUND_PLAN", "INTERNAL_RECONCILIATION_TRANSFER", "INTERNAL_RECONCILIATION_FREEBIE", "FIELD_DISCOVERY", "OVERDUE_INBOUND_PLAN"));
        Stream.of(OrderDailyCheckService.RULES, OrderDailyCheckService.COMPUTED_RULES, PaymentDailyCheckService.RULES, DeliveryDailyCheckService.RULES, InventoryReconService.RULES, MemberWithdrawalBatchService.CHECK_RULES,
                ProductDisplayBatchService.RULES, CodeDailyCheckService.RULES, SystemDailyCheckService.RULES).forEach(rules::addAll);
        Stream.of(SumChecks.INVENTORY, SumChecks.PAYMENT, SumChecks.ORDER).flatMap(List::stream).map(SumChecks.Rule::code).forEach(rules::add);
        assertThat(guides.keySet()).containsExactlyInAnyOrderElementsOf(rules);
        List<String> screens = Arrays.stream(AiScreen.values()).map(Enum::name).toList();
        assertThat(guides.values()).allSatisfy(g -> {
            assertThat(g.meaning()).isNotBlank();
            assertThat(g.todo()).isNotBlank();
            if (g.screen() != null) assertThat(screens).contains(g.screen());
        });
    }

    @Test
    @DisplayName("등록 목록: 모든 도구에 이름이 있고, 상품 등록 도우미는 수정 권한으로만 시작하며, 고객 도우미에는 관리자 메뉴를 쓰는 도구가 없다")
    void definitions() {
        Map<String, AiDefinition> all = new AiCatalog(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null).definitions("FAKE");
        assertThat(all.values()).allSatisfy(d -> {
            assertThat(AiCatalog.TOOL_NAMES.keySet()).containsAll(d.tools().stream().map(t -> t.name()).toList());
            if (d.forAdmin()) assertThat(d.startPermissions()).isNotEmpty();
            else {
                assertThat(d.tools()).allSatisfy(t -> assertThat(t.menu()).isNull());
                assertThat(d.caps().outputTokens()).as("끊긴 호출의 몫이 묶여도 한 번 더 부를 답 몫 (AI-85 B)").isEqualTo(2L * d.caps().requestOutputTokens());
            }
        });
        com.shop.ai.tool.AiSeen.OWN.forEach((tool, menus) -> assertThat(all.values().stream().flatMap(d -> d.tools().stream()).filter(x -> x.name().equals(tool)).findFirst().orElseThrow().ownMenus()).as("볼 수 있는 것만 주는 도구의 메뉴: " + tool).isEqualTo(menus));
        assertThat(all.get("PRODUCT_FINDER").caps().fullCost()).as("한 건 상한 (대기-52 A)").isEqualByComparingTo("0.0064");
        assertThat(all.get("SIZE_HELPER").caps().fullCost()).isEqualByComparingTo("0.0045");
        assertThat(all.values()).allSatisfy(d -> assertThat(d.timing().maxRetries()).isEqualTo(1));
        // 어느 도우미에도 치수처럼 소수를 받는 도구가 없다 (치수-한계 B)
        assertThat(all.values()).allSatisfy(d -> assertThat(d.tools()).allSatisfy(t -> {
            assertThat(t.name()).isNotEqualTo("closest_size");
            assertThat(t.params()).noneMatch(x -> x.type() == com.shop.ai.tool.AiTool.Type.DECIMAL);
        }));
        assertThat(all.values().stream().filter(AiDefinition::noFreeText)).extracting(AiDefinition::code).containsExactly("SIZE_HELPER");
        assertThat(all.get("SIZE_HELPER").topics()).containsOnlyKeys("FIT", "FABRIC", "HOW_TO_MEASURE", "MODEL").allSatisfy((k, v) -> assertThat(v).doesNotContainPattern("(?i)\\b(?:my|me|i|your?)\\b"));
        assertThat(all.get("PRODUCT_DRAFT").startPermissions()).containsExactly("PRD_STYLE:WRITE");
        assertThat(all.get("OPERATIONS_ASSISTANT").tools()).extracting(t -> t.name()).contains("sales_stat").hasSize(7);
        assertThat(AiCatalog.step("product_info", false) + AiCatalog.step("?", false)).doesNotContainPattern("[가-힣]");
    }
}
