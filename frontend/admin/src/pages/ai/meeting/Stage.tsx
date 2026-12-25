import { useQuery } from "@tanstack/react-query";
import { useEffect, useLayoutEffect, useRef, useState, type CSSProperties, type ReactNode, type RefObject } from "react";
import { Link } from "react-router";
import { AiAnswerView } from "../../../components/ai/AiAnswerView";
import { KpiGrid } from "../../../components/ui/KpiGrid";
import { AI_BADGE } from "../../../config/codes";
import { faceOf, TEXT, type AgentFace } from "../../../config/meetingText";
import { usd } from "../../../lib/aiAdmin";
import { isApiError } from "../../../lib/api";
import { isDone, readAnswer, type AiRun } from "../../../lib/aiRun";
import { checksRead, childrenOf, earlyDiscount, isEnded, isSkipped, metricsOf, optionOf, rankRead, readLabel, readNote, systemCheckText, usable, wrote, type Child, type Meeting, type Metrics, type Read } from "../../../lib/meeting";
import { canOps, clock, fetchOpsRun, ms, type Reading, type RunTree } from "../../../lib/opsCenter";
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
const calm = () => matchMedia("(prefers-reduced-motion: reduce)").matches;
const seconds = (n: number) => `${(n / 1000).toFixed(1)}초`;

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
  const begin = seen.at, total = run?.startedAt && run.finishedAt ? Date.parse(run.finishedAt) - Date.parse(run.startedAt) : Math.max(0, now - begin);
  const from = Math.max(0, (seen.kids ?? now) - begin);
  const lanes = kids.filter((c) => !isSkipped(c)).map((c): Lane => ({
    agentCd: c.agentCd, face: faceOf(c.agentCd, c.name), parts: [{ from, to: c.elapsedMs !== null ? from + c.elapsedMs : now - begin, live: !isEnded(c), bad: c.status === "FAILED", text: "" }],
  }));
  return { lanes, elapsed: total, ops: undefined, allowed };
}

/** 막대 옆의 글. 글의 길이를 넘겨, 막대가 칸 끝에 닿을 때만 안쪽으로 들어온다 */
function BarText({ part: p, left, label }: { part: Lane["parts"][number]; left: string; label?: string }) {
  const text = p.text || seconds(p.to - p.from) + (p.live ? "" : label ? ` ${label}` : p.bad ? ` ${TEXT.status.FAILED}` : " 완료");
  return <span className={styles.barText} style={{ "--to": left, "--len": text.length } as CSSProperties}>{text}</span>;
}

/** 같은 시각 축 위의 막대. 길이는 실제로 지난 시간이다 */
export function Timeline({ clock: k, status, labels }: { clock: Clock; status: string; labels: Map<string, string> }) {
  const max = [15_000, 30_000, 60_000, 90_000, 120_000].find((x) => x >= Math.max(k.elapsed, ...k.lanes.flatMap((l) => l.parts.map((p) => p.to)))) ?? 150_000;
  const pct = (n: number) => `${Math.min(100, (n / max) * 100)}%`;
  return (
    <section className={styles.axis} aria-labelledby="agents-h">
      <h2 id="agents-h">{TEXT.agents} <span role="status" aria-live="polite">{status}</span></h2>
      <div aria-hidden="true">
        {k.lanes.map((l) => (
          <div key={l.agentCd} className={styles.lane} style={colors(l.face)}>
            <p className={styles.who}><Icon name={l.face.icon} />{l.face.name}</p>
            <div className={styles.track}>
              {l.parts.map((p, i) => (
                <span key={i}>
                  <span className={`${styles.bar} ${p.live ? styles.live : ""} ${p.bad ? styles.bad : ""}`} style={{ left: pct(p.from), width: pct(p.to - p.from) }} />
                  {i === l.parts.length - 1 && <BarText part={p} left={pct(p.to)} label={labels.get(l.agentCd)} />}
                </span>
              ))}
            </div>
          </div>
        ))}
        <div className={styles.ticks}>{[0, 1, 2, 3].map((i) => <span key={i} style={{ left: `${(i * 100) / 3}%` }}>{(max / 3000) * i}초</span>)}</div>
      </div>
    </section>
  );
}

/** 에이전트마다 상태와 핵심 수. short: 종합 카드가 나온 뒤에는 한 줄로 줄어든다 */
export function AgentCards({ list, question, basis, metrics, unit, check, reads, done, short, spots }: { list: Child[]; question?: string; basis: Meeting["basis"]; metrics?: Metrics; unit: string; check: Meeting["systemCheck"]; reads: Map<string, Read | null>; done: boolean; short: boolean; spots: RefObject<Map<string, DOMRect>> }) {
  const box = useRef<HTMLUListElement>(null);
  // 모이는 움직임의 출발 자리: 줄어들기 전의 핵심 수 (없으면 카드)
  useLayoutEffect(() => {
    if (short) return;
    box.current?.querySelectorAll<HTMLElement>("[data-agent]").forEach((e) => spots.current.set(e.dataset.agent!, (e.querySelector("[data-num]") ?? e).getBoundingClientRect()));
  });
  return (
    <ul ref={box} className={`${styles.cards} ${short ? styles.short : ""}`} style={{ "--n": Math.max(1, list.length) } as CSSProperties}>
      {list.map((c) => <AgentCard key={c.agentCd} c={c} question={question} basis={basis.find((b) => b.agent === c.name)} m={metrics} unit={unit} check={check} read={reads.get(c.agentCd) ?? null} done={done} short={short} />)}
    </ul>
  );
}

/** 자료를 읽지 않은 에이전트의 글과 수는 확인된 결과로 읽히므로 보이지 않는다 (HX-32) */
function AgentCard({ c, question, basis: b, m, unit, check, read, done, short }: { c: Child; question?: string; basis?: Meeting["basis"][number]; m?: Metrics; unit: string; check: Meeting["systemCheck"]; read: Read | null; done: boolean; short: boolean }) {
  const f = faceOf(c.agentCd, c.name), id = `agent-${c.agentCd}`, live = c.status === "RUNNING" || c.status === "ACCEPTED", ok = usable(read), note = readNote(c, read, done), nothing = read === "NOT_READ" || read === "NO_BASIS";
  const answer = ok && wrote(c) && c.answer.text ? readAnswer({ ...c.answer, tables: c.answer.tables ?? [] }) : null;
  const early = ok ? earlyDiscount(c, question) : null;
  // 서버가 검사의 결과를 따로 주면 그것만 쓴다. 답의 표는 도우미가 고른 줄이다
  const k = ok ? checksRead(c) : null, found = ok && check && c.agentCd === "DAILY_CHECK_EXPLAINER" ? systemCheckText(check) : k ? [k.violated && TEXT.violated(k.violated), k.failed && TEXT.runFailed(k.failed), k.unverified && TEXT.unverified(k.unverified)].filter((x) => !!x) : [];
  const finished = read === "EMPTY" ? TEXT.empty : read === "PARTIAL" ? TEXT.partial : f.done;
  // 종합된 값이 있으면 그것을, 아니면 끝난 순간 표에서 읽은 수
  const line = !ok ? null : c.agentCd === "PRICE_REVIEW" && m?.discount ? `${TEXT.discount} ${m.discount}%` : c.agentCd === "SALES_ANALYST" && m?.rank ? `${TEXT.rank(m.rank.period)} ${m.rank.rank}위` : c.agentCd === "OPERATIONS_ASSISTANT" && m?.stock ? `${TEXT.stockOf(optionOf(m.stock.what))} ${m.stock.qty}${unit}` : early ? `${TEXT.discount} ${early}%` : found.join(" · ") || finished;
  return (
    <li className={`${styles.card} ${live ? styles.cardLive : ""} ${c.status === "FAILED" || read === "FAILED" ? styles.cardBad : ""} ${isSkipped(c) || nothing ? styles.cardSkip : ""}`} style={colors(f)} data-agent={c.agentCd} aria-labelledby={id}>
      <h3 id={id}><Icon name={f.icon} />{f.name}</h3>
      <p className={styles.state}><i aria-hidden="true" />{readLabel(c, read, done) ?? TEXT.status[c.status]}{c.elapsedMs !== null && ` · ${seconds(c.elapsedMs)}`}</p>
      {live && <p className={styles.target}><small>{TEXT.target}</small>{f.target}</p>}
      {c.status === "FAILED" && !read && <><p className={styles.plain}>{TEXT.failed}</p><p>{TEXT.notNormal}{c.failure && ` ${c.failure}`}</p></>}
      {note && <p>{note}{read !== "EMPTY" && ` ${TEXT.notNormal}`}</p>}
      {c.status === "FAILED" && read && c.failure && <p>{c.failure}</p>}
      {isSkipped(c) && <p>{c.status === "NOT_PERMITTED" ? "이 자료를 볼 권한이 없어 분석하지 않았습니다." : "지금 사용할 수 없어 분석하지 않았습니다."} {TEXT.notNormal}</p>}
      {ok && (short ? <p className={styles.oneLine}>{line}</p>
        : early ? <><p className={styles.num} data-num>{early}<small>%</small></p><p className={styles.what}>{TEXT.discount}</p></>
          : found.length ? found.map((x, i) => <p key={x} className={i === 0 ? styles.plain : styles.oneLine}>{x}</p>)
          : rankRead(c, question) ? <><p className={styles.plain} data-num>{TEXT.rankRead}</p><p className={styles.state}>{TEXT.periodLater}</p></>
            : <p className={styles.plain} data-num>{finished}</p>)}
      {ok && <p className={styles.from}><b>{TEXT.dbValue}</b> {b ? [b.what, b.period, b.scope, b.readAt && `${clock(b.readAt)} 기준`, !b.whole && "일부만 읽음"].filter(Boolean).join(" · ") : f.target}</p>}
      {answer && (
        <details>
          <summary>{TEXT.detail}{!AI_BADGE[c.agentCd] && ` · ${TEXT.aiWritten}`}</summary>
          {c.costUsd !== null && <p className={form.small}>토큰 입력 {(c.inputTokens ?? 0).toLocaleString("ko-KR")}, 출력 {(c.outputTokens ?? 0).toLocaleString("ko-KR")} · {usd(c.costUsd)}</p>}
          <AiAnswerView answer={answer} agentCd={c.agentCd} />
        </details>
      )}
    </li>
  );
}

/** 값이 있는 문장만 쓴다. 앞 문장을 쓸 수 없으면 서버의 규칙이 찾은 이름을 그대로. 소리로 읽는 글도 이것이다 */
export const conclusion = (m: Metrics, unit: string) =>
  [m.discount && m.rank ? TEXT.rankAndDiscount(m.rank.period, m.rank.rank, m.discount) : m.discount ? TEXT.onlyDiscount(m.discount) : `${m.pairs.join(" · ")}.`, m.stock && TEXT.stockNow(optionOf(m.stock.what), m.stock.qty, unit)].filter(Boolean).join(" ");

/** 같은 품번의 값을 서버의 규칙이 모은 것. fake: 가짜 모델이면 표지를 함께 */
export function Insight({ m, card, total, others, spots, move, fake }: { m: Metrics; card: StyleCard; /** 모든 옵션의 지금 재고 (볼 수 있을 때만) */ total: number | null; others: Metrics[]; spots: RefObject<Map<string, DOMRect>>; move: boolean; fake: boolean }) {
  const { data: me } = useMe(), box = useRef<HTMLElement>(null), once = useRef(false), [broken, setBroken] = useState(false);
  const cells = [
    m.discount && { agentCd: "PRICE_REVIEW", n: m.discount, unit: "%", name: TEXT.discount, sub: TEXT.discountSub },
    m.rank && { agentCd: "SALES_ANALYST", n: m.rank.rank, unit: "위", name: TEXT.rank(m.rank.period), sub: TEXT.rankSub(m.rank.qty, card.unit, m.rank.dates) },
    m.stock && { agentCd: "OPERATIONS_ASSISTANT", n: m.stock.qty, unit: card.unit, name: TEXT.stockOf(optionOf(m.stock.what)), sub: TEXT.stockSub(total === null ? null : `${total.toLocaleString("ko-KR")}${card.unit}`, / 외 \d+개$/.test(m.stock.what)) },
  ].filter((x) => !!x);
  useLayoutEffect(() => {
    if (!move || once.current || calm()) return;
    once.current = true;
    const e = box.current!;
    e.animate([{ opacity: 0.2 }, { opacity: 1 }], { duration: 350 });
    e.querySelectorAll<HTMLElement>("[data-fly]").forEach((n) => {
      const to = n.getBoundingClientRect(), from = spots.current.get(n.dataset.fly!);
      if (!from || !to.height) return;
      n.style.transformOrigin = "0 0";
      n.animate([{ transform: `translate(${from.left - to.left}px, ${from.top - to.top}px) scale(${Math.min(1, from.height / to.height)})`, opacity: 0.4 }, { transform: "none", opacity: 1 }], { duration: 600, easing: "cubic-bezier(.2,.8,.2,1)" });
    });
    e.querySelectorAll<HTMLElement>("[data-late]").forEach((n) => n.animate([{ opacity: 0 }, { opacity: 0, offset: 0.55 }, { opacity: 1 }], { duration: 950 }));
  }, [move, spots]);
  const say = conclusion(m, card.unit);
  return (
    <section ref={box} className={styles.insight} aria-labelledby="insight-h">
      <p className={styles.top}>{card.img && !broken && <img src={card.img} alt="" onError={() => setBroken(true)} />}<strong id="insight-h">{card.name ? <>{card.name} <small>{m.styleNo}</small></> : m.styleNo}</strong><span>{TEXT.rule}</span>{fake && <span>가짜 모델 답 · 시험용</span>}</p>
      <ul className={styles.cells}>
        {cells.map((c) => (
          <li key={c.agentCd}>
            <p className={styles.numXl} data-fly={c.agentCd} style={{ color: faceOf(c.agentCd, "").onNavy }}>{c.n}<small>{c.unit}</small></p>
            <p className={styles.what} data-late>{c.name}<small>{c.sub}</small></p>
          </li>
        ))}
      </ul>
      <p className={styles.say} data-late data-say role="status">{say}</p>
      <div className={styles.foot} data-late>
        {can(me, "INV_STOCK") && <Link to={`/stocks?styleNo=${m.styleNo}`}>{TEXT.links.stock}</Link>}
        {can(me, "PRD_PRICE_CHANGE") && <Link to={`/products/price-changes?styleNo=${m.styleNo}`}>{TEXT.links.price}</Link>}
        {can(me, "SYS_STAT_PRODUCT") && <Link to={`/stats/simulator?target=STYLE&styleNo=${m.styleNo}`}>{TEXT.links.simulate}</Link>}
        <span>{TEXT.basis(card.unit)}</span>
        <b data-say>{TEXT.authority}</b>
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
  const all = m ? metricsOf(m.conflicts, m.basis) : [], first = all.find((x) => question?.includes(x.styleNo)) ?? all[0];
  return { first, others: all.filter((x) => x !== first) };
}
