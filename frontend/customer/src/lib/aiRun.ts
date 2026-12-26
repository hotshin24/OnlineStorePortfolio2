// AI 실행 공용 로직 (두 앱이 같이 씀). 단일 출처는 frontend/shared/aiRun.ts이고 scripts/sync-tokens.mjs가 두 앱 src/lib로 복사한다. 복사본은 고치지 않는다.
// 계약 [초안]: docs/AI설계_3번인계_실행엔진_2026-12-24.md 7장. 접수(202) → 실행 번호로 상태 조회 → 끝 상태에서 멈춤 (AI-77 B, 구현 IM-1002 A).
// 진행 문구는 서버가 준 단계만 보인다. 시간으로 만든 진행률은 두지 않는다.
import { useCallback, useEffect, useRef, useState } from "react";

export type AiStatus = "ACCEPTED" | "RUNNING" | "SUCCEEDED" | "PARTIALLY_SUCCEEDED" | "FAILED" | "CANCELED";
export type AiContext = { screenCd: string; targetNo?: string };
export type AiLink = { label: string; path: string };
export type AiSource = { label: string; path?: string; readAt?: string };
export type AiTable = { title?: string; columns: string[]; rows: string[][]; rowPaths?: (string | undefined)[] };
export type AiDraft = { field: string; label: string; value: string; toCheck?: string[] | null };
/** 답 블록. text 말고는 모두 선택이고, 표·초안·상품 칸의 자세한 모양은 3번과 확정 전 [초안] */
/** 서버가 도구 호출과 조회한 기록에서 만든 실행 상태 (STB-156). AI의 글이 아니다 */
export type AiExecution = { state: string; text: string; missed: string[]; records: { state: string; what: string; status: string; path?: string }[] };
export type AiAnswer<P = unknown> = {
  text: string; tables: AiTable[]; links: AiLink[]; checkPoints: string[]; drafts: AiDraft[]; products: P[]; sources: AiSource[]; fake: boolean; execution?: AiExecution;
};
export type AiRun = {
  runNo: string; conversationNo?: string; status: AiStatus;
  /** 주인에게만 돌려주는 질문 글: 새로고침 뒤 화면이 이것으로 다시 그린다 */
  question?: string;
  progress?: { step?: string; toolCallCnt?: number } | null;
  answer?: unknown; missingParts?: string[] | null;
  failure?: { code?: string; message?: string } | null;
  startedAt?: string; finishedAt?: string;
  /** 운영 회의실만: 하위 도우미의 상태와 답. 도는 중에도 온다. aiExtras.ts의 readChildren으로 읽는다 */
  children?: unknown;
};
/** 앞 답에 이어 묻기: 서버가 준 대화 상태와, 답의 선택 단추. 단추로 물을 때는 질문 글을 보내지 않는다(글은 서버가 저장해 둔 단추에서 읽음) */
export type AiFollow = { stateToken?: string; choice?: { runNo: string; optionNo: number }; /** 화면에서 고른 상품: 이 대화에 보인 것만 (음성 쇼핑) */ selected?: { runNo: string; skuId: number };
  /** 고객이 이번에 보내기로 한 사진. 늘 새 대화를 열고, 접수되면 메모리에서 지운다. 저장소에 넣지 않는다 (AI-252 A) */ photo?: { image: string; imageSendConfirmed: true } };
export type AiStart = { agentCd: string; conversationNo?: string; question?: string; context?: AiContext } & AiFollow;
export type AiApi = {
  start: (body: AiStart, key: string) => Promise<AiRun>;
  get: (runNo: string) => Promise<AiRun>;
  cancel: (runNo: string) => Promise<unknown>;
};
export type AiError = { status?: number; code?: string; detail?: string };
export type AiTurn = { key: string; question: string; context?: AiContext; follow?: AiFollow; runNo?: string; run?: AiRun; error?: AiError; stalled?: boolean; canceling?: boolean;
  /** 사진을 보낸 질문. 다시 보내려면 고객이 사진과 동의를 새로 골라야 한다 */ photo?: boolean;
  /** 앞 대화가 끝나(30분) 이 질문부터 새 대화로 물었음: 앞 질문의 내용은 이어지지 않는다 */
  fresh?: boolean };

const TERMINAL: readonly string[] = ["SUCCEEDED", "PARTIALLY_SUCCEEDED", "FAILED", "CANCELED"];
const STATUSES: readonly string[] = ["ACCEPTED", "RUNNING", ...TERMINAL];
const PREFIX = "ai.";
const MAX_TURNS = 10;
const FIRST_POLL_MS = 1000;
const MAX_POLL_MS = 1500;   // 끝난 답이 늦게 보이지 않게. 상태를 묻는 것은 하루 한도에 세지 않는다
/** 실행이 시작된 뒤(차례를 기다린 시간은 빼고) 서버 한도 120초(AI-85 B)를 넘겨도 끝나지 않으면 조회를 멈추고 사람이 이어 확인한다 */
export const GIVE_UP_MS = 150_000;

/** 끝났거나 만료된 사진 질문은 다시 보내지 않는다 */
export const photoSpent = (t: AiTurn) => !!t.photo && (isDone(t.run) || t.error?.status === 409);

export const isDone = (r?: AiRun) => !!r && TERMINAL.includes(r.status);

const str = (v: unknown) => (typeof v === "string" && v.trim() ? v : undefined);
const list = (v: unknown): Record<string, unknown>[] => (Array.isArray(v) ? v.filter((x) => typeof x === "object" && x !== null) : []);
/** 사이트 안 경로만 링크로 만든다 (다른 사이트·스크립트 주소는 글자로도 링크로도 쓰지 않음) */
export const safePath = (v: unknown) => (typeof v === "string" && /^\/(?![/\\])[^\s\\]*$/.test(v) ? v : undefined);

/** 답 표의 한 칸을 읽기 쉽게. 서버가 준 값에서 모양만 바꾼다: 시각은 분까지("2026-12-24 18:11"), 참·거짓은 그 화면의 말로. 시간대가 붙은 시각과 다른 글자는 그대로 */
export function cellText(v: string, yes: string, no: string): string {
  if (v === "true") return yes;
  if (v === "false") return no;
  const t = /^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})(?::\d{2}(?:\.\d+)?)?$/.exec(v);
  return t ? `${t[1]} ${t[2]}` : v;
}

// 서버는 숫자도 글자로 준다. 금액·수량으로 읽히는 제목의 칸만 천 단위 쉼표를 넣고, 번호·날짜·모르는 칸은 그대로 둔다
const COUNTED = /금액|매출|가격|할인|취소|환불|결제|수량|건수|비용|합계|재고|price|amount|total|discount|quantity/i;
const NOT_COUNTED = /번호|코드|일자|시각|율|ID/i;
const numberText = (v: string, column: string) => (/^-?\d{4,15}$/.test(v) && COUNTED.test(column) && !NOT_COUNTED.test(column) ? Number(v).toLocaleString("en-US") : v);
/** 중간에서 꺾이면 읽기 어려운 짧은 칸: 숫자, 날짜, 주문번호, 코드 */
export const keepTogether = (v: string) => v.length <= 24 && (!/\s/.test(v) || /^[\d\-:. ]+$/.test(v));

function readExecution(raw: unknown): AiExecution | undefined {
  if (typeof raw !== "object" || raw === null) return undefined;
  const e = raw as Record<string, unknown>;
  if (!str(e.state) || !str(e.text)) return undefined;
  return {
    state: str(e.state)!, text: str(e.text)!, missed: Array.isArray(e.missed) ? e.missed.filter((x): x is string => !!str(x)) : [],
    records: list(e.records).flatMap((r) => (str(r.state) && str(r.what) && str(r.status) ? [{ state: str(r.state)!, what: str(r.what)!, status: str(r.status)!, path: safePath(r.path) }] : [])),
  };
}

/** 답을 화면이 아는 모양으로만 읽는다. 읽을 것이 하나도 없으면 null (잘못된 결과) */
export function readAnswer<P = unknown>(raw: unknown): AiAnswer<P> | null {
  if (typeof raw !== "object" || raw === null) return null;
  const a = raw as Record<string, unknown>;
  // 표가 하나라도 깨졌으면 답 전체를 형식 오류로 본다: 줄을 조용히 빼면 숫자가 적게 보이고 "결과가 없습니다"로 읽힌다
  const cell = (c: unknown) => c === null || c === undefined || ["string", "number", "boolean"].includes(typeof c);
  const tables: AiTable[] = [];
  for (const t of list(a.tables)) {
    if (!Array.isArray(t.columns) || !t.columns.every((c) => str(c)) || !Array.isArray(t.rows)) return null;
    const n = t.columns.length;
    if (!t.rows.every((r) => Array.isArray(r) && r.length === n && r.every(cell))) return null;
    tables.push({ title: str(t.title), columns: t.columns.map(String), rows: (t.rows as unknown[][]).map((r) => r.map((c, i) => (c === null || c === undefined ? "-" : numberText(String(c), String((t.columns as unknown[])[i]))))),
      rowPaths: Array.isArray(t.rowPaths) && t.rowPaths.length === t.rows.length ? t.rowPaths.map(safePath) : undefined });
  }
  const out: AiAnswer<P> = {
    text: str(a.text) ?? "",
    tables,
    links: list(a.links).flatMap((l) => (str(l.label) && safePath(l.path) ? [{ label: str(l.label)!, path: safePath(l.path)! }] : [])),
    checkPoints: Array.isArray(a.checkPoints) ? a.checkPoints.filter((c): c is string => !!str(c)) : [],
    drafts: list(a.drafts).flatMap((d) => (str(d.field) && str(d.value) ? [{ field: str(d.field)!, label: str(d.label) ?? str(d.field)!, value: str(d.value)!, toCheck: Array.isArray(d.toCheck) ? d.toCheck.filter((x): x is string => !!str(x)) : null }] : [])),
    products: list(a.products).filter((p) => str(p.styleNo)) as P[],
    sources: list(a.sources).flatMap((s) => (str(s.label) ? [{ label: str(s.label)!, path: safePath(s.path), readAt: str(s.readAt) }] : [])),
    fake: a.fake === true,
    execution: readExecution(a.execution),
  };
  return out.text || out.tables.length || out.drafts.length || out.products.length || out.checkPoints.length ? out : null;
}

/** 언제나 UUID 모양: 서버가 받은 글을 그대로 저장하는 칸이라 다른 모양은 받지 않는 곳이 있다. randomUUID는 https나 localhost에서만 있다 */
function newKey(): string {
  if (typeof crypto.randomUUID === "function") return crypto.randomUUID();
  const b = crypto.getRandomValues(new Uint8Array(16));
  b[6] = (b[6] & 0x0f) | 0x40;
  b[8] = (b[8] & 0x3f) | 0x80;
  return [...b].map((x, i) => ([4, 6, 8, 10].includes(i) ? "-" : "") + x.toString(16).padStart(2, "0")).join("");
}

// 새로고침해도 이어 보도록 이 탭에 요청 키와 실행 번호만 둔다. 질문에는 키·몸무게가 들 수 있어 실행 번호를 받을 때까지만 두고,
// 그 뒤에는 조회 응답의 질문으로 그린다. 답은 저장하지 않는다 (AI-80 A)
function load(k: string): AiTurn[] {
  try {
    const v: unknown = JSON.parse(sessionStorage.getItem(PREFIX + k) ?? "[]");
    return Array.isArray(v) ? (v as AiTurn[]).filter((t) => t && typeof t.key === "string" && (t.question || t.runNo)).map((t) => ({ ...t, question: t.question ?? "" })) : [];
  } catch {
    return [];
  }
}

/** 로그아웃할 때 부른다: 같은 탭을 쓰는 다음 사람에게 질문이 보이지 않게 */
export function clearAiStorage(): void {
  try {
    Object.keys(sessionStorage).filter((k) => k.startsWith(PREFIX)).forEach((k) => sessionStorage.removeItem(k));
  } catch {
    // 저장소를 못 쓰는 브라우저
  }
}

const asError = (e: unknown): AiError => (typeof e === "object" && e !== null && "status" in e ? (e as AiError) : {});

export type AiConversationState = {
  turns: AiTurn[];
  busy: boolean;
  /** 보낸 질문의 키. 보내지 못했으면 undefined */
  ask: (question: string, context?: AiContext, follow?: AiFollow) => string | undefined;
  /** 전송 실패·연결 끊김은 같은 요청 키로 이어 가고, 끝난 실행과 409는 새 키로 다시 묻는다 */
  retry: (turn: AiTurn) => string | undefined;
  cancel: () => void;
  reset: () => void;
};

export function useAiConversation(api: AiApi, agentCd: string, storageKey: string): AiConversationState {
  // 첫 렌더에서는 저장소를 읽지 않아 서버와 브라우저의 그림을 맞춘다.
  const [turns, setTurns] = useState<AiTurn[]>([]);
  const [restoredKey, setRestoredKey] = useState<string | null>(null);
  const restored = restoredKey === storageKey;
  useEffect(() => {
    setTurns(load(storageKey));
    setRestoredKey(storageKey);
  }, [storageKey]);
  const [pollSeq, setPollSeq] = useState(0);
  const sending = useRef(false);
  const last = turns[turns.length - 1];
  const waiting = !!last && !last.error && !last.stalled && !isDone(last.run);
  const pollNo = waiting ? last.runNo : undefined;
  const pollKey = last?.key;

  const patch = useCallback((key: string, p: Partial<AiTurn>) => setTurns((ts) => ts.map((t) => (t.key === key ? { ...t, ...p, question: t.question || p.run?.question || "", follow: p.runNo && t.photo ? undefined : t.follow } : t))), []);

  useEffect(() => {
    if (!restored) return;
    try {
      // 서버가 받지 않은 글(치수, 이름 등)은 두지 않는다. 두면 다시 열 때 저절로 또 보낸다
      const slim = turns.filter((t) => t.runNo || (!t.photo && t.error?.status !== 400)).slice(-MAX_TURNS).map(({ key, question, context, follow, runNo, photo }) => ({ key, photo, context, runNo, question: runNo ? undefined : question,
        follow: !runNo && follow?.choice ? { choice: follow.choice } : undefined }));   // 상태 토큰은 메모리에만 둔다
      if (slim.length) sessionStorage.setItem(PREFIX + storageKey, JSON.stringify(slim));
      else sessionStorage.removeItem(PREFIX + storageKey);
    } catch {
      // 저장소가 막혀 있으면 새로고침 뒤에만 이어 보지 못한다
    }
  }, [turns, storageKey, restored]);

  const send = useCallback(
    async (turn: AiTurn, conversationNo?: string) => {
      sending.current = true;
      try {
        const ask = (no?: string) => api.start({ agentCd, conversationNo: no, question: turn.follow?.choice ? undefined : turn.question, context: turn.context, ...(no ? turn.follow : turn.follow?.photo) }, turn.key);
        let run: AiRun;
        try {
          run = await ask(conversationNo);
        } catch (e) {
          if (!conversationNo || turn.follow?.choice || asError(e).status !== 404) throw e;   // 이어 물을 수 없는 대화는 404. 접수된 것이 없으므로 같은 키로 새 대화를 연다
          run = await ask();
          patch(turn.key, { fresh: true });
        }
        if (!run?.runNo || !STATUSES.includes(run.status)) throw { status: 502 };
        patch(turn.key, { run, runNo: run.runNo, error: undefined });
      } catch (e) {
        patch(turn.key, { error: asError(e) });
      } finally {
        sending.current = false;
      }
    },
    [api, agentCd, patch],
  );

  // 처음 열 때: 앞 답을 다시 읽고, 접수 응답을 못 받은 마지막 질문은 같은 키로 이어 보낸다 (서버가 같은 실행을 돌려줌)
  const mounted = useRef<string | null>(null);
  useEffect(() => {
    if (!restored || mounted.current === storageKey) return;
    mounted.current = storageKey;
    turns.forEach((t, i) => {
      if (t.runNo) {
        if (i < turns.length - 1) api.get(t.runNo).then((run) => patch(t.key, { run }), (e) => patch(t.key, { error: asError(e) }));
      } else if (i === turns.length - 1) void send(t);
    });
  });

  // 끝날 때까지 조회: 1초에서 시작해 1.5초까지 늘림. 잠깐 끊긴 연결은 5번까지 참는다
  useEffect(() => {
    if (!pollNo || !pollKey) return;
    let alive = true;
    let timer: ReturnType<typeof setTimeout>;
    let delay = FIRST_POLL_MS;
    let fails = 0;
    let began = 0;   // 실행이 시작된 것을 처음 본 때
    const tick = async () => {
      if (document.hidden) return document.addEventListener("visibilitychange", tick, { once: true });   // 가려진 탭은 쉬었다가 돌아오면 바로
      try {
        const run = await api.get(pollNo);
        if (!alive) return;
        if (!STATUSES.includes(run?.status)) throw { status: 502 };
        fails = 0;
        patch(pollKey, { run });
        if (isDone(run)) return;
        if (run.status === "RUNNING") began ||= Date.now();
      } catch (e) {
        if (!alive) return;
        const err = asError(e);
        const final = !!err.status && err.status < 500 && err.status !== 429;
        if (final || ++fails >= 5) return patch(pollKey, { error: err });
      }
      if (began && Date.now() - began > GIVE_UP_MS) return patch(pollKey, { stalled: true });
      timer = setTimeout(tick, delay);
      delay = Math.min(delay * 1.5, MAX_POLL_MS);
    };
    timer = setTimeout(tick, FIRST_POLL_MS);
    return () => {
      alive = false;
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", tick);
    };
  }, [api, pollNo, pollKey, pollSeq, patch]);

  const conversationNo = [...turns].reverse().find((t) => t.run?.conversationNo)?.run?.conversationNo;

  const add = (question: string, context?: AiContext, follow?: AiFollow) => {
    const photo = !!follow?.photo;
    const turn: AiTurn = { key: newKey(), question, context, follow, ...(photo ? { photo } : undefined) };
    setTurns((ts) => (photo ? [turn] : [...ts, turn].slice(-MAX_TURNS)));
    void send(turn, photo ? undefined : conversationNo);
    return turn.key;
  };

  return {
    turns,
    busy: !restored || waiting,
    ask: (question, context, follow) => {
      const q = question.trim();
      return restored && q && !waiting && !sending.current ? add(q, context, follow) : undefined;
    },
    retry: (t) => {
      if (sending.current || photoSpent(t) || (waiting && t.key !== last?.key)) return undefined;
      if (t.stalled || (t.runNo && t.error && !isDone(t.run))) {
        patch(t.key, { stalled: false, error: undefined });
        setPollSeq((n) => n + 1);
      } else if (isDone(t.run) || t.error?.status === 409) return add(t.question, t.context, t.error?.code === "AI_STATE_CHANGED" ? undefined : t.follow);   // 상태가 바뀌었으면 옛 상태를 떼고 서버가 아는 마지막 답에 이어 묻는다
      else {
        patch(t.key, { error: undefined });
        void send(t, conversationNo);
      }
      return t.key;
    },
    cancel: () => {
      if (!last?.runNo || last.canceling) return;
      patch(last.key, { canceling: true });
      api.cancel(last.runNo).catch(() => patch(last.key, { canceling: false }));   // 취소 결과는 상태 조회가 알려 준다
    },
    reset: () => setTurns([]),
  };
}
