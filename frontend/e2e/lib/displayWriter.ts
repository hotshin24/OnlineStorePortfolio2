import type { Admin } from "./admin";

// 작성자와 승인자를 나누기 위한 시험 전용 역할. SUPER_ADMIN·APPROVE는 주지 않는다.
const MENUS = ["PRM_EXHIBITION", "PRM_NOTICE", "PRM_DISPLAY_PAGE", "PRM_DISPLAY_CONTENT"];
const REQUIRED = MENUS.flatMap(menu => [`${menu}:READ`, `${menu}:WRITE`]);
const ROLE_CD = "E2E_DISPLAY_WRITER";
type Role = { adminRoleId: number; roleCd: string; useYn: string };
type Permission = { adminPermissionId: number; menuCd: string; permissionActionCd: string };

export async function prepareDisplayWriter(a: Pick<Admin, "call">): Promise<void> {
  const users = await a.call<{ adminUserId: number; loginId: string }[]>("GET", "/api/admin/admin-users");
  const md = users.find(user => user.loginId === "md.kim");
  if (!md) throw new Error("전시 작성 시험 관리자 없음 md.kim");
  const permissions = await a.call<Permission[]>("GET", "/api/admin/admin-permissions");
  const ids = REQUIRED.map(key => {
    const permission = permissions.find(p => `${p.menuCd}:${p.permissionActionCd}` === key);
    if (!permission) throw new Error(`전시 작성 시험 권한 없음 ${key}`);
    return permission.adminPermissionId;
  });
  const roles = await a.call<Role[]>("GET", "/api/admin/admin-roles");
  let role = roles.find(r => r.roleCd === ROLE_CD);
  if (role && role.useYn !== "Y") throw new Error(`전시 작성 시험 역할 사용 중지 ${ROLE_CD}`);
  if (!role) role = await a.call<Role>("POST", "/api/admin/admin-roles", {
    roleCd: ROLE_CD, roleNm: "화면 시험 전시 작성", roleDesc: "전시 4개 메뉴 READ·WRITE 전용",
    reasonCd: "PERMISSION_STRUCTURE_CHANGED", reasonCn: "전시 시험의 작성자와 승인자 분리",
  });
  const detail = await a.call<{ permissionIds: number[] }>("GET", `/api/admin/admin-roles/${role.adminRoleId}`);
  if (detail.permissionIds.some(id => !ids.includes(id))) throw new Error("전시 작성 시험 역할에 예상하지 않은 권한이 있음");
  if (ids.some(id => !detail.permissionIds.includes(id))) await a.call("PUT", `/api/admin/admin-roles/${role.adminRoleId}/permissions`, {
    permissionIds: ids, reasonCd: "PERMISSION_STRUCTURE_CHANGED", reasonCn: "전시 시험의 작성 권한 준비",
  });
  const held = await a.call<{ roles: { roleCd: string; revokedAt: string | null }[] }>("GET", `/api/admin/admin-users/${md.adminUserId}`);
  if (!held.roles.some(r => r.roleCd === ROLE_CD && !r.revokedAt)) await a.call("POST", `/api/admin/admin-users/${md.adminUserId}/roles`, {
    adminRoleId: role.adminRoleId, validFromAt: null, validToAt: null,
    reasonCd: "TEMPORARY_DUTY", reasonCn: "전시 시험 작성자 권한 준비",
  });
}

export function assertDisplayWriter(me: { superAdmin: boolean; permissions: string[] }): void {
  if (me.superAdmin || REQUIRED.some(key => !me.permissions.includes(key)) || me.permissions.some(key => !REQUIRED.includes(key)))
    throw new Error("전역 준비의 전시 작성자 권한 불일치 md.kim");
}
