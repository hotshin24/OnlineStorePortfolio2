"use client";

import { useSyncExternalStore } from "react";

// 장바구니는 브라우저 localStorage에 담고 체크아웃 때 주문 생성 API로 보낸다 (구현 IM-339 A, 서버 장바구니는 2차)
export type BagLine = { skuId: number; qty: number };
const KEY = "monowave.bag";
const EVENT = "monowave:bag";

export function readBag(): BagLine[] {
  try {
    const v = JSON.parse(localStorage.getItem(KEY) ?? "[]");
    return Array.isArray(v) ? v.filter((l) => Number.isInteger(l?.skuId) && Number.isInteger(l?.qty) && l.qty > 0) : [];
  } catch {
    return [];
  }
}

export function writeBag(lines: BagLine[]): void {
  localStorage.setItem(KEY, JSON.stringify(lines));
  window.dispatchEvent(new Event(EVENT));
}

/** 장바구니에 담기: 같은 SKU면 수량을 더한다. 수량 한도·재고는 체크아웃 때 서버가 다시 확인한다 (주문 생성 OC-327 A) */
export function addToBag(skuId: number, qty = 1): void {
  const lines = readBag();
  const hit = lines.find((l) => l.skuId === skuId);
  if (hit) hit.qty += qty;
  else lines.push({ skuId, qty });
  writeBag(lines);
}

function subscribe(onChange: () => void) {
  window.addEventListener(EVENT, onChange);
  window.addEventListener("storage", onChange);
  return () => {
    window.removeEventListener(EVENT, onChange);
    window.removeEventListener("storage", onChange);
  };
}

/** 담긴 수량 합계. 서버 렌더에서는 0 */
export function useBagCount(): number {
  return useSyncExternalStore(
    subscribe,
    () => readBag().reduce((sum, l) => sum + l.qty, 0),
    () => 0,
  );
}
