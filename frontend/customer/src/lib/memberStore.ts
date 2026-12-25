"use client";

import { useEffect, useSyncExternalStore } from "react";
import { memberOf, useSession } from "@/components/layout/session";

// 로그인한 회원의 작은 표시 값(찜한 컬러, 신청한 알림)을 한 번 읽어 화면 전체가 함께 쓴다.
// 상품 목록과 상세의 응답은 모든 고객에게 함께 저장해 두고 쓰는 것이라 회원 값을 섞지 않는다.
// 카드에서 바꾸면 상세도, 다른 탭도 바뀐다. 로그아웃하거나 다른 회원이 되면 비운다. 읽지 못해도 쇼핑은 그대로 된다.
export function memberStore<T>(name: string, load: () => Promise<T>, empty: T) {
  let who: string | null = null;
  let value = empty;
  let version = 0;
  const subs = new Set<() => void>();
  const tabs = typeof window === "undefined" || typeof BroadcastChannel === "undefined" ? null : new BroadcastChannel(`monowave.${name}`);
  const put = (v: T) => ((value = v), version++, subs.forEach((f) => f()));

  async function read() {
    const me = who, at = version;
    if (me === null) return;
    const v = await load().catch(() => null);
    if (v === null || who !== me) return;
    if (version !== at) return void read(); // 읽는 사이에 고객이 바꿨으면 그 뒤의 값을 다시 읽는다
    put(v);
  }
  if (tabs) tabs.onmessage = () => void read();

  return {
    use(): T {
      const s = useSession();
      const id = s.status === "signedIn" ? (memberOf(s.accessToken) ?? "?") : null;
      const known = s.status !== "unknown";
      useEffect(() => {
        if (!known || id === who) return;
        who = id;
        put(empty);
        void read();
      }, [known, id]);
      return useSyncExternalStore(
        (f) => (subs.add(f), () => subs.delete(f)),
        () => value,
        () => empty,
      );
    },
    get: () => value,
    set: put,
    /** 서버에 저장된 뒤 다른 탭에 알린다 */
    saved: () => tabs?.postMessage(0),
  };
}
