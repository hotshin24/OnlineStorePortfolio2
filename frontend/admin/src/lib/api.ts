// 관리자 API 호출 한 곳 (관리자 01, 구현 IM-538 A~IM-543 A).
// 세션은 HttpOnly 쿠키 SHOP_ADMIN_SESSION(경로 /api/admin), 쓰기 요청은 쿠키 SHOP_ADMIN_CSRF 값을 머리글 X-CSRF-Token으로 (이중 제출, IM-123 A).
// 오류는 ApiError로 던진다. 세션 만료(401)는 lib/queryClient가 로그인 쪽으로 보낸다 (IM-543 A).

/** body: 서버 오류 본문 전체 (예: 가격 겹침 409의 overlaps, 관리자 09) */
export type ApiError = { status: number; code?: string; detail?: string; body?: Record<string, unknown> };

export function isApiError(e: unknown): e is ApiError {
  return typeof e === "object" && e !== null && "status" in e;
}

function csrfToken(): string | null {
  const m = document.cookie.match(/(?:^|;\s*)SHOP_ADMIN_CSRF=([^;]+)/);
  return m ? decodeURIComponent(m[1]) : null;
}

export async function adminCall<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? "GET").toUpperCase();
  const token = method === "GET" ? null : csrfToken();
  const res = await fetch(path, {
    ...init,
    credentials: "same-origin",
    headers: {
      ...(init.body && !(init.body instanceof FormData) ? { "Content-Type": "application/json" } : {}),   // 파일 올리기(FormData)는 브라우저가 경계를 붙임 (관리자 11)
      ...(token ? { "X-CSRF-Token": token } : {}),
      ...init.headers,
    },
  });
  if (!res.ok) {
    let body: { code?: string; detail?: string } & Record<string, unknown> = {};
    try {
      body = await res.json();
    } catch {
      // 본문 없는 오류
    }
    throw { status: res.status, code: body.code, detail: body.detail, body } satisfies ApiError;
  }
  return (res.status === 204 ? undefined : await res.json()) as T;
}

/** 파일 내려받기 (관리자 05 엑셀): 오류는 adminCall과 같은 ApiError, 성공이면 서버가 준 파일 이름으로 저장 */
export async function adminDownload(path: string): Promise<void> {
  const res = await fetch(path, { credentials: "same-origin" });
  if (!res.ok) {
    const body = (await res.json().catch(() => ({}))) as { code?: string; detail?: string };
    throw { status: res.status, code: body.code, detail: body.detail } satisfies ApiError;
  }
  const m = (res.headers.get("Content-Disposition") ?? "").match(/filename\*=UTF-8''([^;]+)/);
  const url = URL.createObjectURL(await res.blob());
  const a = document.createElement("a");
  a.href = url;
  a.download = m ? decodeURIComponent(m[1]) : "download.xlsx";
  a.click();
  URL.revokeObjectURL(url);
}
