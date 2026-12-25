"use client";

import { useSyncExternalStore } from "react";

// 음성 쇼핑(#9)의 화면 상태: 막대가 열렸는지, 도우미가 가리킨 상품. 쪽을 옮겨도 남고 새로고침하면 사라진다
export type AiFocus = { seq: number; styleNo?: string; colorCd?: string; skuId?: number };
/** 상품 쪽에서 지금 골라져 있는 사이즈. 고객이 누른 것과 도우미가 고른 것을 가리지 않는다 */
export type Chosen = { styleNo: string; skuId: number };
type State = { dock: null | "voice" | "type"; focus: AiFocus | null; chosen: Chosen | null };

const EMPTY: State = { dock: null, focus: null, chosen: null };
let state = EMPTY, seq = 0;
const listeners = new Set<() => void>();
function set(next: Partial<State>) {
  state = { ...state, ...next };
  listeners.forEach((l) => l());
}
const subscribe = (l: () => void) => (listeners.add(l), () => void listeners.delete(l));

export const openDock = (dock: "voice" | "type") => set({ dock });
export const closeDock = () => state !== EMPTY && set({ dock: null, focus: null });
export const setChosen = (chosen: Chosen | null) => (chosen || state.chosen) && set({ chosen });
export const readChosen = () => state.chosen;
/** 도우미가 가리킨 것을 강조한다. 고객이 직접 고르면 null로 지운다 */
export const setAiFocus = (f: Omit<AiFocus, "seq"> | null) => (f || state.focus) && set({ focus: f ? { ...f, seq: ++seq } : null });
export const useDock = () => useSyncExternalStore(subscribe, () => state.dock, () => null);
export const useAiFocus = () => useSyncExternalStore(subscribe, () => state.focus, () => null);

// 음성으로 체크아웃에 왔는지. 새로고침해도 확인 창이 나오게 탭에 적는다 (개인정보 없음, 로그아웃하면 ai.로 시작하는 칸과 함께 지워짐)
const KEY = "ai.voiceCheckout";
export function markVoiceCheckout(on: boolean) {
  try {
    if (on) sessionStorage.setItem(KEY, "1");
    else sessionStorage.removeItem(KEY);
  } catch {
    // 저장소가 막혀 있으면 확인 창 없이 기존 체크아웃과 같다
  }
}
export function cameByVoice(): boolean {
  try {
    return sessionStorage.getItem(KEY) === "1";
  } catch {
    return false;
  }
}
