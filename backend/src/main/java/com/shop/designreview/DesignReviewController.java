package com.shop.designreview;

import com.shop.admin.service.AdminAuthorization;
import com.shop.admin.web.AdminPermission;
import com.shop.admin.web.AdminPrincipal;
import com.shop.common.env.NotInProduction;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 설계 검토 조회. 개발 환경에서 켰을 때만 있고, 최고 관리자만, 읽기만 한다. 설계와 코드의 자리만 나가고 업무 자료와 개인정보가 없어 열람 사유와 접속 기록이 없다 */
@RestController
@NotInProduction
@ConditionalOnProperty(name = "shop.design-review.enabled", havingValue = "true")
@EnableConfigurationProperties(DesignReviewProperties.class)
@RequestMapping("/api/admin/design-review")
public class DesignReviewController {

    private final DesignReviewService review;
    private final AdminAuthorization authz;

    public DesignReviewController(DesignReviewService review, AdminAuthorization authz) {
        this.review = review;
        this.authz = authz;
    }

    @GetMapping("/screens")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> screens(@AuthenticationPrincipal AdminPrincipal p) {
        requireSuper(p);
        return review.screens();
    }

    @GetMapping("/summary")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> summary(@AuthenticationPrincipal AdminPrincipal p) {
        requireSuper(p);
        return review.summary();
    }

    @GetMapping("/domains/{domain}")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> domain(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String domain) {
        requireSuper(p);
        return review.domain(domain);
    }

    @GetMapping("/tables/{name}")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> table(@AuthenticationPrincipal AdminPrincipal p, @PathVariable String name) {
        requireSuper(p);
        return review.table(name);
    }

    @GetMapping("/findings")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> findings(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String domain, @RequestParam(required = false) String area, @RequestParam(required = false) String foundBy,
                                        @RequestParam(required = false) String result, @RequestParam(required = false) String severity, @RequestParam(required = false) String handling, @RequestParam(required = false) String id,
                                        @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        requireSuper(p);
        return review.findings(domain, area, foundBy, result, severity, handling, id, page, size);
    }

    /** @param pair 견줄 두 쪽. "DOC,FILE" */
    @GetMapping("/compare")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> compare(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(defaultValue = "DOC,FILE") String pair, @RequestParam(required = false) String domain, @RequestParam(required = false) String result,
                                       @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        requireSuper(p);
        String[] s = pair.split(",");
        if (s.length != 2) throw new BusinessException(ErrorCode.INVALID_REQUEST, "견줄 두 쪽을 골라 주세요.");
        return review.compare(s[0], s[1], domain, result, page, size);
    }

    @GetMapping("/history")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> history(@AuthenticationPrincipal AdminPrincipal p) {
        requireSuper(p);
        return review.history();
    }

    @GetMapping("/impact")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> impact(@AuthenticationPrincipal AdminPrincipal p, @RequestParam(required = false) String table, @RequestParam(required = false) String column) {
        requireSuper(p);
        return review.impact(table == null || table.isBlank() ? null : table, column == null || column.isBlank() ? null : column);
    }

    @GetMapping("/schema-check")
    @AdminPermission(menu = "SYS_AI", action = "READ")
    public Map<String, Object> schemaCheck(@AuthenticationPrincipal AdminPrincipal p) {
        requireSuper(p);
        return review.schemaCheck();
    }

    private void requireSuper(AdminPrincipal p) {
        if (!authz.isSuperAdmin(p.adminUserId())) throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "최고 관리자만 볼 수 있습니다.");
    }
}
