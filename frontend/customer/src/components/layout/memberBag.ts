"use client";

import { useEffect, useSyncExternalStore } from "react";
import type { components } from "@/api/schema";
import { MEMBER_CART } from "@/config/memberCart";
import type { ApiError } from "@/lib/auth";
import { memberCall } from "@/lib/order";
import { LOCK_RETRY, LOCK_RETRY_TEXT } from "@/lib/payment";
import { clearBag, readBag, type BagLine } from "./bag";
import { accessToken, useSession, type Session } from "./session";

// 회원의 서버 장바구니 (장바구니-화면 A, 주문 OC-389 A, 26번 MeCartController 1812685c5).
// 화면은 이 파일을 직접 쓰지 않고 bag.ts를 거친다. 담긴 것은 메모리에만 두고 저장소에 남기지 않는다.
// 언제나 주인(회원 번호)과 함께 두고, 지금 로그인한 회원과 다르면 보이지도 보내지도 않는다.

type BagSku = components["schemas"]["BagSku"];
type Item = { cartId: number; skuId: number; qty: number; changedAt: string; priceDropAmt: number | null; addedThumbnailUrl: string | null; sku: BagSku | null };
type View = { items: Item[] };
type ImportResult = { movedCnt: number; skippedSkuIds: number[]; cart: View };

type State = {
  owner: string;
  status: "loading" | "ready" | "error";
  lines: BagLine[];
  /** 서버의 답을 기다리는 상품 */
  busy: number[];
  /** 로그인한 뒤 옮긴 결과 */
  notice: string;
  error: string;
};
let state: State | null = null;
const listeners = new Set<() => void>();
const FAILED = "We couldn't update your bag. Please try again.";

function set(next: State | null): void {
  state = next;
  listeners.forEach((l) => l());
}
const patch = (p: Partial<State>) => state && set({ ...state, ...p });

/** 토큰의 회원 번호. 읽지 못하면 null (session.ts와 같은 셈). 보내기 직전의 토큰을 확인할 때 쓴다 */
function memberOf(token: string | undefined): string | null {
  try {
    return JSON.parse(atob(token!.split(".")[1].replace(/-/g, "+").replace(/_/g, "/"))).sub ?? null;
  } catch {
    return null;
  }
}
/** 지금 로그인한 회원의 번호 */
const ownerOf = (s: Session): string | null => (s.status === "signedIn" ? (s.owner ?? null) : null);
/** 화면의 주인과 보낼 토큰의 회원이 모두 이 회원인가 */
const mine = (owner: string) => state?.owner === owner && memberOf(accessToken() ?? undefined) === owner;

const toLines = (v: View): BagLine[] =>
  v.items.map((i) => ({ skuId: i.skuId, qty: i.qty, addedAt: i.changedAt, cartId: i.cartId, sku: i.sku, priceDropAmt: i.priceDropAmt, addedThumbnailUrl: i.addedThumbnailUrl }));

export function bagErrorText(e: ApiError): string {
  switch (e.code) {
    case "CART_FULL":
      return "Your bag is full. Please remove an item to add another.";
    case "CART_QTY_EXCEEDED":
      return "You can add up to 99 of the same item.";
    case "PRODUCT_NOT_ORDERABLE":
    case "PRODUCT_NOT_FOUND":
      return "This item isn't available right now.";
    case LOCK_RETRY:
      return LOCK_RETRY_TEXT;
  }
  return FAILED;
}

// 한 탭에서는 한 번에 하나씩 보낸다: 답이 뒤바뀌어 옛 장바구니가 새것을 덮는 일이 없다
let tail: Promise<unknown> = Promise.resolve();
function inTurn<T>(work: () => Promise<T>): Promise<T> {
  const next = tail.then(work, work);
  tail = next.catch(() => {});
  return next;
}

// ---------------------------------------------------------------- 옮기기

const MOVE = "monowave.bag.move";

/** 옮기기 요청의 키. 줄이 그대로면 같은 키라, 답을 잃고 다시 보내거나 두 창이 함께 보내도 서버가 한 번만 더한다 */
function moveKey(lines: string): string {
  try {
    const old = JSON.parse(localStorage.getItem(MOVE) ?? "null");
    if (old?.lines === lines && typeof old.key === "string") return old.key;
  } catch {
    // 읽지 못하면 새로 만든다
  }
  const key = crypto.randomUUID();
  localStorage.setItem(MOVE, JSON.stringify({ key, lines }));
  return key;
}
export function forgetMove(): void {
  try {
    localStorage.removeItem(MOVE);
  } catch {
    // 저장소를 못 쓰는 브라우저
  }
}

const n = (c: number) => `${c} ${c === 1 ? "item" : "items"}`;

function open(owner: string): void {
  if (state?.owner === owner) return;
  set({ owner, status: "loading", lines: [], busy: [], notice: "", error: "" });
  void load(owner);
}

let reading: string | null = null; // 읽기를 기다리는 회원. 쪽을 열 때 두 번 읽지 않는다
function load(owner: string): Promise<void> {
  if (reading === owner) return Promise.resolve();
  reading = owner;
  return inTurn(async () => {
    reading = null;
    if (!mine(owner)) return;
    let error = "";
    const local = readBag().map(({ skuId, qty }) => ({ skuId, qty }));
    if (local.length > 0) {
      const lines = JSON.stringify(local);
      const key = moveKey(lines);
      try {
        const r = await memberCall<ImportResult>("/api/members/me/cart/import", { method: "POST", body: JSON.stringify({ lines: local }) }, key);
        if (!mine(owner)) return;
        // 보낸 뒤 달라졌으면(다른 창에서 로그아웃하고 새로 담음) 지우지 않는다. 답을 받은 뒤에만 브라우저의 줄을 지운다
        if (JSON.stringify(readBag().map(({ skuId, qty }) => ({ skuId, qty }))) === lines) clearBag();
        const skipped = r.skippedSkuIds.length;
        const notice = [
          r.movedCnt > 0 && `We added ${n(r.movedCnt)} from this device to your bag.`,
          skipped > 0 && `${n(skipped)} ${skipped === 1 ? "is" : "are"} no longer available and ${skipped === 1 ? "wasn't" : "weren't"} added.`,
        ].filter(Boolean).join(" ");
        patch({ status: "ready", lines: toLines(r.cart), notice, error: "" });
        return;
      } catch (e) {
        error = bagErrorText(e as ApiError); // 브라우저의 줄은 그대로 있다. 회원의 장바구니는 보이고 다음에 다시 옮긴다
      }
    }
    if (!mine(owner)) return;
    try {
      const v = await memberCall<View>("/api/members/me/cart");
      if (mine(owner)) patch({ status: "ready", lines: toLines(v), ...(error ? { error } : {}) });
    } catch {
      // 이미 보이던 장바구니는 그대로 둔다. 처음이면 비었다고 하지 않고 오류를 보인다
      if (mine(owner) && state!.status !== "ready") patch({ status: "error" });
    }
  });
}

/** 다시 읽기: 서랍이나 장바구니 쪽을 열 때, 창으로 돌아올 때, 결제가 끝났을 때 (다른 기기에서 바꾼 것) */
export function reloadMemberBag(): void {
  if (!state) return;
  if (state.status === "error") patch({ status: "loading" });
  void load(state.owner);
}

// ---------------------------------------------------------------- 바꾸기

/** 회원 장바구니를 쓰는 중인가. 아니면 bag.ts가 브라우저에 담고, 로그인을 확인하면 옮긴다 */
export const usesMemberBag = (): boolean => MEMBER_CART && state !== null;

async function change(skuIds: number[], path: string, method: string, body?: object): Promise<string> {
  const owner = state?.owner;
  if (!owner || skuIds.some((s) => state!.busy.includes(s))) return FAILED; // 그 줄의 앞의 답을 기다리는 중
  patch({ busy: [...state!.busy, ...skuIds], notice: "", error: "" });
  let problem = "";
  try {
    await inTurn(async () => {
      if (!mine(owner)) throw new Error(FAILED);
      const v = await memberCall<View>(path, { method, ...(body ? { body: JSON.stringify(body) } : {}) });
      if (!mine(owner)) throw new Error(FAILED);
      patch({ status: "ready", lines: toLines(v) });
    });
  } catch (e) {
    problem = bagErrorText(e as ApiError);
    if ((e as ApiError).code === "CART_ITEM_NOT_FOUND") void load(owner); // 다른 기기에서 지운 줄
  }
  if (state?.owner === owner) patch({ busy: state.busy.filter((s) => !skuIds.includes(s)) });
  return problem;
}

/** 줄의 단추는 까닭을 장바구니 위에 알린다 */
async function changeLine(skuIds: number[], path: (cartIds: number[]) => string, method: string, body?: object): Promise<string> {
  const owner = state?.owner;
  const ids = (state?.lines ?? []).filter((l) => skuIds.includes(l.skuId)).map((l) => l.cartId!);
  if (ids.length === 0) return "";
  const error = await change(skuIds, path(ids), method, body);
  if (error && state?.owner === owner) patch({ error });
  return error;
}

export function readMemberBag(): BagLine[] {
  if (!state || state.status !== "ready" || !mine(state.owner)) throw new Error(FAILED);
  return state.lines;
}

const ITEMS = "/api/members/me/cart/items";
export const addMember = (skuId: number, qty: number) => change([skuId], ITEMS, "POST", { skuId, qty });
export const setMemberQty = (skuId: number, qty: number) => changeLine([skuId], ([id]) => `${ITEMS}/${id}/qty`, "PUT", { qty });
export const replaceMemberSku = (from: number, to: number) => changeLine([from], ([id]) => `${ITEMS}/${id}/sku`, "PUT", { skuId: to });
export const removeMember = (skuIds: number[]) => changeLine(skuIds, (ids) => `${ITEMS}?ids=${ids.join(",")}`, "DELETE");

// ---------------------------------------------------------------- 화면

function subscribe(l: () => void): () => void {
  listeners.add(l);
  return () => listeners.delete(l);
}

/** 레이아웃에 하나: 로그인한 회원의 장바구니를 열고, 로그아웃하거나 회원이 바뀌면 메모리에서 버린다 */
export function MemberBagSync() {
  const owner = ownerOf(useSession());
  useEffect(() => {
    if (!MEMBER_CART) return;
    if (owner) open(owner);
    else set(null);
  }, [owner]);
  useEffect(() => {
    if (!MEMBER_CART) return;
    const back = () => document.visibilityState === "visible" && reloadMemberBag();
    document.addEventListener("visibilitychange", back);
    return () => document.removeEventListener("visibilitychange", back);
  }, []);
  return null;
}

const NONE: BagLine[] = [];
export type BagState = { member: boolean; status: State["status"]; lines: BagLine[]; busy: number[]; notice: string; error: string };
const GUEST: BagState = { member: false, status: "ready", lines: NONE, busy: [], notice: "", error: "" };
const WAITING: BagState = { ...GUEST, member: true, status: "loading" };

/** 지금 로그인한 회원의 것만. 확인하기 전에는 비었다고 하지 않고 읽는 중으로 본다 */
export function useMemberBag(): BagState {
  const session = useSession();
  const s = useSyncExternalStore(subscribe, () => state, () => null);
  if (!MEMBER_CART || session.status === "signedOut") return GUEST;
  return s && s.owner === ownerOf(session) ? { ...s, member: true } : WAITING;
}
