package com.shop.admin.mapper;

import com.shop.admin.domain.AdminAccountRows.Hist;
import com.shop.admin.domain.AdminRoleRows.PermissionRow;
import com.shop.admin.domain.AdminRoleRows.ReviewTarget;
import com.shop.admin.domain.AdminRoleRows.RolePermission;
import com.shop.admin.domain.AdminRoleRows.RoleRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 역할 관리·정기 점검 (관리자 AD-12 A·AD-19 A·AD-25 A, 구현 IM-445 A~IM-447 A) */
@Mapper
public interface AdminRoleMapper {

    List<RoleRow> findRoles(@Param("now") LocalDateTime now);

    RoleRow findRole(@Param("adminRoleId") long adminRoleId, @Param("now") LocalDateTime now);

    RoleRow lockRole(@Param("adminRoleId") long adminRoleId);

    Long findRoleIdByCd(@Param("roleCd") String roleCd);

    boolean existsReservedRoleCd(@Param("roleCd") String roleCd);

    int insertRole(RoleRow r);

    int updateRoleInfo(RoleRow r);

    int updateRoleUse(RoleRow r);

    /** 회수되지 않은 보유자 수 (기간이 지났어도 회수 전이면 셈, 잠금 읽기) */
    int countOpenHolders(@Param("adminRoleId") long adminRoleId);

    /** 요청한 관리자가 그 역할을 지금 효력 있게 가졌는지 (AD-12 A) */
    boolean holdsEffectively(@Param("adminUserId") long adminUserId, @Param("adminRoleId") long adminRoleId, @Param("now") LocalDateTime now);

    List<PermissionRow> findPermissions();

    List<Long> findRolePermissionIds(@Param("adminRoleId") long adminRoleId);

    int insertRolePermission(RolePermission r);

    int deleteRolePermission(@Param("adminRoleId") long adminRoleId, @Param("adminPermissionId") long adminPermissionId);

    int insertHist(Hist h);

    List<ReviewTarget> findReviewTargets(@Param("now") LocalDateTime now);

    LocalDateTime findLastReviewAt();
}
