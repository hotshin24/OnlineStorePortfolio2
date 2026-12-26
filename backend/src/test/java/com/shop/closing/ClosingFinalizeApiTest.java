package com.shop.closing;

import com.shop.admin.api.AdminStockClosingController;
import com.shop.admin.service.ActionLogWriter;
import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClosingFinalizeApiTest {
    @Test
    void protectedScreenApisRejectAdminWithoutPermission() {
        var mapper = mock(com.shop.admin.mapper.AdminMapper.class);
        when(mapper.findEffectivePermissions(eq(9L), any())).thenReturn(List.of());
        var authz = new AdminAuthorization(mapper, mock(com.shop.admin.mapper.AdminAccountMapper.class), Clock.systemUTC());
        var interceptor = new com.shop.admin.web.AdminPermissionInterceptor(authz, mock(com.shop.admin.query.PiiAccessLogger.class));
        for (Class<?> type : List.of(AdminStockClosingController.class, com.shop.admin.api.AdminMediaUsageController.class)) {
            Object controller = mock(type);
            for (var method : type.getDeclaredMethods()) {
                if (method.getAnnotation(AdminPermission.class) == null) continue;
                var handler = new org.springframework.web.method.HandlerMethod(controller, method);
                assertThatThrownBy(() -> com.shop.common.actor.ActorContext.callAs(com.shop.common.actor.Actor.admin(9),
                        () -> interceptor.preHandle(new MockHttpServletRequest(), new org.springframework.mock.web.MockHttpServletResponse(), handler)))
                        .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.ADMIN_PERMISSION_DENIED));
            }
        }
    }

    @Test
    void opensWithApprovalPermissionAndAllWarehouseScope() throws Throwable {
        var method = AdminStockClosingController.class.getMethod("finalizeMonth", AdminPrincipal.class,
                jakarta.servlet.http.HttpServletRequest.class, String.class);
        var permission = method.getAnnotation(AdminPermission.class);
        assertThat(permission.menu()).isEqualTo("INV_MONTHLY_CLOSING");
        assertThat(permission.action()).isEqualTo("APPROVE");
        var service = mock(ClosingService.class);
        var authz = mock(AdminAuthorization.class);
        var logs = mock(ActionLogWriter.class);
        var api = new AdminStockClosingController(service, authz, logs, Clock.systemUTC());
        var principal = new AdminPrincipal(1, 1, "admin", AdminPrincipal.Stage.ACTIVE);
        var req = new MockHttpServletRequest();
        when(authz.warehouseScopes(1)).thenReturn(List.of(2L));
        assertThatThrownBy(() -> invoke(method, api, principal, req)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.ADMIN_SCOPE_DENIED));
        verifyNoInteractions(service, logs);
        when(authz.warehouseScopes(1)).thenReturn(List.of(-1L));
        var row = new ClosingMapper.Row();
        row.monthlyClosingId = 1L;
        row.closingYm = "202611";
        row.monthlyClosingStatusCd = "FINALIZED";
        when(service.finalizeMonth(YearMonth.of(2026, 11), 1)).thenReturn(row);
        assertThat(invoke(method, api, principal, req)).isSameAs(row);
        verify(logs).write(eq(1L), eq("STATUS_CHANGE"), eq("INV_MONTHLY_CLOSING"), any(), any(), any(), eq("INV_MONTHLY_CLOSING"), eq(1L));
    }

    private Object invoke(java.lang.reflect.Method method, Object api, Object principal, Object req) throws Throwable {
        try { return method.invoke(api, principal, req, "202611"); }
        catch (java.lang.reflect.InvocationTargetException e) { throw e.getCause(); }
    }
}
