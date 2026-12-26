package com.shop.designreview;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;
import java.util.Map;

/** 꺼진 설계 검토의 메뉴 목록만 빈 값으로 돌려준다. 설계 자료 조회는 열지 않는다. */
@RestController
@ConditionalOnProperty(name = "shop.design-review.enabled", havingValue = "false", matchIfMissing = true)
public class DisabledDesignReviewController {
    private final AdminAuthorization authz;
    public DisabledDesignReviewController(AdminAuthorization authz) { this.authz = authz; }

    @GetMapping("/api/admin/design-review/screens")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> screens(@AuthenticationPrincipal AdminPrincipal p) {
        if (!authz.isSuperAdmin(p.adminUserId()))
            throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "최고 관리자만 볼 수 있습니다.");
        return Map.of("screens", List.of());
    }
}
