import { MutationCache, QueryCache, QueryClient } from "@tanstack/react-query";
import { isApiError } from "./api";
import { clearAiStorage } from "./aiRun";

/** 이 탭에서 로그인을 마쳤다는 표시 (세션 만료 안내를 보일지 정함) */
export const SIGNED_IN = "adminSignedIn";

// 서버 데이터 한 곳 (IM-539 A): 조회 캐시, 저장 뒤 해당 키 무효화.
// 세션이 끝나 401이 오면 로그인 쪽으로 보내고, 다시 로그인하면 원래 주소로 돌아온다 (IM-543 A).
// 2차 인증·비밀번호 변경 전 세션(403)은 로그인 쪽이 그 단계를 보인다.
function onAuthError(e: unknown) {
  if (!isApiError(e)) return;
  const here = location.pathname + location.search;
  if (location.pathname === "/login") return;
  const me = queryClient.getQueryData<{ adminUserId: number; stage: string }>(["me"]);
  const needsLogin = e.status === 401 || e.code === "ADMIN_MFA_REQUIRED" || e.code === "ADMIN_PASSWORD_CHANGE_REQUIRED";
  if (needsLogin && me?.stage === "ACTIVE") {
    window.dispatchEvent(new Event("admin-session-expired"));
    return;
  }
  if (e.status === 401) {
    // 이 탭에서 로그인한 적이 있을 때만 "만료" 안내 (처음 연 경우는 그냥 로그인 쪽)
    const expired = sessionStorage.getItem(SIGNED_IN) === "1";
    sessionStorage.removeItem(SIGNED_IN);
    clearAiStorage();   // 다음에 다른 관리자가 이 탭에서 로그인해도 앞 사람의 질문이 이어지지 않게
    location.assign(`/login?${expired ? "reason=expired&" : ""}next=${encodeURIComponent(here)}`);
  }
  else if (e.code === "ADMIN_MFA_REQUIRED" || e.code === "ADMIN_PASSWORD_CHANGE_REQUIRED")
    location.assign(`/login?next=${encodeURIComponent(here)}`);
}

export const queryClient = new QueryClient({
  queryCache: new QueryCache({ onError: onAuthError }),
  mutationCache: new MutationCache({ onError: onAuthError }),
  defaultOptions: { queries: { retry: false, refetchOnWindowFocus: false } },
});

/** 이 사이트 안의 경로인지 (정해진 모양만 받음) */
const inside = (next: string) => next.startsWith("/") && !/[\\\u0000-\u001f\u007f]/.test(next) && !next.split(/[?#]/)[0].includes("//");

/** 다시 로그인 뒤 돌아갈 곳: 사이트 안 경로만 (/login 자신은 제외) */
export function safeNext(next: string | null): string {
  return next && inside(next) && !next.startsWith("/login") ? next : "/";
}
