import { useQuery, useQueryClient } from "@tanstack/react-query";
import { adminCall } from "./api";
import { MENU_GROUPS } from "../config/menu";

// 관리자 15 계정·역할 API (구현 IM-201~IM-211, IM-442~IM-448, 화면 IM-722~IM-727). 계정 목록·상세는 접속 기록 사유가 SYSTEM_OPERATION 고정이라 머리글 없음

export type Row = Record<string, unknown>;
export type Reason = { reasonCd: string; reasonCn: string | null };
export type AdminUser = {
  adminUserId: number; loginId: string; employeeNo: string; adminNm: string; adminUserStatusCd: string; lockReasonCd?: string | null;
  statusChangedAt?: string; mobilePhoneMasked?: string | null; emailMasked?: string | null; passwordChangedAt?: string | null;
  consecutiveAuthenticationFailureCnt?: number; lastAuthenticationFailedAt?: string | null; lastLoginAt?: string | null; createdAt?: string; roleNms?: string | null;
  piiRetentionEndDt?: string | null; roles?: Row[]; scopes?: Row[]; hists?: Row[];
};
export type Options = {
  roles: { adminRoleId: number; roleCd: string; roleNm: string }[];
  warehouses: { warehouseId: number; warehouseCd: string; warehouseNm: string }[];
  brands: { brandId: number; brandCd: string; brandNm: string; brandTypeCd: string }[];
};
export type Role = { adminRoleId: number; roleCd: string; roleNm: string; roleDesc: string | null; useYn: string; useStatusChangedAt: string | null; holderCnt: number };
export type Permission = { adminPermissionId: number; menuCd: string; permissionActionCd: string; piiYn: string; internetIsolationRequiredYn: string };
export type ReviewTarget = {
  adminUserId: number; loginId: string; adminNm: string; adminUserStatusCd: string; adminUserRoleId: number; roleCd: string; roleNm: string;
  validFromAt: string; validToAt: string | null; scopes: string | null; effective: boolean; piiPermission: boolean; isolationPermission: boolean;
};
export type Review = { targets: ReviewTarget[]; adminCnt: number; piiHolderCnt: number; isolationHolderCnt: number; lastReviewedAt: string | null; nextDueDt: string | null };

const U = "/api/admin/admin-users";
const send = <T,>(path: string, method: string, body?: unknown) => adminCall<T>(path, { method, body: JSON.stringify(body ?? {}) });

export function fetchUsers(status: string, q: string): Promise<AdminUser[]> {
  const p = new URLSearchParams({ limit: "200" });
  if (status) p.set("status", status);
  if (q.trim()) p.set("q", q.trim());
  return adminCall(`${U}?${p}`);
}
export const fetchUser = (id: number) => adminCall<AdminUser>(`${U}/${id}`);
export function useAccountOptions() {
  return useQuery({ queryKey: ["adminUserOptions"], queryFn: () => adminCall<Options>(`${U}/options`), staleTime: 300_000 });
}

export type Grant = { validFromAt: string | null; validToAt: string | null };
export const createUser = (b: Row) => send<{ adminUserId: number; loginId: string }>(U, "POST", b);
export const grantRole = (id: number, adminRoleId: number, g: Grant, r: Reason) => send(`${U}/${id}/roles`, "POST", { adminRoleId, ...g, ...r });
export const grantScope = (id: number, s: { scopeTypeCd: string; allTargetYn: string; warehouseId: number | null; brandId: number | null }, g: Grant, r: Reason) =>
  send(`${U}/${id}/scopes`, "POST", { ...s, ...g, ...r });
export const revoke = (id: number, kind: "roles" | "scopes", rowId: number, revocationReasonCd: string, r: Reason) =>
  send(`${U}/${id}/${kind}/${rowId}/revoke`, "POST", { revocationReasonCd, ...r });
export const changePeriod = (id: number, kind: "roles" | "scopes", rowId: number, g: Grant, r: Reason) => send(`${U}/${id}/${kind}/${rowId}/period`, "PUT", { ...g, ...r });
export const accountAction = (id: number, action: "suspend" | "unlock" | "password-reset" | "retire", r: Reason) => send(`${U}/${id}/${action}`, "POST", r);
export const changeContact = (id: number, mobilePhone: string | null, email: string | null) => send(`${U}/${id}/contact`, "PUT", { mobilePhone, email });

export const fetchRoles = () => adminCall<Role[]>("/api/admin/admin-roles");
export const fetchRole = (id: number) => adminCall<{ role: Role; permissionIds: number[] }>(`/api/admin/admin-roles/${id}`);
export const fetchPermissions = () => adminCall<Permission[]>("/api/admin/admin-permissions");
export const createRole = (b: { roleCd: string; roleNm: string; roleDesc: string | null } & Reason) => send<Role>("/api/admin/admin-roles", "POST", b);
export const updateRole = (id: number, roleNm: string, roleDesc: string | null) => send(`/api/admin/admin-roles/${id}`, "PUT", { roleNm, roleDesc });
export const roleUse = (id: number, stop: boolean, r: Reason | null) => send(`/api/admin/admin-roles/${id}/${stop ? "stop" : "resume"}`, "POST", r ?? {});
export const savePermissions = (id: number, permissionIds: number[], r: Reason) =>
  send<{ added: number[]; removed: number[] }>(`/api/admin/admin-roles/${id}/permissions`, "PUT", { permissionIds, ...r });
export const fetchReview = () => adminCall<Review>("/api/admin/permission-review");
export const completeReview = (memoCn: string | null) => send<Row>("/api/admin/permission-review/complete", "POST", { memoCn });

export function useAccountRefresh() {
  const qc = useQueryClient();
  return () => {
    for (const k of ["adminUsers", "adminUser", "adminRoles", "adminRole", "permissionReview"]) void qc.invalidateQueries({ queryKey: [k] });
  };
}

/** datetime-local 값("2026-12-18T09:00") → 서버 LocalDateTime, 비우면 null */
export const at = (v: string) => (v ? `${v}:00` : null);

/** 지금 시각을 서버 LocalDateTime(한국 시각) 모양 문자열로: 유효 기간 비교용 */
export const nowLocal = () => new Date(Date.now() - new Date().getTimezoneOffset() * 60000).toISOString().slice(0, 19);

export const dt = (v: unknown) => (v ? String(v).replace("T", " ").slice(0, 16) : "-");

/** 권한 표 검사 (화면 IM-725 A, 서버 400 규칙과 같음): 같은 메뉴 조회 없이 다른 동작을 고르면 안내 */
export function permissionProblem(perms: Permission[], ids: Set<number>): string {
  const byId = new Map(perms.map((p) => [p.adminPermissionId, p]));
  const read = new Set([...ids].map((i) => byId.get(i)).filter((p) => p?.permissionActionCd === "READ").map((p) => p!.menuCd));
  const bad = [...ids].map((i) => byId.get(i)).filter((p) => p && p.permissionActionCd !== "READ" && !read.has(p.menuCd));
  const names = new Map(MENU_GROUPS.flatMap((g) => g.items).map((m) => [m.code, m.name]));
  return bad.length ? `조회 없이 다른 동작을 고른 메뉴가 있습니다: ${[...new Set(bad.map((p) => names.get(p!.menuCd) ?? p!.menuCd))].join(", ")}` : "";
}
