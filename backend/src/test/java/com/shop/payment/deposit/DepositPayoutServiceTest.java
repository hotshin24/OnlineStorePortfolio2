package com.shop.payment.deposit;

import com.shop.payment.point.PointLedgerService;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DepositPayoutServiceTest {
    @Test void adminEndpointsRequireExistingDepositPermissions() {
        var permissions = mock(com.shop.admin.mapper.AdminMapper.class);
        when(permissions.findEffectivePermissions(eq(9L), any())).thenReturn(java.util.List.of());
        var authz = new com.shop.admin.service.AdminAuthorization(permissions, mock(com.shop.admin.mapper.AdminAccountMapper.class), Clock.systemUTC());
        var interceptor = new com.shop.admin.web.AdminPermissionInterceptor(authz, mock(com.shop.admin.query.PiiAccessLogger.class));
        var api = new com.shop.admin.api.AdminDepositPayoutController(service, mock(DepositTransferService.class));
        for (var method : api.getClass().getDeclaredMethods()) {
            var rule = method.getAnnotation(com.shop.admin.web.AdminPermission.class);
            assertThat(rule).isNotNull();
            assertThat(rule.menu()).isEqualTo("PAY_DEPOSIT");
            String expected = switch (method.getName()) {
                case "list", "detail" -> "READ";
                case "requestTransfer" -> "WRITE";
                case "approve", "reject", "inquire" -> "APPROVE";
                default -> throw new AssertionError("권한 검사가 없는 관리자 진입점: " + method.getName());
            };
            assertThat(rule.action()).isEqualTo(expected);
            var handler = new org.springframework.web.method.HandlerMethod(api, method);
            assertThatThrownBy(() -> com.shop.common.actor.ActorContext.callAs(com.shop.common.actor.Actor.admin(9),
                    () -> interceptor.preHandle(new org.springframework.mock.web.MockHttpServletRequest(), new org.springframework.mock.web.MockHttpServletResponse(), handler)))
                    .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ADMIN_PERMISSION_DENIED));
        }
        verifyNoInteractions(mapper, ledger);
    }

    private final DepositPayoutMapper mapper = mock(DepositPayoutMapper.class);
    private final DepositLedgerService ledger = mock(DepositLedgerService.class);
    private final PointLedgerService members = mock(PointLedgerService.class);
    private final DepositPayoutService service = new DepositPayoutService(mapper, ledger, members, Clock.systemUTC());

    @Test void sameKeyReservesOnlyOnceAndRejectsDifferentAmount() {
        var row = new DepositPayoutMapper.Row();
        row.id = 5L; row.memberId = 7L; row.amount = 100L; row.status = "REQUESTED";
        when(mapper.findByKey("CUSTOMER:7:one")).thenReturn(null, row, row);
        doAnswer(call -> { ((DepositPayoutMapper.Row) call.getArgument(0)).id = 5L; return 1; }).when(mapper).insert(any());
        assertThat(service.request(7, "one", 100).id).isEqualTo(5);
        assertThat(service.request(7, "one", 100)).isSameAs(row);
        assertThatThrownBy(() -> service.request(7, "one", 101)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.DEPOSIT_REQUEST_KEY_REUSED));
        verify(ledger, times(1)).reservePayout(7, 5, 100);
        verify(mapper, times(1)).insert(any());
    }

    @Test void cancelRestoresOnlyOnceAndHidesOtherMembersRequest() {
        var row = new DepositPayoutMapper.Row();
        row.id = 5L; row.memberId = 7L; row.status = "REQUESTED";
        when(mapper.lock(5)).thenReturn(row);
        when(mapper.cancel(any())).thenReturn(1);
        assertThatThrownBy(() -> service.cancel(8, 5)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
        service.cancel(7, 5);
        row.status = "CANCELED";
        service.cancel(7, 5);
        verify(ledger, times(1)).cancelPayout(5);
        verify(mapper, times(1)).cancel(any());
    }
}
