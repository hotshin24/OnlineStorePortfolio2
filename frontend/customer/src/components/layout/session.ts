"use client";

import { useEffect, useState, useSyncExternalStore } from "react";
import { clearAiStorage } from "@/lib/aiRun";
import { channelFromUserAgent } from "@/lib/channel";
import { keepPayingFor } from "@/lib/paying";
import { inSocialWindow } from "@/lib/socialWindow";
import { clearBag } from "./bag";

// 회원 로그인 상태 (구현 IM-382 A): 앱을 열 때 재발급 API를 한 번 불러 성공하면 로그인.
// 리프레시 토큰은 HttpOnly 쿠키(IM-25 A)라 화면이 읽지 못하고, 액세스 토큰은 메모리에만 둔다.
// identityReverificationRequired: 휴대폰 본인인증을 다시 해야 하는 회원 (C-15, 구현 IM-379 B·IM-465 A)
export type Session = {
  status: "unknown" | "signedIn" | "signedOut";
  accessToken?: string;
  identityReverificationRequired?: boolean;
  /** 로그인한 회원의 번호. 화면이 앞 사람의 내용을 다음 사람에게 보이지 않으려고 쓴다. 저절로 풀린 뒤에도 남는다 */
  owner?: string;
  /** 로그인이 저절로 풀림(기한 등). 직접 로그아웃한 것은 아님 (STB-97) */
  expired?: boolean;
};

const UNKNOWN: Session = { status: "unknown" };
let state: Session = UNKNOWN;
let started = false;
const listeners = new Set<() => void>();

// 회원이 바뀌는 것을 아는 한 곳 (STB-118). epoch가 커지면 MemberBoundary가 화면을 새로 그린다.
// 같은 회원의 로그인이 저절로 풀렸다 다시 로그인한 것은 바뀐 것이 아니다 (STB-97).
let epoch = 0;
let member: string | undefined;

function set(next: Session) {
  const was = member;
  if (next.status === "signedIn") {
    member = next.owner;
    keepPayingFor(next.owner);
  } else if (next.status === "signedOut" && !next.expired) member = undefined;
  if (was !== undefined && member !== was) {
    epoch += 1;
    clearAiStorage();
    clearPlaced();
  }
  state = next;
  listeners.forEach((l) => l());
}

/** 결제를 마친 주문의 SKU (lib/order.ts의 monowave.placed.*) */
function clearPlaced(): void {
  try {
    Object.keys(sessionStorage).filter((k) => k.startsWith("monowave.placed.")).forEach((k) => sessionStorage.removeItem(k));
  } catch {
    // 저장소를 못 쓰는 브라우저
  }
}

// 다른 탭에서 로그인·로그아웃한 것을 아는 표시: 그때마다 바뀌는 무작위 값. 회원 정보는 들어 있지 않다
const MARK = "monowave.session";
/** 장바구니를 담은 회원의 번호 (주문 OC-368 A) */
const BAG_BY = "monowave.bag.by";
let mark: string | null = null;

const stored = (k: string): string | null => {
  try {
    return localStorage.getItem(k);
  } catch {
    return null;
  }
};
function store(k: string, v: string | null): void {
  try {
    if (v === null) localStorage.removeItem(k);
    else localStorage.setItem(k, v);
  } catch {
    // 저장소를 못 쓰는 브라우저: 다른 탭의 일은 다음 요청 때 안다
  }
}
function newMark(): void {
  mark = `${Date.now()}.${Math.random().toString(36).slice(2)}`;
  store(MARK, mark);
}

/** 지금 화면을 가리고 로그인 상태를 서버에 다시 묻는다. same: 로그인이 바뀐 흔적은 없음 */
function resync(same: boolean): void {
  set(same && member !== undefined ? { status: "unknown", expired: true, owner: member } : { status: "unknown" });
  void refresh(true);
}
function checkMark(): void {
  const now = stored(MARK);
  if (now === mark) return;
  mark = now;
  resync(false);
}
function watch(): void {
  mark = stored(MARK);
  window.addEventListener("storage", (e) => (e.key === MARK || e.key === null) && checkMark());
  document.addEventListener("visibilitychange", () => document.visibilityState === "visible" && checkMark());
  // 브라우저가 보관한 화면을 다시 보일 때는 언제나 로그인 상태를 다시 확인한다
  window.addEventListener("pageshow", (e) => {
    if (!e.persisted) return;
    const now = stored(MARK);
    const same = now === mark;
    mark = now;
    resync(same);
  });
}

async function refresh(retry: boolean): Promise<void> {
  const before = state;
  try {
    const res = await fetch("/api/members/token/refresh", {
      method: "POST",
      credentials: "same-origin",
      // 서버가 토큰을 회전한 뒤 이동·새로고침으로 응답이 끊기면 새 쿠키를 잃는다.
      // 문서가 닫혀도 이 작은 요청은 끝내도록 브라우저에 알린다.
      keepalive: true,
      headers: { "X-Sales-Channel": channelFromUserAgent(navigator.userAgent) },
    });
    if (res.ok) {
      const body = await res.json();
      if (state !== before) return;   // 기다리는 사이 로그인하거나 로그아웃했으면 그쪽이 맞다
      const owner = memberOf(body.accessToken) ?? undefined;
      if (owner && !stored(BAG_BY)) store(BAG_BY, owner);
      set({
        status: "signedIn",
        accessToken: body.accessToken,
        identityReverificationRequired: body.identityReverificationRequired,
        owner,
      });
      return;
    }
    // 다른 탭이 같은 순간 재발급하면 409 REFRESH_RETRY: 잠깐 뒤 한 번 더 (C-111 B)
    if (res.status === 409 && retry) {
      await new Promise((r) => setTimeout(r, 1500));
      return refresh(false);
    }
    // 로그인이 저절로 풀림(기한, 다른 기기에서 로그아웃): 같은 탭의 다음 사람에게 앞 사람의 질문이 이어지지 않게 지운다. 서버 오류(5xx)면 아직 모르므로 둔다
    if (res.status < 500) clearAiStorage();
    else if (before.status === "signedIn") return;
  } catch {
    // 백엔드가 꺼져 있으면 로그인하지 않은 것으로 본다. 이미 로그인한 화면은 그대로 둔다
    if (before.status === "signedIn") return;
  }
  if (state === before) set(before.status === "signedIn" || before.expired ? { status: "signedOut", expired: true, owner: before.owner } : { status: "signedOut" });
}

let renewing: Promise<void> | null = null;

/** 쪽을 막 열어 로그인했는지 아직 모르면 알 때까지(길어야 5초) 기다린다. 토큰 없이 먼저 보내 401을 받고 "쓸 수 없음"으로 남던 것(체크아웃의 결제 설정)을 막는다 */
function settled(): Promise<void> {
  if (!started || state.status !== "unknown") return Promise.resolve();
  return new Promise((done) => {
    const finish = () => { clearTimeout(timer); listeners.delete(check); done(); };
    const check = () => { if (state.status !== "unknown") finish(); };
    const timer = setTimeout(finish, 5000);
    listeners.add(check);
  });
}

/** 토큰의 회원 번호. 읽지 못하면 null */
export function memberOf(token: string | undefined): string | null {
  try {
    return JSON.parse(atob(token!.split(".")[1].replace(/-/g, "+").replace(/_/g, "/"))).sub ?? null;
  } catch {
    return null;
  }
}

/**
 * 회원 토큰으로 보내고, 토큰이 만료됐으면(15분) 새로 받아 한 번만 다시 보낸다.
 * 401 UNAUTHORIZED는 서버가 처리하기 전에 막은 것이라 다시 보내도 두 번 처리되지 않는다. 비밀번호가 틀린 401은 코드가 달라 다시 보내지 않는다.
 * 다른 탭에서 다른 회원으로 로그인했으면 그 회원의 이름으로 보내지 않는다.
 */
export async function withToken(request: (token: string | null) => Promise<Response>): Promise<Response> {
  await settled();
  const used = accessToken();
  const res = await request(used);
  if (!used || res.status !== 401) return res;
  const body = await res.clone().json().catch(() => null);
  if (body?.code !== "UNAUTHORIZED") return res;
  if (accessToken() === used) {
    renewing ??= refresh(true).finally(() => (renewing = null));   // 여러 요청이 함께 만료되어도 한 번만 받는다
    await renewing;
  }
  const next = accessToken();
  if (!next || next === used) return res;
  const who = memberOf(used);
  if (who === null || memberOf(next) !== who) {
    clearAiStorage();
    return res;
  }
  return request(next);
}

function start(): boolean {
  // 소셜 로그인의 작은 창은 로그인 상태를 묻지 않는다. 묻는 사이 닫히면 서버가 바꿔 준 새 로그인 쿠키를 받지 못해, 원래 창의 로그인이 풀린다
  if (started || inSocialWindow()) return false;
  started = true;
  watch();
  return true;
}

function subscribe(l: () => void): () => void {
  listeners.add(l);
  return () => listeners.delete(l);
}

/** 같은 회원의 새 토큰으로 바꿔 쓴다 (비밀번호 변경). 화면과 다른 탭은 그대로 둔다 */
export function renewed(accessToken: string): void {
  if (state.status === "signedIn") set({ ...state, accessToken });
}

/** 기다리는 사이 회원이 바뀌었는지 견줄 때: 바뀌었으면 앞 회원의 결과로 화면을 옮기지 않는다 */
export const memberEpoch = (): number => epoch;
export const currentMember = (): string | undefined => member;

/** 회원이 바뀔 때마다 1씩 커지는 수. MemberBoundary만 쓴다 */
export function useMemberEpoch(): number {
  return useSyncExternalStore(subscribe, () => epoch, () => 0);
}

/** 로그인 상태. 처음 쓰는 컴포넌트가 재발급을 한 번 시작한다 */
export function useSession(): Session {
  useEffect(() => {
    if (start()) void refresh(true);
  }, []);
  return useSyncExternalStore(
    subscribe,
    () => state,
    // 서버 그림과 하이드레이션은 언제나 "모름"으로 맞춘다. 헤더가 재발급을 먼저 끝내도 쪽 하이드레이션이 어긋나지 않는다
    () => UNKNOWN,
  );
}

/**
 * 로그인한 사람이 바뀔 때마다 1씩 커지는 수. 로그인하지 않고도 쓰는 쪽(주문 조회)의 key로 써서 앞 사람이 적은 것을 다음 사람에게 보이지 않는다 (STB-118).
 * 쪽을 열며 로그인 상태를 처음 아는 것과, 같은 회원이 다시 로그인한 것은 바뀐 것으로 보지 않는다.
 */
export function useMemberSeq(): number {
  const { status, owner } = useSession();
  const [k, setK] = useState<{ n: number; seen: boolean; owner?: string }>({ n: 0, seen: false });
  if (status === "signedIn" && (!k.seen || owner !== k.owner)) setK({ n: k.seen ? k.n + 1 : k.n, seen: true, owner });
  else if (status === "signedOut" && !k.seen) setK({ ...k, seen: true });
  return k.n;
}

/** 로그인·가입 뒤 (구현 IM-462 A): 받은 액세스 토큰으로 로그인 상태를 바꾼다 */
export function signedIn(
  accessToken: string,
  identityReverificationRequired: boolean,
): void {
  start();
  clearAiStorage();   // 앞에 누가 썼든 새로 로그인하면 도우미는 빈 화면에서 시작한다
  const owner = memberOf(accessToken) ?? undefined;
  const by = stored(BAG_BY);
  if (by && by !== owner) clearBag();
  store(BAG_BY, owner ?? null);
  newMark();
  set({ status: "signedIn", accessToken, identityReverificationRequired, owner });
}

/** 로그아웃 (구현 IM-466 A) */
export function signedOut(): void {
  start();
  store(BAG_BY, null);
  newMark();
  set({ status: "signedOut" });
}

/** 회원 API 머리글용 액세스 토큰 (메모리에만 있음). 로그인 전이면 null */
export function accessToken(): string | null {
  return state.status === "signedIn" ? (state.accessToken ?? null) : null;
}
