package com.shop.admin.service;

import com.shop.admin.mapper.AdminAccountMapper;
import com.shop.admin.mapper.AdminMapper;
import com.shop.common.web.BusinessException;
import com.shop.common.web.ErrorCode;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * 권한과 담당 범위 (AD-8 A·AD-10 A·AD-11 A·AD-13 A·AD-14 A, IM-119 A·IM-121 A).
 * 권한은 효력 있는 역할 권한의 합집합(메뉴:동작), 창고 범위는 전체(Y) 또는 창고 행이 있어야 하고 행이 없으면 볼 수 없다.
 */
@Service
public class AdminAuthorization {

    private final AdminMapper mapper;
    private final AdminAccountMapper accounts;
    private final Clock clock;

    public AdminAuthorization(AdminMapper mapper, AdminAccountMapper accounts, Clock clock) {
        this.mapper = mapper;
        this.accounts = accounts;
        this.clock = clock;
    }

    public List<String> permissions(long adminUserId) {
        return mapper.findEffectivePermissions(adminUserId, LocalDateTime.now(clock));
    }

    public void requirePermission(long adminUserId, String menuCd, String actionCd) {
        if (!permissions(adminUserId).contains(menuCd + ":" + actionCd))
            throw new BusinessException(ErrorCode.ADMIN_PERMISSION_DENIED, "권한이 없습니다: " + menuCd + " " + actionCd);
    }

    /** 효력 있는 최고 관리자 역할이 있는가: 분리 보관된 개인정보 열람 (구현 IM-864 B) */
    public boolean isSuperAdmin(long adminUserId) {
        return accounts.countEffectiveRoleCd(adminUserId, "SUPER_ADMIN", LocalDateTime.now(clock)) > 0;
    }

    /** 담당 창고 ID 목록 (전체 담당이면 -1이 들어 있음) */
    public List<Long> warehouseScopes(long adminUserId) {
        return mapper.findWarehouseScopes(adminUserId, LocalDateTime.now(clock));
    }

    /** 담당 브랜드 ID 목록. 상위 브랜드를 담당하면 그 라인도 들어 있다 (전체 담당이면 -1) */
    public List<Long> brandScopes(long adminUserId) {
        return mapper.findBrandScopes(adminUserId, LocalDateTime.now(clock));
    }

    /** 대상 창고가 모두 담당 범위 안이어야 한다. 대상이 없으면(없는 행) 검사하지 않고 서비스가 404를 낸다 */
    public void requireWarehouses(long adminUserId, Collection<Long> warehouseIds) {
        List<Long> targets = warehouseIds.stream().filter(Objects::nonNull).distinct().toList();
        if (targets.isEmpty()) return;
        List<Long> scopes = warehouseScopes(adminUserId);
        if (scopes.contains(-1L) || scopes.containsAll(targets)) return;
        throw new BusinessException(ErrorCode.ADMIN_SCOPE_DENIED, "담당 창고가 아닙니다.");
    }

    /** 대상 브랜드가 모두 담당 범위 안이어야 한다. 상위 브랜드를 담당하면 하위 라인도 포함 (AD-13 A, IM-149 A) */
    public void requireBrands(long adminUserId, Collection<Long> brandIds) {
        LocalDateTime now = LocalDateTime.now(clock);
        for (Long b : brandIds.stream().filter(Objects::nonNull).distinct().toList())
            if (mapper.countBrandScope(adminUserId, b, now) == 0)
                throw new BusinessException(ErrorCode.ADMIN_SCOPE_DENIED, "담당 브랜드가 아닙니다.");
    }

    /** 관리자가 그 브랜드를 담당하는가 (담당 MD 지정 검사, 상품 결정 41 C, IM-180 A) */
    public boolean hasBrand(long adminUserId, long brandId) {
        return mapper.countBrandScope(adminUserId, brandId, LocalDateTime.now(clock)) > 0;
    }
}
