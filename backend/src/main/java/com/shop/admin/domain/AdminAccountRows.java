package com.shop.admin.domain;

import com.shop.common.persistence.Audited;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 관리자 계정 관리 행 (IM-201 A~IM-208 A). 계정·역할 부여·담당 범위·권한 변경 이력 */
public final class AdminAccountRows {

    private AdminAccountRows() {}

    /** 계정 발급·상태 변경 SYS_ADMIN_USER */
    public static class User extends Audited {
        public Long adminUserId;
        public String loginId;
        public String employeeNo;
        public String adminNm;
        public String adminUserStatusCd;
        public String lockReasonCd;
        public LocalDateTime statusChangedAt;
        public byte[] mobilePhoneNumberEnc;
        public byte[] mobilePhoneNumberHash;
        public byte[] emailEnc;
        public byte[] emailHash;
        public String hashKeyVer;
        public String passwordHash;
        public LocalDateTime passwordChangedAt;
        public String previousPasswordHashJson;
        public int consecutiveAuthenticationFailureCnt;
        public LocalDateTime lastLoginAt;
        public String piiRetentionReasonCd;
        public LocalDate piiRetentionBaseDt;
        public LocalDate piiRetentionEndDt;
        public LocalDateTime piiPurgedAt;
        public LocalDateTime createdAt;
        /** 조건부 UPDATE의 이전 상태 */
        public String expectStatusCd;
    }

    /** 관리자-역할 SYS_ADMIN_USER_ROLE */
    public static class UserRole extends Audited {
        public Long adminUserRoleId;
        public Long adminUserId;
        public Long adminRoleId;
        public String roleCd;
        public LocalDateTime validFromAt;
        public LocalDateTime validToAt;
        public Long grantedByAdminUserId;
        public LocalDateTime revokedAt;
        public Long revokedByAdminUserId;
        public String revocationReasonCd;
        public String revocationReasonCn;
    }

    /** 관리자-담당 범위 SYS_ADMIN_USER_SCOPE */
    public static class UserScope extends Audited {
        public Long adminUserScopeId;
        public Long adminUserId;
        public String scopeTypeCd;
        public String allTargetYn;
        public Long warehouseId;
        public Long brandId;
        public LocalDateTime validFromAt;
        public LocalDateTime validToAt;
        public Long grantedByAdminUserId;
        public LocalDateTime revokedAt;
        public Long revokedByAdminUserId;
        public String revocationReasonCd;
        public String revocationReasonCn;
    }

    /** 권한 변경 이력 SYS_ADMIN_ACCESS_RIGHT_CHANGE_HIST (AD-19 A) 전체 컬럼 */
    public static class Hist extends Audited {
        public Long adminAccessRightChangeHistId;
        public String accessRightChangeTypeCd;
        public LocalDateTime processedAt;
        public Long targetAdminUserId;
        public Long adminRoleId;
        public Long adminPermissionId;
        public Long adminUserRoleId;
        public String scopeTypeCd;
        public String allTargetYn;
        public Long warehouseId;
        public Long brandId;
        public Long adminUserScopeId;
        public String beforeValueJson;
        public String afterValueJson;
        public String accessRightChangeReasonCd;
        public String accessRightChangeReasonCn;
        public Long processedByAdminUserId;
    }

    /** 역할 마스터 (부여 검사용) */
    public static class Role {
        public Long adminRoleId;
        public String roleCd;
        public String roleNm;
        public String useYn;
        public LocalDateTime deletedAt;
    }
}
