package com.shop.admin.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDateTime;

/** 역할 관리·정기 점검 행 (관리자 AD-12 A·AD-19 A·AD-25 A, 구현 IM-445 A~IM-447 A) */
public final class AdminRoleRows {

    private AdminRoleRows() {
    }

    /** 역할 (SYS_ADMIN_ROLE). holderCnt = 지금 효력 있는 보유자 수 */
    public static class RoleRow extends Audited {
        public Long adminRoleId;
        public String roleCd;
        public String roleNm;
        public String roleDesc;
        public String useYn;
        public LocalDateTime useStatusChangedAt;
        public Integer holderCnt;
    }

    /** 권한 (SYS_ADMIN_PERMISSION). piiYn = 개인정보 권한(가림 해제·다운로드, AD-9 A) */
    public static class PermissionRow {
        public long adminPermissionId;
        public String menuCd;
        public String permissionActionCd;
        public String internetIsolationRequiredYn;
        public String piiYn;
    }

    /** 역할-권한 행 (SYS_ADMIN_ROLE_PERMISSION) */
    public static class RolePermission extends Audited {
        public long adminRoleId;
        public long adminPermissionId;

        public RolePermission(long adminRoleId, long adminPermissionId) {
            this.adminRoleId = adminRoleId;
            this.adminPermissionId = adminPermissionId;
        }
    }

    /** 정기 점검 대상: 회수되지 않은 역할 보유 한 줄 (AD-25 A) */
    public static class ReviewTarget {
        public long adminUserId;
        public String loginId;
        public String adminNm;
        public String adminUserStatusCd;
        public long adminUserRoleId;
        public String roleCd;
        public String roleNm;
        public LocalDateTime validFromAt;
        public LocalDateTime validToAt;
        public boolean effective;
        public boolean piiPermission;
        public boolean isolationPermission;
        public String scopes;
    }
}
