import { useSyncExternalStore } from "react";

// 개인정보 조회 사유 (관리자 02, 구현 IM-553 A, 백엔드 AccessReason·IM-315 A).
// 쪽 위 조회 사유 칸에서 한 번 고르면 이 탭(sessionStorage)에서 유지하고, 개인정보 조회 API마다 머리글 X-Access-Reason(·기타면 X-Access-Reason-Desc)으로 보낸다.
export type AccessReason = { code: string; desc: string };

const KEY = "adminAccessReason";
const listeners = new Set<() => void>();
let cache: AccessReason | null | undefined;

function read(): AccessReason | null {
  if (cache !== undefined) return cache;
  try {
    const v = JSON.parse(sessionStorage.getItem(KEY) ?? "null") as AccessReason | null;
    cache = v && typeof v.code === "string" ? v : null;
  } catch {
    cache = null;
  }
  return cache;
}

export function setAccessReason(v: AccessReason | null) {
  cache = v;
  if (v) sessionStorage.setItem(KEY, JSON.stringify(v));
  else sessionStorage.removeItem(KEY);
  listeners.forEach((l) => l());
}

export function useAccessReason(): AccessReason | null {
  return useSyncExternalStore(
    (l) => {
      listeners.add(l);
      return () => listeners.delete(l);
    },
    read,
    () => null,
  );
}

/** 조회에 쓸 수 있는 사유인가 (기타면 설명 필수) */
export function reasonReady(r: AccessReason | null): r is AccessReason {
  return !!r && r.code !== "" && (r.code !== "OTHER" || r.desc.trim() !== "");
}

/** 개인정보 조회 API 머리글 */
export function reasonHeaders(r: AccessReason): Record<string, string> {
  const h: Record<string, string> = { "X-Access-Reason": r.code };
  if (r.desc.trim() !== "") h["X-Access-Reason-Desc"] = encodeURIComponent(r.desc.trim());
  return h;
}
