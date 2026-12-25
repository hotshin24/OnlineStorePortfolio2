import { readChildren } from "./aiExtras";
import type { AiRun } from "./aiRun";

// 운영 회의실 (켜기-회의 A, AI-226 B, 회의실-화면 A). 갈린 판단과 기준은 서버가 조회한 값으로 만든 것이라 화면은 옮겨 보이기만 한다
export type Conflict = { styleNo: string; pair: string; sides: { agent: string; fact: string }[] };
export type Basis = { agent: string; what: string; period: string | null; scope: string | null; readAt: string | null; whole: boolean };
/** 질문한 기간. matched: 조회한 기간과 같은가 (집계한 조회가 없으면 null) */
export type Asked = { label: string; from: string; to: string; matched: boolean | null };
export type SystemCheck = { finished: boolean; jobCnt: number; doneCnt: number; violatedCnt: number; unverifiedCnt: number; readAt: string | null };
export type Meeting = { conflicts: Conflict[]; notCompared: string[]; basis: Basis[]; order: string[]; asked: Asked | null; systemCheck: SystemCheck | null };

type Obj = Record<string, unknown>;
const obj = (v: unknown): v is Obj => typeof v === "object" && v !== null && !Array.isArray(v);
const text = (v: unknown): v is string => typeof v === "string" && v.trim() !== "";
const opt = (v: unknown) => (text(v) ? v : null);
const askedOf = (v: unknown): Asked | null => (obj(v) && text(v.label) && text(v.from) && text(v.to) ? { label: v.label, from: v.from, to: v.to, matched: typeof v.matched === "boolean" ? v.matched : null } : null);
/** 수가 하나라도 빠지면 null: 0으로 보이면 위반이 없는 것으로 읽힌다 */
const checkOf = (v: unknown): SystemCheck | null => (obj(v) && typeof v.finished === "boolean" && [v.jobCnt, v.doneCnt, v.violatedCnt, v.unverifiedCnt].every((n) => typeof n === "number" && n >= 0) ? { ...(v as SystemCheck), readAt: opt(v.readAt) } : null);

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
    asked: askedOf(m.asked), systemCheck: checkOf(m.systemCheck),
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
 * 도우미가 자료를 읽은 상태 (HX-32). 카드, 막대, 보고서, 다시 연 화면이 모두 이것을 쓴다.
 * 서버가 상태를 주면(reading) 그대로다. 주지 않으면 아는 데까지만 가른다: 보고서의 근거(basis)는 성공한 조회마다 하나이고 0건이어도 있으므로,
 * 없으면 부르지 않았거나 모두 실패한 것이다(NO_BASIS). 보고서가 없으면(도는 중, 실패, 취소) 조회 시각이 있을 때만 읽은 것을 알고, 없으면 모른다(UNKNOWN).
 */
export type Read = NonNullable<Child["reading"]>["state"] | "READ" | "NO_BASIS" | "UNKNOWN";
export function readOf(c: Child, m: Meeting | null): Read | null {
  if (c.status !== "SUCCEEDED" && c.status !== "PARTIALLY_SUCCEEDED" && !(c.status === "FAILED" && c.reading)) return null;
  if (c.reading) return c.reading.state;
  if (m) return m.basis.some((b) => b.agent === c.name) ? "READ" : "NO_BASIS";
  return (c.answer.sources ?? []).some((s) => !!s.readAt) ? "READ" : "UNKNOWN";
}
/** 글과 수를 보여도 되는가: 읽은 자료가 있을 때만. 0건은 읽은 것이다 */
export const usable = (r: Read | null) => r === "COMPLETE" || r === "EMPTY" || r === "PARTIAL" || r === "READ";
export const wrote = (c: Child) => c.reading?.writing !== "FAILED";
/** 다 읽고 글까지 쓴 것 */
export const complete = (c: Child, r: Read | null) => usable(r) && r !== "PARTIAL" && wrote(c);

const READ_LABEL: Record<Read, string> = {
  NOT_READ: "조회하지 않음", FAILED: "조회 실패", EMPTY: "조회 완료 · 0건", PARTIAL: "일부만 조회함", COMPLETE: "조회 완료", READ: "조회 완료", NO_BASIS: "확인하지 못함", UNKNOWN: "조회 여부 알 수 없음",
};
/** null이면 실행 상태의 말을 쓴다. "분석 완료"는 모두 읽고 글까지 쓴 도우미에게만 한다 */
export function readLabel(c: Child, r: Read | null, done: boolean): string | null {
  if (!r || (r === "READ" && wrote(c))) return null;
  if (r === "UNKNOWN" && !done) return "조회 확인 중";
  if (r === "COMPLETE" && wrote(c)) return c.status === "SUCCEEDED" ? "분석 완료" : null;
  return READ_LABEL[r] + (usable(r) && !wrote(c) ? " · 분석 글을 만들지 못함" : "");
}
const READ_NOTE: Partial<Record<Read, string>> = {
  NOT_READ: "자료를 조회하지 않아 답을 보이지 않습니다.", FAILED: "자료를 조회하지 못해 답을 보이지 않습니다.", EMPTY: "조건에 맞는 자료가 0건입니다. 조회에 실패한 것이 아닙니다.", PARTIAL: "일부 자료를 읽지 못했습니다.",
  NO_BASIS: "자료를 조회하지 않았거나 조회에 실패해 답을 보이지 않습니다.", UNKNOWN: "조회한 기록을 확인할 수 없어 답을 보이지 않습니다. 조회에 실패했다는 뜻은 아닙니다.",
};
export function readNote(c: Child, r: Read | null, done: boolean): string | null {
  if (!r || (r === "UNKNOWN" && !done)) return null;
  const reasons = c.reading?.reasons.length ? `읽지 못한 자료: ${c.reading.reasons.join(", ")}.` : "";
  return [READ_NOTE[r], reasons, usable(r) && !wrote(c) && "자료는 조회했으나 분석 글을 만들지 못했습니다."].filter(Boolean).join(" ") || null;
}
/** 서버가 준 "확인하지 못한 부분"에 빠진 도우미가 있으면 같은 말로 더한다 */
export const missingWith = (missing: string[], l: Child[], m: Meeting | null) => [...missing, ...l.flatMap((c) => {
  const r = readOf(c, m);
  if (!r || complete(c, r) || missing.some((x) => x.startsWith(c.name))) return [];
  return [`${c.name} (${[r === "NO_BASIS" ? "조회한 자료 없음" : readLabel(c, r, true), ...(c.reading?.reasons ?? [])].join(", ")})`];
})];

/** 매일 검증의 말. 대상이 모두 끝나지 않았으면 결론을 내리지 않는다 */
export function systemCheckText(k: SystemCheck): string[] {
  return [k.finished ? `대상 검사 작업 ${k.jobCnt}개 모두 끝남` : `대상 검사 작업 ${k.jobCnt}개 중 ${k.doneCnt}개만 끝남`, `위반이 나온 검사 ${k.violatedCnt}개`, k.unverifiedCnt > 0 ? `확인하지 못한 검사 ${k.unverifiedCnt}개` : ""].filter(Boolean);
}
