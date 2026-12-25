"use client";

import { useEffect, useRef } from "react";
import { RECENT_MAX } from "@/config/recent";
import { ownedList, useViewer } from "./ownedList";

// 최근 본 상품 (C-403 A): 품번과 컬러만 이 브라우저에 둔다. 누구의 것인지와 지우는 때는 ownedList.ts
export type Seen = { styleNo: string; colorCd: string | null };
const list = ownedList<Seen>(
  "monowave.recent",
  RECENT_MAX,
  (v) => {
    const x = v as Partial<Seen> | null;
    return typeof x?.styleNo === "string" ? { styleNo: x.styleNo, colorCd: typeof x.colorCd === "string" ? x.colorCd : null } : null;
  },
  (x) => x.styleNo,
);
export const clearRecent = list.clear;
export const forgetSeen = list.forget;
export const useRecent = list.useList;

/** 상품 상세를 열 때 적는다. 같은 상품은 한 번만, 가장 최근 것이 앞 */
export function useRemember(styleNo: string, colorCd: string | null): void {
  const me = useViewer();
  const done = useRef<string | null>(null);
  useEffect(() => {
    // 한 번 열 때 한 번만: 로그아웃하면 목록을 지우는데, 아직 떠 있는 상세가 다시 적으면 안 된다
    if (me === undefined || done.current === styleNo) return;
    done.current = styleNo;
    list.add(me, { styleNo, colorCd });
    // 컬러를 바꿀 때마다 적지 않는다: 상품을 연 때의 컬러 하나
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [me, styleNo]);
}
