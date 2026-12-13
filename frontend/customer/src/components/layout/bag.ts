"use client";

import { useSyncExternalStore } from "react";

// 1차 브라우저 장바구니 (주문 OC-366 A, 구현 IM-339 A): localStorage에 SKU ID·수량·담은 시각만 담고 (OC-369 A, 구현 IM-385 A)
// 열 때마다 상품 API로 다시 읽는다. 50줄, 줄마다 수량 1~99. 체크아웃 때 주문 생성 API가 다시 확인한다.
export type BagLine = { skuId: number; qty: number; addedAt: string };
export const BAG_MAX_LINES = 50;
export const BAG_MAX_QTY = 99;
const KEY = "monowave.bag";
const EVENT = "monowave:bag";

const clampQty = (q: number) => Math.min(Math.max(Math.trunc(q), 1), BAG_MAX_QTY);

/** 저장된 줄. 옛 형식(담은 시각 없음)·범위 밖 수량은 읽을 때 고친다 */
export function readBag(): BagLine[] {
  try {
    const v = JSON.parse(localStorage.getItem(KEY) ?? "[]");
    if (!Array.isArray(v)) return [];
    return v
      .filter((l) => Number.isInteger(l?.skuId) && Number.isFinite(l?.qty) && l.qty > 0)
      .slice(0, BAG_MAX_LINES)
      .map((l) => ({ skuId: l.skuId, qty: clampQty(l.qty), addedAt: typeof l.addedAt === "string" ? l.addedAt : new Date().toISOString() }));
  } catch {
    return [];
  }
}

function writeBag(lines: BagLine[]): void {
  localStorage.setItem(KEY, JSON.stringify(lines));
  cache = null;
  window.dispatchEvent(new Event(EVENT));
}

export type AddResult = "added" | "full";

/** 담기: 같은 SKU면 수량을 더하되 99까지, 새 줄은 50줄까지 */
export function addToBag(skuId: number, qty = 1): AddResult {
  const lines = readBag();
  const hit = lines.find((l) => l.skuId === skuId);
  if (hit) hit.qty = clampQty(hit.qty + qty);
  else if (lines.length >= BAG_MAX_LINES) return "full";
  else lines.push({ skuId, qty: clampQty(qty), addedAt: new Date().toISOString() });
  writeBag(lines);
  return "added";
}

export function setBagQty(skuId: number, qty: number): void {
  writeBag(readBag().map((l) => (l.skuId === skuId ? { ...l, qty: clampQty(qty) } : l)));
}

/** 사이즈 바꾸기 (장바구니 쪽, 구현 IM-450 A): 줄의 SKU를 같은 컬러의 다른 SKU로. 그 SKU 줄이 이미 있으면 그 줄에 수량을 합친다(99까지) (주문 OC-48 A의 합침) */
export function replaceBagSku(fromSkuId: number, toSkuId: number): void {
  if (fromSkuId === toSkuId) return;
  const lines = readBag();
  const from = lines.find((l) => l.skuId === fromSkuId);
  if (!from) return;
  const to = lines.find((l) => l.skuId === toSkuId);
  if (to) {
    to.qty = clampQty(to.qty + from.qty);
    writeBag(lines.filter((l) => l !== from));
  } else {
    writeBag(lines.map((l) => (l === from ? { ...l, skuId: toSkuId } : l)));
  }
}

export function removeFromBag(skuId: number): void {
  writeBag(readBag().filter((l) => l.skuId !== skuId));
}

/** 로그아웃하면 장바구니를 비운다 (주문 OC-368 A, 구현 IM-466 A) */
export function clearBag(): void {
  writeBag([]);
}

function subscribe(onChange: () => void) {
  const on = () => {
    cache = null;
    onChange();
  };
  window.addEventListener(EVENT, on);
  window.addEventListener("storage", on);
  return () => {
    window.removeEventListener(EVENT, on);
    window.removeEventListener("storage", on);
  };
}

// useSyncExternalStore는 같은 값이면 같은 객체를 돌려줘야 해서, 바뀔 때까지 읽은 줄을 둔다
let cache: BagLine[] | null = null;
const EMPTY: BagLine[] = [];
const snapshot = () => (cache ??= readBag());

/** 담긴 줄. 서버 렌더에서는 빈 목록 */
export function useBagLines(): BagLine[] {
  return useSyncExternalStore(subscribe, snapshot, () => EMPTY);
}

/** 담긴 수량 합계 */
export function useBagCount(): number {
  return useBagLines().reduce((sum, l) => sum + l.qty, 0);
}
