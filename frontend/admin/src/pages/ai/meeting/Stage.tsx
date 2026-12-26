import { useQuery } from "@tanstack/react-query";
import { useEffect, useState, type CSSProperties, type ReactNode } from "react";
import { Link } from "react-router";
import { FAKE } from "../../../components/ai/AiAnswerView";
import { KpiGrid } from "../../../components/ui/KpiGrid";
import { faceOf, TEXT, type AgentFace } from "../../../config/meetingText";
import { usd } from "../../../lib/aiAdmin";
import { isApiError } from "../../../lib/api";
import { isDone, type AiRun } from "../../../lib/aiRun";
import { productOf, childrenOf, isEnded, isSkipped, metricsOf, optionOf, type Meeting, type Metrics } from "../../../lib/meeting";
import { canOps, fetchOpsRun, ms, type Reading, type RunTree } from "../../../lib/opsCenter";
import { can, useMe } from "../../../lib/session";
import form from "../../../components/ui/Form.module.css";
import page from "../../../components/ui/Page.module.css";
import { OpsLanes } from "./OpsLanes";
import type { StyleCard } from "./styleCard";
import styles from "./Stage.module.css";

// 회의실의 화면 연출 (회의실-1 A): 업무 배정 → 같은 시각 축에서 함께 도는 에이전트 → 끝난 것부터 핵심 수 → 같은 품번의 값이 하나로 → 같은 실행의 관제.
// 보이는 상태와 시간은 모두 서버가 준 것이다. 진행률(%)은 만들지 않고, 모이는 움직임은 실행이 끝난 것을 이 화면이 보았을 때만 한 번 한다.

const ICONS: Record<AgentFace["icon"], ReactNode> = {
  chief: <><path d="M12 6v5M5 16v-3h14v3M12 11v5" /><circle cx="12" cy="4" r="2" /><circle cx="5" cy="18" r="2" /><circle cx="12" cy="18" r="2" /><circle cx="19" cy="18" r="2" /></>,
  price: <><path d="M3 12V4h8l10 10-8 8z" /><circle cx="7.5" cy="8.5" r="1.3" /></>,
  sales: <path d="M4 20v-9M10 20V5M16 20v-7M22 20H2" />,
  stock: <path d="M3 8l9-5 9 5v9l-9 5-9-5zM3 8l9 5 9-5M12 13v9" />,
  check: <><path d="M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z" /><path d="M8.5 12l2.5 2.5 4.5-5" /></>,
};
export const Icon = ({ name }: { name: AgentFace["icon"] }) => <svg className={styles.icon} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.9" strokeLinejoin="round" strokeLinecap="round" aria-hidden="true">{ICONS[name]}</svg>;
export const colors = (f: AgentFace) => ({ "--c": f.color, "--ink": f.ink }) as CSSProperties;

type Lane = { agentCd: string; face: AgentFace; parts: { from: number; to: number; live: boolean; bad: boolean; text: string }[] };
export type Clock = { lanes: Lane[]; elapsed: number; ops: Reading<RunTree> | undefined; allowed: boolean };

/**
 * 실행의 시각. 관제를 볼 수 있는 사람은 관제의 기록(DB에 남은 시작과 끝)을 쓰고, 아니면 회의실의 답에 시작 시각이 없으므로 이 화면이 처음 본 때부터 잰다.
 * 다시 묻는 사이에는 도는 막대만 지난 시간만큼 이어 그린다.
 */
export function useClock(run: AiRun | undefined, runNo: string | undefined): Clock {
  const { data: me } = useMe(), allowed = canOps(me), done = isDone(run), kids = childrenOf(run) ?? [];
  const q = useQuery({
    queryKey: ["ops", "run", runNo], queryFn: () => fetchOpsRun(runNo!), enabled: allowed && !!runNo,
    refetchInterval: (s) => { const v = s.state.data?.value; if ((isApiError(s.state.error) && [401, 403, 404].includes(s.state.error.status)) || (v && [v.run, ...v.children].every((r) => r.endedAt))) return false;
      return s.state.error ? 3000 : 1000;   // 연결이 잠깐 끊겨도 다시 묻는다. 그만두면 끝난 회의의 막대가 도는 채로 멈춘다
    },
  });
  const [now, setNow] = useState(() => Date.now());
  const [seen, setSeen] = useState<{ runNo?: string; at: number; kids?: number }>({ at: 0 });
  if (runNo && seen.runNo !== runNo) setSeen({ runNo, at: now });
  else if (seen.kids === undefined && kids.some((c) => !isSkipped(c))) setSeen({ ...seen, kids: now });
  useEffect(() => {
    if (!runNo || done) return;
    const t = setInterval(() => setNow(Date.now()), 100);
    return () => clearInterval(t);
  }, [runNo, done]);

  // 회의는 끝났는데 관제에 닿지 않으면, 도는 채로 남은 옛 기록 대신 회의실의 답에 든 시각을 쓴다
  const v = done && q.error && !q.data?.value?.run.endedAt ? undefined : q.data?.value;
  if (v) {
    const at = Date.parse(v.run.startedAt ?? v.run.acceptedAt), over = !!v.run.endedAt;
    const read = Date.parse(q.data?.readAt ?? v.run.acceptedAt) + (over ? 0 : Math.max(0, now - q.dataUpdatedAt));
    const calls = v.run.calls.filter((c) => c.kind === "MODEL");
    const part = (s: string, e: string | null, text: string, bad = false) => ({ from: Date.parse(s) - at, to: (e ? Date.parse(e) : read) - at, live: !e, bad, text });
    const lanes: Lane[] = [{ agentCd: v.run.agentCd, face: faceOf(v.run.agentCd, ""), parts: calls.map((c, i) => part(c.startedAt, c.endedAt, i === 0 ? TEXT.assign : TEXT.merge)) }];
    for (const c of v.children) if (c.startedAt) lanes.push({ agentCd: c.agentCd, face: faceOf(c.agentCd, c.agentCd), parts: [part(c.startedAt, c.endedAt, "", c.status === "FAILED")] });
    return { lanes, elapsed: (over ? Date.parse(v.run.endedAt!) : read) - at, ops: q.data, allowed };
  }
  const begin = seen.at, total = run?.startedAt && run.finishedAt ? Date.parse(run.finishedAt) - Date.parse(run.startedAt) : runNo && begin ? Math.max(0, now - begin) : 0;
  const from = Math.max(0, (seen.kids ?? now) - begin);
  const at = (c: { startedMs: number | null }) => c.startedMs ?? from;   // 서버가 준 시작 시각이 있으면 그것
  const lanes = kids.filter((c) => !isSkipped(c)).map((c): Lane => ({
    agentCd: c.agentCd, face: faceOf(c.agentCd, c.name), parts: [{ from: at(c), to: c.elapsedMs !== null ? at(c) + c.elapsedMs : Math.max(at(c), now - begin), live: !isEnded(c), bad: c.status === "FAILED", text: "" }],
  }));
  // 총괄의 시간: 첫 부분이 시작할 때까지가 배정, 마지막 부분이 끝난 뒤가 종합. 서버가 시작 시각을 준 때만 그린다
  const own = kids.filter((c) => !isSkipped(c)), begun = own.length > 0 && own.every((c) => c.startedMs !== null), last = own.every((c) => isEnded(c) && c.elapsedMs !== null) ? Math.max(0, ...own.map((c) => (c.startedMs ?? 0) + (c.elapsedMs ?? 0))) : null;
  if (begun) lanes.unshift({ agentCd: "OPERATIONS_MEETING", face: faceOf("OPERATIONS_MEETING", ""), parts: [{ from: 0, to: Math.min(...own.map((c) => c.startedMs!)), live: false, bad: false, text: TEXT.assign }, ...(last !== null && total > last ? [{ from: last, to: total, live: !done, bad: false, text: TEXT.merge }] : [])] });
  return { lanes, elapsed: total, ops: undefined, allowed };
}

/** 값이 있는 문장만 쓴다. 앞 문장을 쓸 수 없으면 서버의 규칙이 찾은 이름을 그대로. 소리로 읽는 글도 이것이다 */
export const conclusion = (m: Metrics, unit: string) =>
  [m.discount && m.rank ? TEXT.rankAndDiscount(m.rank.period, m.rank.rank, m.discount) : m.discount ? TEXT.onlyDiscount(m.discount) : m.rank ? TEXT.onlyRank(m.rank.period, m.rank.rank, m.rank.qty, unit) : `${m.pairs.join(" · ")}.`, m.stock && TEXT.stockNow(optionOf(m.stock.what), m.stock.qty, unit)].filter(Boolean).join(" ");

/** 결론: 같은 품번의 값을 서버의 규칙이 모은 문장. 수는 아래 지표 카드에 있다. fake: 테스트 모델이면 표지를 함께 */
export function Insight({ lead, m, card, others, told, answer, fake, request }: { /** 조회한 할인 요청이 있는가. 없으면 승인이나 요청 상세를 말하지 않는다 */ request: boolean; /** 결론보다 먼저 볼 말 */ lead?: ReactNode; m: Metrics; /** 서버가 쓴 결론. 없으면 값으로 만든 문장 */ told?: string; card: StyleCard; others: Metrics[]; /** 이어 물은 회차의 끝: 물음에 답하는 고정 문장 */ answer: boolean; fake: boolean }) {
  const { data: me } = useMe(), [broken, setBroken] = useState(false);
  const say = others.length > 0 && !/^(승인|반려|결재|철회)[은는] 하지 않았습니다/.test(told ?? "") ? "" : undefined;   // 갈린 상품이 여럿이면 어느 상품의 결론인지 이름부터 읽는다 (HX-48)
  return (
    <section className={styles.insight} aria-labelledby="insight-h">
      <p className={styles.top}><span>{TEXT.rule}</span>{fake && <span>{FAKE}</span>}</p>
      {lead}
      <p className={styles.goods}>{card.img && !broken && <img src={card.img} alt="" onError={() => setBroken(true)} />}<strong id="insight-h">{card.name ? <><span data-say={say}>{card.name}</span> <small>{m.styleNo}</small></> : <span data-say={say}>{m.styleNo}</span>}</strong></p>
      <p className={styles.say} role="status" data-long={(told?.length ?? 0) > 95 || undefined}>{(told ?? conclusion(m, card.unit)).split(/(?<=\.) (?=\S)/).map((x, i) => <span key={i} data-say>{i > 0 && " "}{x}</span>)}</p>
      {/* 이어 물은 회차의 고정 문장도 결정은 사람이 한다는 말이라 둘을 함께 쓰지 않는다 */}
      {/* 서버의 결론이 이미 "결정해 주세요"로 끝나면 같은 말을 되풀이하지 않는다 */}
      {!told?.includes("결정해 주세요") && (request || !answer) && <p className={styles.authority}><b data-say>{answer ? TEXT.answerLine : TEXT.authority}</b></p>}
      <div className={styles.foot}>
        {can(me, "INV_STOCK") && <Link to={`/stocks?styleNo=${m.styleNo}`}>{TEXT.links.stock}</Link>}
        {request && can(me, "PRD_PRICE_CHANGE") && <Link to={`/products/price-changes?styleNo=${m.styleNo}`}>{TEXT.links.price}</Link>}
        {can(me, "SYS_STAT_PRODUCT") && <Link to={`/stats/simulator?target=STYLE&styleNo=${m.styleNo}`}>{TEXT.links.simulate}</Link>}
        <span>{TEXT.basis(card.unit)}</span>
      </div>
      {others.length > 0 && <details className={styles.others}><summary>{TEXT.others} {others.length}개</summary><ul>{others.map((o) => <li key={o.styleNo}>{o.styleNo} · {o.pairs.join(" · ")}</li>)}</ul></details>}
    </section>
  );
}

/** 이 실행의 관제를 회의실 안에서 펼친다. 관제의 조회를 그대로 쓰므로 같은 실행 번호의 같은 기록이다 */
export function OpsInline({ clock: k, runNo, labels }: { clock: Clock; runNo: string; labels: Map<string, string> }) {
  const v = k.ops?.value;
  return (
    <section className={styles.ops} id="ops-inline" aria-labelledby="ops-h">
      <div className={styles.opsHead}>
        <h2 id="ops-h">{TEXT.opsTitle} <span>실행 {runNo.slice(0, 8)}{v?.run.fake && ` · ${TEXT.fakeOps}`}</span></h2>
        <Link className={form.textLink} to={`/ops-center/ai/${encodeURIComponent(runNo)}`}>{TEXT.opsOpen}</Link>
      </div>
      {!v ? <p className={page.muted}>실행 기록을 읽고 있습니다.</p> : (
        <>
          <KpiGrid label="쓴 양" items={[
            { key: "all", label: "전체 실행 시간", value: v.run.durationMs, format: ms, empty: "실행 중" },
            { key: "model", label: "모델 호출", value: v.total.modelCallCnt, unit: "번" }, { key: "tool", label: "도구 호출", value: v.total.toolCallCnt, unit: "번" },
            { key: "token", label: "토큰 (입력 + 출력)", value: v.total.inputTokens + v.total.outputTokens }, { key: "cost", label: "비용", value: v.total.costUsd, format: usd },
          ]} />
          <OpsLanes tree={v} readAt={k.ops?.readAt ?? v.run.acceptedAt} labels={labels} icon={(cd) => <Icon name={faceOf(cd, "").icon} />} />
        </>
      )}
    </section>
  );
}

/** 종합 카드에 쓸 것: 질문한 품번을 먼저, 없으면 짝이 가장 많은 것 */
export function pickMetrics(m: Meeting | null, question: string | undefined): { first?: Metrics; others: Metrics[] } {
  const all = m ? metricsOf(m.conflicts, m.basis) : [], first = all.find((x) => question?.includes(x.styleNo)) ?? all[0] ?? productOf(m, question);
  return { first, others: all.filter((x) => x !== first) };
}
