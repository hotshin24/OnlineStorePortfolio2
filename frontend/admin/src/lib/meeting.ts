import { readChildren } from "./aiExtras";
import type { AiRun } from "./aiRun";

// 운영 회의실 (켜기-회의 A, AI-226 B, 회의실-화면 A). 갈린 판단과 기준은 서버가 조회한 값으로 만든 것이라 화면은 옮겨 보이기만 한다
export type Conflict = { styleNo: string; pair: string; sides: { agent: string; fact: string }[] };
export type Basis = { agent: string; what: string; period: string | null; scope: string | null; readAt: string | null; whole: boolean };
export type Meeting = { conflicts: Conflict[]; notCompared: string[]; basis: Basis[]; order: string[] };

type Obj = Record<string, unknown>;
const obj = (v: unknown): v is Obj => typeof v === "object" && v !== null && !Array.isArray(v);
const text = (v: unknown): v is string => typeof v === "string" && v.trim() !== "";
const opt = (v: unknown) => (text(v) ? v : null);

/** 하나라도 읽지 못하면 null: 일부만 보이면 "갈린 상품이 이것뿐"으로 읽힌다 */
export function readMeeting(answer: unknown): Meeting | null {
  const m = obj(answer) ? answer.meeting : null;
  if (!obj(m) || !Array.isArray(m.conflicts) || !Array.isArray(m.notCompared) || !Array.isArray(m.basis)) return null;
  const good = m.conflicts.every((c) => obj(c) && text(c.styleNo) && text(c.pair) && Array.isArray(c.sides) && c.sides.length > 1 && c.sides.every((s) => obj(s) && text(s.agent) && text(s.fact)))
    && m.notCompared.every(text) && m.basis.every((b) => obj(b) && text(b.agent) && text(b.what));
  if (!good) return null;
  return {
    conflicts: m.conflicts as Conflict[], notCompared: m.notCompared as string[],
    basis: (m.basis as Obj[]).map((b) => ({ agent: b.agent as string, what: b.what as string, period: opt(b.period), scope: opt(b.scope), readAt: opt(b.readAt), whole: b.whole === true })),
    order: Array.isArray(m.order) ? m.order.filter(text) : [],   // 없으면 서버가 준 차례 그대로 (AI-142 전의 보고서)
  };
}

export type Child = NonNullable<ReturnType<typeof readChildren>>[number];
export const childrenOf = (r?: AiRun) => (r?.children === undefined ? [] : readChildren(r.children));

/** 성공, 실패, 건너뜀, 권한 없음을 다른 말로. 뒤의 둘은 시작하지 않은 것이라 실패가 아니다 (AI-226 B) */
export const CHILD_STATUS: Record<Child["status"], string> = {
  ACCEPTED: "대기", RUNNING: "조회 중", SUCCEEDED: "성공", PARTIALLY_SUCCEEDED: "일부 성공", FAILED: "실패", CANCELED: "취소", NOT_PERMITTED: "권한 없음", NOT_AVAILABLE: "건너뜀",
};
export const isSkipped = (c: Child) => c.status === "NOT_PERMITTED" || c.status === "NOT_AVAILABLE";
export const isEnded = (c: Child) => !["ACCEPTED", "RUNNING"].includes(c.status);

/**
 * 답을 낸 도우미가 자료를 정말 읽었는가 (HX-32). 도구를 부르지 않았거나 조회가 모두 실패해도 상태는 성공으로 온다.
 * 보고서가 있으면 서버가 적은 근거(basis)로, 없으면(도는 중, 실패, 취소) 답에 서버가 적은 조회 시각으로 본다. 도는 중에 둘 다 없으면 아직 모르는 것이다.
 */
export function readOf(c: Child, m: Meeting | null, done: boolean): "yes" | "no" | "unknown" {
  if (m ? m.basis.some((b) => b.agent === c.name) : (c.answer.sources ?? []).some((s) => !!s.readAt)) return "yes";
  return m || done ? "no" : "unknown";
}
export const answered = (c: Child) => c.status === "SUCCEEDED" || c.status === "PARTIALLY_SUCCEEDED";
export const isUnread = (c: Child, m: Meeting | null, done: boolean) => answered(c) && readOf(c, m, done) === "no";
/** 서버가 준 "확인하지 못한 부분"에 빠진 도우미가 있으면 같은 말로 더한다 */
export const missingWith = (missing: string[], unread: Child[], m: Meeting | null) => [...missing, ...unread.filter((c) => !missing.some((x) => x.startsWith(c.name))).map((c) => `${c.name} (${m ? "조회한 자료 없음" : "조회를 확인하지 못함"})`)];
export const UNREAD = "확인하지 못함", READ_LATER = "조회 확인 중", UNREAD_NOTE = "조회한 자료를 확인하지 못해 답을 보이지 않습니다. 문제가 없다는 뜻이 아닙니다.";
