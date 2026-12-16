import { useQuery } from "@tanstack/react-query";
import { adminCall } from "./api";

// 로그인한 관리자 (GET /api/admin/me): 이름, 권한 "메뉴:동작" 목록, 담당 창고, 단계 (ACTIVE·PASSWORD_CHANGE).
// 2차 인증 전이면 403 ADMIN_MFA_REQUIRED, 세션이 없으면 401 (로그인 쪽이 단계를 정할 때 쓴다).
export type Me = {
  adminUserId: number;
  loginId: string;
  adminNm: string;
  adminUserStatusCd: string;
  stage: "ACTIVE" | "PASSWORD_CHANGE" | "MFA_PENDING";
  permissions: string[];
  warehouseScopes: number[];
};

export const ME_KEY = ["me"] as const;

export function fetchMe(): Promise<Me> {
  return adminCall<Me>("/api/admin/me");
}

export function useMe() {
  return useQuery({ queryKey: ME_KEY, queryFn: fetchMe, staleTime: 60_000, retry: false });
}

/** 권한 확인: 메뉴의 READ가 있으면 메뉴가 보인다 (IM-540 A) */
export function can(me: Me | undefined, menu: string, action = "READ"): boolean {
  return !!me?.permissions.includes(`${menu}:${action}`);
}
