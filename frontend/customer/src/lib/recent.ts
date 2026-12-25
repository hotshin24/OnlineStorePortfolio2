"use client";

import { useEffect, useSyncExternalStore } from "react";
import { RECENT_MAX } from "@/config/recent";
import { memberOf, useSession, type Session } from "@/components/layout/session";

// 최근 본 상품 (C-403 A): localStorage에 품번과 컬러만. 앞 사람이 본 것이 다음 사람에게 보이지 않게 누가 본 것인지 함께 적는다.
//   로그아웃하면 지운다 (useSignOut) / 다른 회원이 로그인하면 지운다 / 로그인이 저절로 풀렸으면 감추고, 같은 회원이 돌아오면 다시 보인다
//   로그인하지 않고 본 것은 로그인한 뒤에도 이어진다 (같은 사람이 보다가 로그인한 것)
export type Seen = { styleNo: string; colorCd: string | null };
type Store = { who: string | null; items: Seen[] };
const KEY = "monowave.recent";
const EVENT = "monowave:recent";
const NONE: Seen[] = [];

function read(): Store {
  try {
    const v = JSON.parse(localStorage.getItem(KEY) ?? "null");
    const items = Array.isArray(v?.items) ? v.items.filter((x: Seen) => typeof x?.styleNo === "string").map((x: Seen) => ({ styleNo: x.styleNo, colorCd: typeof x.colorCd === "string" ? x.colorCd : null })) : [];
    return { who: typeof v?.who === "string" ? v.who : null, items: items.slice(0, RECENT_MAX) };
  } catch {
    return { who: null, items: [] };
  }
}
let cache: Store | null = null;
const snapshot = () => (cache ??= read());
function write(s: Store) {
  try {
    if (s.items.length) localStorage.setItem(KEY, JSON.stringify(s));
    else localStorage.removeItem(KEY);
  } catch {
    // 저장소가 막힌 브라우저: 최근 본 상품만 없다
  }
  cache = null;
  window.dispatchEvent(new Event(EVENT));
}
function subscribe(f: () => void) {
  const on = () => ((cache = null), f());
  window.addEventListener(EVENT, on);
  window.addEventListener("storage", on);
  return () => {
    window.removeEventListener(EVENT, on);
    window.removeEventListener("storage", on);
  };
}

/** 지금 보는 사람. 로그인 여부를 아직 모르면 undefined */
const viewer = (s: Session): string | null | undefined => (s.status === "unknown" ? undefined : s.status === "signedIn" ? (memberOf(s.accessToken) ?? "?") : null);
/** 이 사람에게 보여도 되는가 */
const mine = (who: string | null, me: string | null) => who === null || who === me;

export function clearRecent(): void {
  write({ who: null, items: [] });
}
export function forgetSeen(styleNo: string): void {
  const s = read();
  write({ ...s, items: s.items.filter((x) => x.styleNo !== styleNo) });
}

/** 상품 상세를 열 때 적는다. 같은 상품은 한 번만, 가장 최근 것이 앞 */
export function useRemember(styleNo: string, colorCd: string | null): void {
  const me = viewer(useSession());
  useEffect(() => {
    if (me === undefined) return;
    const s = read();
    const keep = mine(s.who, me) ? s.items : [];
    write({ who: me ?? null, items: [{ styleNo, colorCd }, ...keep.filter((x) => x.styleNo !== styleNo)].slice(0, RECENT_MAX) });
    // 컬러를 바꿀 때마다 적지 않는다: 상품을 연 때의 컬러 하나
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [me, styleNo]);
}

/** 보일 목록. 로그인 여부를 모르는 동안은 null (앞 사람의 것이 잠깐이라도 보이지 않게) */
export function useRecent(): Seen[] | null {
  const me = viewer(useSession());
  const s = useSyncExternalStore(subscribe, snapshot, () => null);
  const other = me !== undefined && me !== null && !!s && s.who !== null && s.who !== me;
  useEffect(() => {
    if (other) clearRecent();
  }, [other]);
  if (me === undefined || !s) return null;
  return mine(s.who, me) ? s.items : NONE;
}
