import { bindAccessReasonOwner } from "./accessReason";
import { useQuery } from "@tanstack/react-query";
import { adminCall, isApiError } from "./api";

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
  /** 최고 관리자 역할이 지금 유효한가. 메뉴 권한으로 나눌 수 없는 화면(관제센터)만 쓴다. 거절은 서버가 한다 */
  superAdmin?: boolean;
};

export const ME_KEY = ["me"] as const;

export function fetchMe(): Promise<Me> {
  return adminCall<Me>("/api/admin/me").then(me => { bindAccessReasonOwner(me.adminUserId); return me; });
}

export function useMe() {
  // 서버가 답하지 않으면 5초마다 다시 확인해, 서버가 돌아오면 저절로 이어진다
  return useQuery({ queryKey: ME_KEY, queryFn: fetchMe, staleTime: 60_000, retry: false, refetchInterval: (q) => (q.state.status === "error" && serverDown(q.state.error) ? 5_000 : false) });
}

/** 서버가 답하지 않음(연결 끊김, 5xx). 로그인이 풀린 401·403과 다르다: 그쪽은 lib/queryClient가 로그인 쪽으로 보낸다 */
export const serverDown = (e: unknown) => !isApiError(e) || e.status >= 500;

/** 권한 확인: 메뉴의 READ가 있으면 메뉴가 보인다 (IM-540 A) */
export function can(me: Me | undefined, menu: string, action = "READ"): boolean {
  return !!me?.permissions.includes(`${menu}:${action}`);
}
