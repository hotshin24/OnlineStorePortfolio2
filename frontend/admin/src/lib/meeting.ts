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
 * 보고서가 있으면 서버의 근거(basis)로 가른다: 성공한 조회마다 하나씩이고 0건이어도 있다. 없으면 부르지 않았거나 모두 실패한 것이다.
 * 보고서가 없으면(도는 중, 실패, 취소) 답에 든 조회 시각으로 읽은 것만 안다. 0건이거나 답에 쓰지 않은 조회는 시각이 없으므로 없다고 해서 읽지 않은 것이 아니다.
 */
export type Read = "yes" | "no" | "unknown";
export function readOf(c: Child, m: Meeting | null): Read {
  if (m) return m.basis.some((b) => b.agent === c.name) ? "yes" : "no";
  return (c.answer.sources ?? []).some((s) => !!s.readAt) ? "yes" : "unknown";
}
export const answered = (c: Child) => c.status === "SUCCEEDED" || c.status === "PARTIALLY_SUCCEEDED";
export const unsure = (c: Child, m: Meeting | null) => answered(c) && readOf(c, m) !== "yes";
/** 서버가 준 "확인하지 못한 부분"에 빠진 도우미가 있으면 같은 말로 더한다 */
export const missingWith = (missing: string[], l: Child[], m: Meeting | null) => [...missing, ...l.filter((c) => unsure(c, m) && !missing.some((x) => x.startsWith(c.name))).map((c) => `${c.name} (${m ? "조회한 자료 없음" : "조회 여부 알 수 없음"})`)];
/** 읽은 것이 아닐 때의 표지와 설명 */
export const NOT_READ = { no: "확인하지 못함", running: "조회 확인 중", unknown: "조회 여부 알 수 없음" };
export const NOT_READ_NOTE = { no: "자료를 조회하지 않았거나 조회에 실패해 답을 보이지 않습니다. 문제가 없다는 뜻이 아닙니다.", unknown: "조회한 기록을 확인할 수 없어 답을 보이지 않습니다. 조회에 실패했다는 뜻은 아닙니다." };
