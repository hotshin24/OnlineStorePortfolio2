"use client";

import { useEffect, useRef, useState, type ReactNode } from "react";
import { Loading } from "@/components/ui/Loading";
import form from "@/components/ui/Form.module.css";
import account from "./Account.module.css";

// 내 계정의 "Load more" 목록 하나 (상품평, 쿠폰함이 함께 씀): 처음 읽기, 다시 읽기, 이어 읽기(같은 것은 한 번만), 빈 상태와 오류.
export type CursorPage<T> = { items: T[]; nextCursor: string | null; totalCount?: number | null };

/** 커서 목록: 처음 읽기, 더 읽기(겹치는 것은 뺌), 다시 읽기 */
export function useList<T>(load: (cursor: string | null) => Promise<CursorPage<T>>, id: (t: T) => string) {
  const [page, setPage] = useState<CursorPage<T> | null>(null);
  const [state, setState] = useState<"idle" | "busy" | "error" | "moreError">("idle");
  const [tries, setTries] = useState(0);
  const fn = useRef({ load, id });
  useEffect(() => {
    let on = true;
    fn.current
      .load(null)
      .then((p) => on && (setPage(p), setState("idle")))
      .catch(() => on && setState("error"));
    return () => {
      on = false;
    };
  }, [tries]);
  return {
    page,
    state,
    setPage,
    retry: () => (setState("idle"), setTries(tries + 1)),
    more: async () => {
      if (!page?.nextCursor || state === "busy") return;
      setState("busy");
      try {
        const next = await fn.current.load(page.nextCursor);
        setPage((p) => {
          const seen = new Set(p?.items.map(fn.current.id));
          return { totalCount: p?.totalCount, nextCursor: next.nextCursor, items: [...(p?.items ?? []), ...next.items.filter((t) => !seen.has(fn.current.id(t)))] };
        });
        setState("idle");
      } catch {
        setState("moreError");
      }
    },
  };
}

/** failed: 처음 읽기가 실패했을 때의 문구 */
export function CursorList<T>({ list, empty, failed, className, children }: { list: ReturnType<typeof useList<T>>; empty: string; failed: string; className?: string; children: ReactNode }) {
  if (!list.page)
    return list.state === "error" ? (
      <p className={form.alert} role="alert">
        {failed}{" "}
        <button type="button" className={form.textLink} onClick={list.retry}>
          Try again
        </button>
      </p>
    ) : (
      <Loading />
    );
  return (
    <>
      {list.page.items.length === 0 ? <p className={account.empty}>{empty}</p> : <ul className={className}>{children}</ul>}
      {list.state === "moreError" && (
        <p className={form.alert} role="alert">
          More couldn&apos;t be loaded. Please try again.
        </p>
      )}
      {list.page.nextCursor && (
        <button type="button" className={account.btnLineFull} onClick={list.more} disabled={list.state === "busy"}>
          {list.state === "busy" ? "Loading…" : "Load more"}
        </button>
      )}
    </>
  );
}
