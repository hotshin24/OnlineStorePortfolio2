package com.shop.admin.api;

import com.shop.admin.mapper.AdminMapper;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import com.shop.delivery.service.DeliveryWarehouses;
import com.shop.order.service.ConsumerWithdrawalReturnService;
import com.shop.order.service.ReturnRefundBreakdown;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WithdrawalReturnScopeTest {
    private final AdminMapper mapper = mock(AdminMapper.class);
    private final AdminAuthorization authz = new AdminAuthorization(mapper, null, Clock.systemUTC());
    private final DeliveryWarehouses warehouses = mock(DeliveryWarehouses.class);
    private final ConsumerWithdrawalReturnService returns = mock(ConsumerWithdrawalReturnService.class);
    private final ReturnRefundBreakdown breakdown = mock(ReturnRefundBreakdown.class);
    private final AdminWarehouseController controller = new AdminWarehouseController(null, null, null, null,
            warehouses, authz, returns, null, Clock.systemUTC(), breakdown);
    private final AdminPrincipal principal = new AdminPrincipal(7, 8, "worker", AdminPrincipal.Stage.ACTIVE);

    private void scope(List<Long> scopes) {
        when(returns.shipmentOf(11)).thenReturn(31L);
        when(warehouses.ofShipment(31L)).thenReturn(41L);
        when(mapper.findWarehouseScopes(eq(7L), any())).thenReturn(scopes);
    }

    private void lines() {
        when(returns.orderOf(11)).thenReturn(21L);
        when(breakdown.ofOrder(21)).thenReturn(List.of(line(11, 1), line(12, 1), line(11, 2)));
    }

    @Test void assignedWarehouseReturnsOnlyRequestedItemAndKeepsAllItsRounds() {
        scope(List.of(41L));
        lines();
        assertThat(controller.withdrawalReturns(principal, 11)).containsExactly(line(11, 1), line(11, 2));
        verify(breakdown).ofOrder(21);
    }

    @Test void allWarehousesStillReturnsOnlyRequestedItem() {
        scope(List.of(-1L));
        lines();
        assertThat(controller.withdrawalReturns(principal, 11)).containsExactly(line(11, 1), line(11, 2));
    }

    @Test void emptyScopeRejectsBeforeReadingAmounts() {
        scope(List.of());
        assertThatThrownBy(() -> controller.withdrawalReturns(principal, 11))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ADMIN_SCOPE_DENIED));
        verifyNoInteractions(breakdown);
    }

    @Test void noReturnForRequestedItemReturnsEmpty() {
        scope(List.of(41L));
        when(returns.orderOf(11)).thenReturn(21L);
        when(breakdown.ofOrder(21)).thenReturn(List.of(line(12, 1)));
        assertThat(controller.withdrawalReturns(principal, 11)).isEmpty();
    }

    @Test void missingShipmentReturnsEmptyWithoutReadingAmounts() {
        when(returns.shipmentOf(11)).thenReturn(null);
        assertThat(controller.withdrawalReturns(principal, 11)).isEmpty();
        verifyNoInteractions(breakdown);
    }

    private static ReturnRefundBreakdown.Line line(long item, int seq) {
        return new ReturnRefundBreakdown.Line(item, seq, 1, null, 1000, 0, 0, 0, 1000, 91L, true, 0, 0, 0);
    }
}
