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

/** 권한 없음과 사용할 수 없음은 시작하지 않은 것이라 실패가 아니다 (AI-226 B) */
export const isSkipped = (c: Child) => c.status === "NOT_PERMITTED" || c.status === "NOT_AVAILABLE";
export const isEnded = (c: Child) => !["ACCEPTED", "RUNNING"].includes(c.status);

/** 종합 카드의 값 셋. 서버의 규칙이 정해진 모양으로 쓴 근거 문장에서만 읽고, 읽지 못하면 없는 것으로 둔다 */
export type Metrics = { styleNo: string; pairs: string[]; discount?: string; rank?: { rank: string; qty: string; period: string | null }; stock?: { qty: string; what: string } };
/** 판매 순위를 센 기간. 어제나 오늘까지면 "최근 N일", 아니면 날짜 그대로. 기간이 다른 조회가 섞였거나 읽지 못하면 null */
function salesPeriod(basis: Basis[]): string | null {
  const l = basis.filter((b) => b.what === "상품 통계"), one = new Set(l.map((b) => b.period)).size === 1 ? l[0] : null;
  const m = /^(\d{4}-\d{2}-\d{2}) ~ (\d{4}-\d{2}-\d{2})$/.exec(one?.period ?? "");
  if (!one || !m) return null;
  const day = (s: string) => Date.parse(`${s.slice(0, 10)}T00:00:00Z`) / 86_400_000;
  return one.readAt && day(one.readAt) - day(m[2]) <= 1 ? `최근 ${day(m[2]) - day(m[1]) + 1}일` : `${m[1]} ~ ${m[2]}`;
}

export function metricsOf(l: Conflict[], basis: Basis[]): Metrics[] {
  const period = salesPeriod(basis);
  const by = new Map<string, Metrics>();
  for (const c of l) {
    const m = by.get(c.styleNo) ?? { styleNo: c.styleNo, pairs: [] };
    by.set(c.styleNo, m);
    m.pairs.push(c.pair);
    for (const { fact } of c.sides) {
      const d = /최대 할인율 ([\d.]+)%/.exec(fact), r = /^판매 순위 (\d+)위, ([\d,]+)장/.exec(fact);
      if (d) m.discount = d[1].replace(/\.0+$/, "");
      if (r) m.rank = { rank: r[1], qty: r[2], period };
      if (fact.startsWith("재고 ")) {
        // 여러 사이즈면 가장 적은 것을 보이고 몇 개인지 적는다
        const all = [...fact.slice(3).matchAll(/(?:^|, )(.+?) (\d+)장/g)].map((x) => ({ what: x[1], qty: Number(x[2]) })).sort((a, b) => a.qty - b.qty);
        const more = Number(/외 (\d+)개$/.exec(fact)?.[1] ?? 0) + all.length - 1;
        if (all.length) m.stock = { qty: String(all[0].qty), what: more > 0 ? `${all[0].what} 외 ${more}개` : all[0].what };
      }
    }
  }
  return [...by.values()].sort((a, b) => b.pairs.length - a.pairs.length);
}

/**
 * 에이전트 하나가 끝난 순간의 수: 그 답의 표에 질문한 품번의 줄이 있고 그 칸이 있을 때만. 없으면 null이고 모두 끝난 뒤에 채운다.
 * 재고는 읽지 않는다: 표는 창고마다 한 줄이고 일부만 고른 것일 수 있어, 한 줄을 재고 전체로 보이면 틀린 수가 된다.
 */
export function earlyNumber(c: Child, question: string | undefined): { n: string; unit: string } | null {
  const no = /[A-Z]{2}\d{2}[A-Z]{4}\d{3}/.exec(question ?? "")?.[0], want = c.agentCd === "PRICE_REVIEW" ? "최대 할인율" : c.agentCd === "SALES_ANALYST" ? "순위" : null;
  if (!no || !want || !Array.isArray(c.answer.tables)) return null;
  for (const t of c.answer.tables) {
    const at = t.columns.indexOf(want), key = t.columns.indexOf("품번"), row = at < 0 || key < 0 ? undefined : t.rows.find((r) => String(r[key]) === no);
    if (row && /^\d+(\.\d+)?$/.test(String(row[at]))) return { n: String(row[at]).replace(/\.0+$/, ""), unit: want === "순위" ? "위" : "%" };
  }
  return null;
}
