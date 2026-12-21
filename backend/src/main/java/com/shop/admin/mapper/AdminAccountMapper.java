package com.shop.admin.mapper;

import com.shop.admin.domain.AdminAccountRows.*;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 관리자 계정 관리 (IM-201 A~IM-211 A): 발급, 역할·범위 부여·회수·기간 변경, 정지·해제, 재설정, 퇴사, 장기 미사용 잠금 배치 */
@Mapper
public interface AdminAccountMapper {

    // 계정
    int insertUser(User row);

    /** 계정 행 잠금 (부여·상태 처리의 첫 잠금, IM-208 A) */
    User lockUser(long adminUserId);

    Long findUserIdByLoginId(String loginId);

    Long findUserIdByEmployeeNo(String employeeNo);

    Long findUserIdByPhoneHash(@Param("hashes") List<byte[]> hashes);

    /** 상태 전이: 이전 상태 조건 UPDATE (AD-4 A) */
    int updateStatus(User row);

    /** 비밀번호 재설정: 임시 비밀번호, 대기, 잠금 사유·실패 수 비움 (AD-4 A, AD-5 A) */
    int resetPassword(User row);

    /** 퇴사: 상태·보유 사유·기산·파기 예정 (AD-7 A, AD-27 A) */
    int retire(User row);

    /** 발급·부여 고를 값 (구현 IM-724 A) */
    List<Map<String, Object>> findRoleOptions();

    List<Map<String, Object>> findWarehouseOptions();

    List<Map<String, Object>> findBrandOptions();

    List<Map<String, Object>> findUsers(@Param("status") String status, @Param("q") String q, @Param("limit") int limit);

    Map<String, Object> findUserDetail(long adminUserId);

    List<Map<String, Object>> findUserRoles(long adminUserId);

    List<Map<String, Object>> findUserScopes(long adminUserId);

    List<Map<String, Object>> findHists(@Param("adminUserId") long adminUserId, @Param("limit") int limit);

    // 역할·범위
    Role findRole(long adminRoleId);

    int countWarehouse(long warehouseId);

    int countBrand(long brandId);

    /** 지금 효력 있는 역할 중 이 코드가 있는가 (정지 해제는 최고 관리자, IM-204 A) */
    int countEffectiveRoleCd(@Param("adminUserId") long adminUserId, @Param("roleCd") String roleCd, @Param("now") LocalDateTime now);

    int insertUserRole(UserRole row);

    UserRole lockUserRole(long adminUserRoleId);

    /** 회수되지 않은 그 관리자·역할 행 (같은 역할 중복 부여 검사, 함수 UK와 같은 조건) */
    UserRole findOpenUserRole(@Param("adminUserId") long adminUserId, @Param("adminRoleId") long adminRoleId);

    List<UserRole> lockOpenUserRoles(long adminUserId);

    int revokeUserRole(UserRole row);

    int updateUserRolePeriod(UserRole row);

    int insertUserScope(UserScope row);

    UserScope lockUserScope(long adminUserScopeId);

    UserScope findOpenUserScope(@Param("adminUserId") long adminUserId, @Param("scopeTypeCd") String scopeTypeCd, @Param("targetId") long targetId);

    List<UserScope> lockOpenUserScopes(long adminUserId);

    int revokeUserScope(UserScope row);

    int updateUserScopePeriod(UserScope row);

    int insertHist(Hist row);

    // 장기 미사용 잠금 배치 (AD-6 A)
    List<Long> findInactiveTargets(@Param("before") LocalDateTime before, @Param("after") long after, @Param("limit") int limit);

    int lockInactive(@Param("row") User row, @Param("before") LocalDateTime before);

    /** 연락처 변경 (AD-49 A, 구현 IM-443 A) */
    int updateContact(com.shop.admin.domain.AdminAccountRows.User u);

    /** 역할 부여 때 역할 행 공유 잠금 (구현 IM-445 A) */
    com.shop.admin.domain.AdminAccountRows.Role findRoleForShare(@Param("adminRoleId") Long adminRoleId);
}
