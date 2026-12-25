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

/** 종합 카드의 값 셋. 서버의 규칙이 정해진 모양으로 쓴 근거 문장에서만 읽고, 읽지 못하면 없는 것으로 둔다 */
export type Metrics = { styleNo: string; pairs: string[]; discount?: string; rank?: { rank: string; qty: string; period: string; dates: string }; stock?: { qty: string; what: string } };
/**
 * 판매 순위를 센 기간. 서버가 넘긴 조회 조건에서만 읽는다: 7일이고 끝이 오늘이나 어제일 때만 "최근 7일", 아니면 날짜를 적는다 (HX-18).
 * 기간이 다른 조회가 섞였거나 읽지 못하면 null이고, 그때는 순위를 보이지 않는다.
 */
function salesPeriod(basis: Basis[]): { period: string; dates: string } | null {
  const l = basis.filter((b) => b.what === "상품 통계"), one = new Set(l.map((b) => b.period)).size === 1 ? l[0] : null;
  const m = /^(\d{4})-(\d{2})-(\d{2}) ~ (\d{4})-(\d{2})-(\d{2})$/.exec(one?.period ?? "");
  if (!one?.readAt || !m) return null;
  const read = one.readAt.slice(0, 10), day = (s: string) => Date.parse(`${s}T00:00:00Z`) / 86_400_000;
  const [y1, m1, d1, y2, m2, d2] = m.slice(1).map(Number), to = day(`${m[4]}-${m[5]}-${m[6]}`), from = day(`${m[1]}-${m[2]}-${m[3]}`), ago = day(read) - to;
  const year = y1 !== y2 || y2 !== Number(read.slice(0, 4)), start = `${year ? `${y1}년 ` : ""}${m1}월 ${d1}일`;
  const dates = from === to ? start : `${start}~${y1 !== y2 ? `${y2}년 ` : ""}${y1 !== y2 || m1 !== m2 ? `${m2}월 ` : ""}${d2}일`;
  return { period: to - from === 6 && (ago === 0 || ago === 1) ? "최근 7일간" : dates, dates };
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
      if (r && period) m.rank = { rank: r[1], qty: r[2], ...period };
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

const styleIn = (question: string | undefined) => /[A-Z]{2}\d{2}[A-Z]{4}\d{3}/.exec(question ?? "")?.[0];
/** 그 답의 표에 질문한 품번의 줄이 있고 그 칸이 있으면 그 값 */
function cell(c: Child, question: string | undefined, want: string): string | null {
  const no = styleIn(question);
  if (!no || !Array.isArray(c.answer.tables)) return null;
  for (const t of c.answer.tables) {
    const at = t.columns.indexOf(want), key = t.columns.indexOf("품번"), row = at < 0 || key < 0 ? undefined : t.rows.find((r) => String(r[key]) === no);
    if (row && /^\d+(\.\d+)?$/.test(String(row[at]))) return String(row[at]).replace(/\.0+$/, "");
  }
  return null;
}
/**
 * 에이전트 하나가 끝난 순간의 할인율. 없으면 null이고 모두 끝난 뒤에 채운다.
 * 재고는 읽지 않는다: 표는 창고마다 한 줄이고 일부만 고른 것일 수 있어, 한 줄을 재고 전체로 보이면 틀린 수가 된다.
 */
export const earlyDiscount = (c: Child, question: string | undefined) => (c.agentCd === "PRICE_REVIEW" ? cell(c, question, "최대 할인율") : null);
/** 순위는 조회했으나 언제의 순위인지는 이때의 답에 없다. 수는 보이지 않고 조회한 것만 알린다 (HX-18) */
export const rankRead = (c: Child, question: string | undefined) => c.agentCd === "SALES_ANALYST" && cell(c, question, "순위") !== null;

/**
 * 시스템 검증의 결과: 답의 표에 서버가 채운 "위반 확인", "미검증"의 수만 읽는다. 에이전트가 쓴 "정상입니다"는 쓰지 않는다 (STB-154).
 * 표의 줄은 에이전트가 골라 빠진 실행이 있을 수 있으므로, 위반이 있으면 있다고 하지만 없다고 해서 정상이라고 하지 않는다.
 * 실행 하나의 표(규칙마다 한 줄)에는 서버가 위반이 나온 규칙만 준다. 같은 실행이 표 둘에 나와도 한 번만 센다.
 */
export function checksRead(c: Child): { violated: number; unverified: number; failed: number } | null {
  if (c.agentCd !== "DAILY_CHECK_EXPLAINER" || !Array.isArray(c.answer.tables)) return null;
  const runs = new Map<string, { v: number; u: number; f: boolean }>();
  c.answer.tables.forEach((t, i) => {
    const at = (n: string) => t.columns.findIndex((x) => x.startsWith(n)), v = at("위반이 나온 검사"), u = at("확인하지 못한 검사"), st = at("상태"), key = at("실행 번호"), rule = at("규칙");
    if (v < 0 && u < 0 && st < 0 && rule < 0) return;
    t.rows.forEach((r, j) => {
      const n = (k: number) => (k >= 0 && /^[\d,]+\D*$/.test(String(r[k])) ? Number(String(r[k]).replace(/\D/g, "")) : 0);
      runs.set(key >= 0 && rule < 0 ? String(r[key]) : `${i}.${j}`, { v: v < 0 && rule >= 0 ? 1 : n(v), u: n(u), f: st >= 0 && ["실패", "일부 실패", "중단"].includes(String(r[st])) });
    });
  });
  const l = [...runs.values()], sum = (f: (x: { v: number; u: number; f: boolean }) => number) => l.reduce((a, x) => a + f(x), 0);
  return { violated: sum((x) => x.v), unverified: sum((x) => x.u), failed: l.filter((x) => x.f).length };
}
