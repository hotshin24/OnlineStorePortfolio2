import { useSyncExternalStore } from "react";

// 개인정보 조회 사유 (관리자 02, 구현 IM-553 A, 백엔드 AccessReason·IM-315 A).
// 쪽 위 조회 사유 칸에서 한 번 고르면 이 탭(sessionStorage)에서 유지하고, 개인정보 조회 API마다 머리글 X-Access-Reason(·기타면 X-Access-Reason-Desc)으로 보낸다.
export type AccessReason = { code: string; desc: string; adminUserId?: number };

const KEY = "adminAccessReason";
const listeners = new Set<() => void>();
let cache: AccessReason | null | undefined;
const OWNER = "adminAccessReasonOwner";
let owner: number | undefined;
function activeOwner(): number | undefined {
  try { const v = localStorage.getItem(OWNER); return v ? Number(v) : undefined; } catch { return undefined; }
}
export function clearAccessReason(): void {
  cache = null;
  try { sessionStorage.removeItem(KEY); } catch { /* 저장소를 쓸 수 없어도 메모리는 지운다 */ }
  listeners.forEach(l => l());
}
/** 서버가 확인한 관리자 번호와 사유를 연결한다. 소유자가 없는 이전 사유도 재사용하지 않는다. */
export function bindAccessReasonOwner(id: number): void {
  owner = id;
  try {
    const stored = JSON.parse(sessionStorage.getItem(KEY) ?? "null");
    if (stored?.adminUserId !== id || activeOwner() !== id) clearAccessReason();
    localStorage.setItem(OWNER, String(id));
  } catch { clearAccessReason(); }
  cache = undefined;
  listeners.forEach(l => l());
}
export function forgetAccessReasonOwner(): void {
  owner = undefined;
  try { localStorage.removeItem(OWNER); } catch { /* 저장소 사용 불가 */ }
  clearAccessReason();
}
if (typeof window !== "undefined") window.addEventListener("storage", e => {
  if (e.key === OWNER || e.key === null) clearAccessReason();
});

function read(): AccessReason | null {
  if (owner === undefined || activeOwner() !== owner) return null;
  if (cache !== undefined) return cache;
  try {
    const v = JSON.parse(sessionStorage.getItem(KEY) ?? "null") as AccessReason | null;
    cache = v && typeof v.code === "string" && v.adminUserId === owner ? v : null;
  } catch {
    cache = null;
  }
  return cache;
}

export function setAccessReason(v: AccessReason | null) {
  if (owner === undefined || activeOwner() !== owner) { clearAccessReason(); return; }
  cache = v ? { ...v, adminUserId: owner } : null;
  if (cache) sessionStorage.setItem(KEY, JSON.stringify(cache));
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
  return !!r && owner !== undefined && activeOwner() === owner && r.adminUserId === owner && r.code !== "" && (r.code !== "OTHER" || r.desc.trim() !== "");
}

/** 개인정보 조회 API 머리글 */
export function reasonHeaders(r: AccessReason): Record<string, string> {
  if (!reasonReady(r)) return {};
  const h: Record<string, string> = { "X-Access-Reason": r.code };
  if (r.desc.trim() !== "") h["X-Access-Reason-Desc"] = encodeURIComponent(r.desc.trim());
  return h;
}
