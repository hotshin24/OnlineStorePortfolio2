import { useLayoutEffect, useRef, useState, type ReactNode, type RefObject } from "react";
import { AiAnswerView } from "../../../components/ai/AiAnswerView";
import { AI_BADGE } from "../../../config/codes";
import { faceOf, TEXT } from "../../../config/meetingText";
import { usd } from "../../../lib/aiAdmin";
import { readAnswer } from "../../../lib/aiRun";
import { checksRead, earlyDiscount, isSkipped, optionOf, rankRead, readLabel, readNote, systemCheckText, usable, wrote, type Child, type Meeting, type Metrics, type Read } from "../../../lib/meeting";
import { clock as hour } from "../../../lib/opsCenter";
import type { VoiceState } from "../../../lib/meetingVoice";
import form from "../../../components/ui/Form.module.css";
import { colors, Icon, type Clock } from "./Stage";
import styles from "./Board.module.css";

// A안 "AI 협업 관제실": 회의 진행자 → 총괄 → 전문 에이전트 → 종합. 줄 하나가 에이전트의 자리이자 시간이다.
// 선과 막대는 서버가 준 상태와 시각으로만 움직인다. 둘이 함께 끝났으면 함께 도착한다.

const seconds = (n: number) => `${(n / 1000).toFixed(1)}초`;
const START = "OPERATIONS_MEETING";
export type BoardProps = {
  list: Child[]; agents: string[]; clock: Clock; status: string; /** 끝난 뒤 총괄의 상태 */ ended?: string; labels: Map<string, string>; reads: Map<string, Read | null>; question?: string; basis: Meeting["basis"]; metrics?: Metrics; unit: string;
  check: Meeting["systemCheck"]; done: boolean; merging: boolean; voice: VoiceState; spots: RefObject<Map<string, DOMRect>>; /** 부분의 글을 서버가 썼는가 */ byServer?: boolean; /** 회의를 시작하기 전: 자리만 보인다 */ idle?: boolean; children: ReactNode;
};

type Line = { key: string; d: string; color: string; on: boolean; go: boolean };
/** 총괄에서 줄로, 줄에서 종합으로 가는 선. 자리를 재서 그리므로 줄의 높이가 달라져도 붙어 있다 */
function useLines(box: RefObject<HTMLDivElement | null>, state: (agentCd: string) => { sent: boolean; live: boolean; back: boolean; merging: boolean }) {
  const [lines, setLines] = useState<Line[]>([]), [size, setSize] = useState(0);
  useLayoutEffect(() => {
    const o = new ResizeObserver(() => setSize((n) => n + 1));
    if (box.current) o.observe(box.current);
    return () => o.disconnect();
  }, [box]);
  useLayoutEffect(() => {
    const e = box.current, from = e?.querySelector("[data-chief]"), to = e?.querySelector("[data-result]");
    if (!e || !from || !to) return;
    const b = e.getBoundingClientRect(), f = from.getBoundingClientRect(), t = to.getBoundingClientRect(), wide = t.left > f.right + 100, next: Line[] = [];
    if (wide) e.querySelectorAll<HTMLElement>("[data-agent]").forEach((l) => {
      const cd = l.dataset.agent!, r = l.getBoundingClientRect(), s = state(cd), color = faceOf(cd, "").color, y = Math.round(r.top + r.height / 2 - b.top), curve = (x1: number, y1: number, x2: number, y2: number) => { const m = (x1 + x2) / 2; return `M${Math.round(x1)} ${Math.round(y1)}C${Math.round(m)} ${Math.round(y1)} ${Math.round(m)} ${Math.round(y2)} ${Math.round(x2)} ${Math.round(y2)}`; };
      if (!s.sent) return;
      next.push({ key: `${cd}>`, color, on: true, go: s.live, d: curve(f.right - b.left, f.top + f.height / 2 - b.top, r.left - b.left, y) });
      next.push({ key: `${cd}<`, color, on: s.back, go: s.back && s.merging, d: curve(r.right - b.left, y, t.left - b.left, t.top + t.height / 2 - b.top) });
    });
    setLines((old) => (JSON.stringify(old) === JSON.stringify(next) ? old : next));
  }, [box, state, size]);
  return lines;
}

export function Board({ list, agents, clock, status, ended, labels, reads, question, basis, metrics, unit, check, done, merging, voice, spots, byServer, idle, children }: BoardProps) {
  const box = useRef<HTMLDivElement>(null), by = new Map(list.map((c) => [c.agentCd, c]));
  const [once] = useState(() => new Set<string>());   // 이 화면이 도는 것을 본 에이전트만 도착할 때 움직인다
  for (const c of list) if (c.status === "RUNNING" || c.status === "ACCEPTED") once.add(c.agentCd);
  const lines = useLines(box, (cd) => { const c = by.get(cd), live = c?.status === "RUNNING" || c?.status === "ACCEPTED"; return { sent: !!c && !isSkipped(c), live, back: !!c && !live && usable(reads.get(cd) ?? null), merging }; });
  const max = [15_000, 30_000, 60_000, 90_000, 120_000].find((x) => x >= Math.max(clock.elapsed, ...clock.lanes.flatMap((l) => l.parts.map((p) => p.to)))) ?? 150_000;
  const pct = (n: number) => `${Math.min(100, (n / max) * 100)}%`, chief = clock.lanes.find((l) => l.agentCd === START), order = [...agents, ...list.map((c) => c.agentCd).filter((cd) => !agents.includes(cd))], sent = list.filter((c) => !isSkipped(c)).length;
  // 모이는 움직임의 출발 자리: 끝나기 전 줄의 결과
  useLayoutEffect(() => {
    if (!done) box.current?.querySelectorAll<HTMLElement>("[data-agent]").forEach((e) => spots.current.set(e.dataset.agent!, (e.querySelector("[data-num]") ?? e).getBoundingClientRect()));
  });
  return (
    <div className={styles.board} ref={box} data-idle={idle || undefined}>
      <svg className={styles.lines} aria-hidden="true">{lines.map((l) => <path key={l.key} d={l.d} style={{ stroke: l.color }} data-on={l.on || undefined} data-go={l.go || undefined} />)}</svg>
      <div className={styles.host}>
        <div className={styles.person} data-act={voice === "listening" || voice === "confirm" || undefined}>
          <span className={styles.face}><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.9" strokeLinecap="round" aria-hidden="true"><circle cx="12" cy="7.5" r="4.2" /><path d="M3.5 21c0-4.7 3.8-7.6 8.5-7.6s8.5 2.9 8.5 7.6" /></svg></span>
          <p><b>{TEXT.person}</b>{voice === "listening" ? "말하는 중" : voice === "confirm" ? "문장을 확인하는 중" : "질문과 최종 결정"}</p>
        </div>
        <div className={`${styles.person} ${styles.chief}`} data-chief data-act={(!done && !idle) || voice === "reading" || undefined}>
          <span className={styles.face}><Icon name="chief" /></span>
          <p><b>{faceOf(START, "").name}</b>{idle ? "업무 배정과 종합" : voice === "reading" ? "결론을 말하는 중" : done ? ended : merging ? "결과를 모으는 중" : sent ? "결과를 기다리는 중" : "맡길 업무를 정하는 중"}</p>
          {sent > 0 && <p className={styles.sent}>맡긴 업무 <b>{sent}</b>건</p>}
        </div>
      </div>
      <section className={styles.lanes} aria-labelledby="agents-h">
        <h2 id="agents-h">{TEXT.agents} <span role="status" aria-live="polite">{status}</span></h2>
        <ul>
          {order.map((cd) => {
            const c = by.get(cd);
            if (!c) { const f = faceOf(cd, cd); return <li key={cd} className={`${styles.lane} ${styles.out}`} style={colors(f)} aria-labelledby={`agent-${cd}`} data-wait={!list.length || undefined}><div className={styles.id}><Icon name={f.icon} /><div><h3 id={`agent-${cd}`}>{f.name}</h3></div></div><p className={styles.outText}>{list.length ? TEXT.absent : f.target}</p></li>; }
            return <AgentLane key={cd} c={c} parts={clock.lanes.find((l) => l.agentCd === cd)?.parts ?? []} pct={pct} label={labels.get(cd)} question={question} basis={basis.find((b) => b.agent === c.name)} m={metrics} unit={unit} check={check} read={reads.get(cd) ?? null} done={done} arrive={once.has(cd)} byServer={!!byServer} />;
          })}
        </ul>
        <div className={styles.axis} aria-hidden="true">
          <span className={styles.axisName}>총괄 배정 · 종합</span>
          <div className={styles.ticks}>
            {chief?.parts.map((p, i) => <i key={i} className={p.live ? styles.live : ""} style={{ left: pct(p.from), width: pct(p.to - p.from) }} />)}
            {[0, 1, 2, 3].map((i) => <span key={i} style={{ left: `${(i * 100) / 3}%` }}>{(max / 3000) * i}초</span>)}
          </div>
        </div>
      </section>
      <div className={styles.result} data-result>{children}</div>
    </div>
  );
}

/** 자료를 읽지 않은 에이전트의 글과 수는 확인된 결과로 읽히므로 보이지 않는다 (HX-32) */
function AgentLane({ c, parts, pct, label, question, basis: b, m, unit, check, read, done, arrive, byServer }: { c: Child; parts: Clock["lanes"][number]["parts"]; pct: (n: number) => string; label?: string; question?: string; basis?: Meeting["basis"][number]; m?: Metrics; unit: string; check: Meeting["systemCheck"]; read: Read | null; done: boolean; arrive: boolean; byServer: boolean }) {
  const [open, setOpen] = useState(false);
  const f = faceOf(c.agentCd, c.name), id = `agent-${c.agentCd}`, live = c.status === "RUNNING" || c.status === "ACCEPTED", ok = usable(read), note = readNote(c, read, done), bad = c.status === "FAILED" || read === "FAILED";
  const answer = ok && wrote(c) && c.answer.text ? readAnswer({ ...c.answer, tables: c.answer.tables ?? [] }) : null;
  const early = ok ? earlyDiscount(c, question) : null;
  // 서버가 검사의 결과를 따로 주면 그것만 쓴다. 답의 표는 도우미가 고른 줄이다
  const k = ok ? checksRead(c) : null, found = ok && check && c.agentCd === "DAILY_CHECK_EXPLAINER" ? systemCheckText(check) : k ? [k.violated && TEXT.violated(k.violated), k.failed && TEXT.runFailed(k.failed), k.unverified && TEXT.unverified(k.unverified)].filter((x) => !!x) : [];
  const finished = read === "EMPTY" ? TEXT.empty : read === "PARTIAL" ? TEXT.partial : f.done;
  // 종합된 값이 있으면 그것을, 아니면 끝난 순간 표에서 읽은 수
  const num = !ok ? null : c.agentCd === "PRICE_REVIEW" && (m?.discount ?? early) ? [`${m?.discount ?? early}%`, TEXT.discount] : c.agentCd === "SALES_ANALYST" && m?.rank ? [`${m.rank.rank}위`, TEXT.rank(m.rank.period)] : c.agentCd === "OPERATIONS_ASSISTANT" && m?.stock ? [`${m.stock.qty}${unit}`, TEXT.stockOf(optionOf(m.stock.what))] : null;
  return (
    <li className={`${styles.lane} ${bad ? styles.bad : ""} ${isSkipped(c) ? styles.out : ""}`} style={colors(f)} data-agent={c.agentCd} aria-labelledby={id}>
      <div className={styles.id}><Icon name={f.icon} /><div><h3 id={id}>{f.name}</h3><p>{readLabel(c, read, done) ?? TEXT.status[c.status]}{c.elapsedMs !== null && ` · ${seconds(c.elapsedMs)}`}</p></div></div>
      {isSkipped(c) ? <p className={styles.outText}>{c.status === "NOT_PERMITTED" ? "이 자료를 볼 권한이 없어 분석하지 않았습니다." : "지금 사용할 수 없어 분석하지 않았습니다."} {TEXT.notNormal}</p> : (
        <>
          <div className={styles.track} aria-hidden="true">
            {parts.map((p, i) => <i key={i} className={`${p.live ? styles.live : ""} ${p.bad || bad ? styles.failed : ""}`} style={{ left: pct(p.from), width: pct(p.to - p.from) }} title={label} />)}
          </div>
          <div className={styles.found} data-arrive={(arrive && !live) || undefined}>
            {live ? <p className={styles.task}><small>{TEXT.target}</small>{f.target}</p>
              : num ? <p data-num><b>{num[0]}</b>{num[1]}</p>
                : ok ? (found.length ? found.map((x, i) => <p key={x} className={i ? "" : styles.plain}>{x}</p>) : rankRead(c, question) ? <><p className={styles.plain} data-num>{TEXT.rankRead}</p><p>{TEXT.periodLater}</p></> : <p className={styles.plain} data-num>{finished}</p>)
                  : c.status === "FAILED" && !read ? <p className={styles.plain}>{TEXT.failed}</p> : null}
          </div>
          {(ok || answer) && !live ? <button type="button" className={styles.why} aria-expanded={open} aria-label={`${f.name} ${TEXT.detail}`} onClick={() => setOpen(!open)}>{TEXT.basisOpen}</button> : <span />}
        </>
      )}
      {(note || c.failure || bad) && !isSkipped(c) && !live && (
        <div className={styles.more}>
          {c.status === "FAILED" && !read && <p>{TEXT.notNormal}{c.failure && ` ${c.failure}`}</p>}
          {note && <p>{note}{read !== "EMPTY" && ` ${TEXT.notNormal}`}</p>}
          {c.status === "FAILED" && read && c.failure && <p>{c.failure}</p>}
        </div>
      )}
      {(ok || answer) && !live && !isSkipped(c) && (
        <div className={styles.more} hidden={!open}>
          {ok && <p><b>{TEXT.dbValue}</b> {b ? [b.what, b.period, b.scope, b.readAt && `${hour(b.readAt)} 기준`, !b.whole && "일부만 읽음"].filter(Boolean).join(" · ") : f.target}</p>}
          {answer && <>
            <p>{TEXT.detail}{!AI_BADGE[c.agentCd] && done && !byServer && ` · ${TEXT.aiWritten}`}</p>
            {c.costUsd !== null && <p className={form.small}>토큰 입력 {(c.inputTokens ?? 0).toLocaleString("ko-KR")}, 출력 {(c.outputTokens ?? 0).toLocaleString("ko-KR")} · {usd(c.costUsd)}</p>}
            <AiAnswerView answer={answer} agentCd={c.agentCd} />
          </>}
        </div>
      )}
    </li>
  );
}
