"use client";

import { useEffect, useMemo, useState } from "react";
import type { components } from "@/api/schema";
import { channelFromUserAgent } from "@/lib/channel";
import { useBagState, type BagLine } from "./bag";

type BagSku = components["schemas"]["BagSku"];
const EMPTY: Record<number, BagSku> = {};

/**
 * 담긴 상품의 지금 가격·품절·사이즈. 서랍, 장바구니 쪽, 주문서가 함께 쓴다.
 * 회원 장바구니는 서버의 답에 함께 오고, 브라우저 장바구니는 열 때마다, 담긴 상품이 바뀔 때마다 다시 읽는다 (OC-369 A, IM-450 A).
 */
export function useBagSkus(lines: BagLine[], active = true): { skus: Record<number, BagSku>; loaded: boolean } {
  const { member, status } = useBagState();
  const [read, setRead] = useState<Record<number, BagSku> | null>(null);
  const idKey = lines.map((l) => l.skuId).join(",");
  useEffect(() => {
    if (member || !active || !idKey) return;
    let alive = true;
    fetch(`/api/products/skus?ids=${idKey}`, { headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) } })
      .then((r) => (r.ok ? r.json() : []))
      .catch(() => [])
      .then((rows: BagSku[]) => alive && setRead(Object.fromEntries(rows.map((r) => [r.skuId!, r]))));
    return () => {
      alive = false;
    };
  }, [member, active, idKey]);
  const own = useMemo(() => (member ? Object.fromEntries(lines.filter((l) => l.sku).map((l) => [l.skuId, l.sku!])) : null), [member, lines]);
  return own ? { skus: own, loaded: status === "ready" } : { skus: read ?? EMPTY, loaded: read !== null };
}
