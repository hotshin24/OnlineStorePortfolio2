"use client";

import { useEffect, useSyncExternalStore } from "react";
import { memberOf, useSession, type Session } from "@/components/layout/session";

// 이 브라우저에만 두는 개인 목록 (최근 본 상품, 최근 찾은 말). 앞 사람의 것이 다음 사람에게 보이지 않게 누구의 것인지 함께 적는다.
//   로그아웃하면 지운다 (useSignOut) / 다른 회원이 로그인하면 지운다 / 로그인이 저절로 풀렸으면 감추고, 같은 회원이 돌아오면 다시 보인다
//   로그인하지 않고 남긴 것은 로그인한 뒤에도 이어진다 (같은 사람이 보다가 로그인한 것)
type Store<T> = { who: string | null; items: T[] };

/** 지금 보는 사람. 로그인 여부를 아직 모르면 undefined */
const viewer = (s: Session): string | null | undefined => (s.status === "unknown" ? undefined : s.status === "signedIn" ? (memberOf(s.accessToken) ?? "?") : null);
export const useViewer = () => viewer(useSession());
/** 이 사람에게 보여도 되는가 */
const mine = (who: string | null, me: string | null) => who === null || who === me;

/** parse: 저장된 한 칸을 읽는다(모르는 모양이면 null). id: 같은 것인지 견주는 값 */
export function ownedList<T>(key: string, max: number, parse: (v: unknown) => T | null, id: (v: T) => string) {
  const event = `${key}:changed`;
  const none: T[] = [];
  let cache: Store<T> | null = null;
  function read(): Store<T> {
    try {
      const v = JSON.parse(localStorage.getItem(key) ?? "null");
      const items = Array.isArray(v?.items) ? ((v.items as unknown[]).map(parse).filter((x) => x !== null) as T[]) : [];
      return { who: typeof v?.who === "string" ? v.who : null, items: items.slice(0, max) };
    } catch {
      return { who: null, items: [] };
    }
  }
  const snapshot = () => (cache ??= read());
  function write(s: Store<T>) {
    try {
      if (s.items.length) localStorage.setItem(key, JSON.stringify(s));
      else localStorage.removeItem(key);
    } catch {
      // 저장소가 막힌 브라우저: 이 목록만 없다
    }
    cache = null;
    window.dispatchEvent(new Event(event));
  }
  function subscribe(f: () => void) {
    const on = () => ((cache = null), f());
    window.addEventListener(event, on);
    window.addEventListener("storage", on);
    return () => {
      window.removeEventListener(event, on);
      window.removeEventListener("storage", on);
    };
  }
  const clear = () => write({ who: null, items: [] });
  return {
    clear,
    forget(gone: string) {
      const s = read();
      write({ ...s, items: s.items.filter((x) => id(x) !== gone) });
    },
    /** 맨 앞에 적는다. 같은 것은 한 번만 */
    add(me: string | null, item: T) {
      const s = read();
      const keep = mine(s.who, me) ? s.items : [];
      write({ who: me, items: [item, ...keep.filter((x) => id(x) !== id(item))].slice(0, max) });
    },
    /** 보일 목록. 로그인 여부를 모르는 동안은 null (앞 사람의 것이 잠깐이라도 보이지 않게) */
    useList(): T[] | null {
      const me = useViewer();
      const s = useSyncExternalStore(subscribe, snapshot, () => null);
      const other = me !== undefined && me !== null && !!s && s.who !== null && s.who !== me;
      useEffect(() => {
        if (other) clear();
      }, [other]);
      if (me === undefined || !s) return null;
      return mine(s.who, me) ? s.items : none;
    },
  };
}
