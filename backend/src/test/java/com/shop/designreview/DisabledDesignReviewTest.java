package com.shop.designreview;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DisabledDesignReviewTest {
    private final AdminAuthorization authz = mock(AdminAuthorization.class);
    private ApplicationContextRunner context() {
        return new ApplicationContextRunner().withBean(AdminAuthorization.class, () -> authz)
                .withUserConfiguration(DisabledDesignReviewController.class);
    }
    @Test
    void disabledReturnsEmptyScreensOnlyToSuperAdmin() {
        when(authz.isSuperAdmin(7L)).thenReturn(true);
        context().run(c -> {
            var controller = c.getBean(DisabledDesignReviewController.class);
            assertThat(controller.screens(new AdminPrincipal(7, 1, "admin", AdminPrincipal.Stage.ACTIVE)))
                    .containsEntry("screens", java.util.List.of());
            assertThatThrownBy(() -> controller.screens(new AdminPrincipal(8, 1, "other", AdminPrincipal.Stage.ACTIVE)))
                    .isInstanceOf(BusinessException.class);
        });
    }
    @Test
    void enabledDoesNotRegisterFallback() {
        context().withPropertyValues("shop.design-review.enabled=true")
                .run(c -> assertThat(c).doesNotHaveBean(DisabledDesignReviewController.class));
    }
}
