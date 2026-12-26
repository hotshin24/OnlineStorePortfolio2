import { useEffect, useRef, useState, type ReactNode, type RefObject } from "react";
import { Link } from "react-router";
import { AnswerTables, Execution, FAKE } from "../../../components/ai/AiAnswerView";
import { Loading } from "../../../components/ui/Loading";
import { SectionCard } from "../../../components/ui/SectionCard";
import { AGENT, aiApi, canRetry, examplesOf, failureText, sendErrorText, useAgentsQuery, type AiAgent } from "../../../lib/ai";
import { isDone, readAnswer, useAiConversation, type AiRun, type AiTurn } from "../../../lib/aiRun";
import { shortDateTime } from "../../../lib/format";
import { refusedTurn, arrived, childrenOf, requestOf, styleOf, complete, metricsOf, followStyles, isEnded, isSkipped, missingWith, readTime, renamed, readLabel, readMeeting, readOf, systemCheckText, usable, wrote, type Child, type Meeting, type Metrics, type WaitingRequest } from "../../../lib/meeting";
import { pickBySpeech } from "../../../lib/pickBySpeech";
import { useMeetingVoice, type VoiceState } from "../../../lib/meetingVoice";
import { AI_BADGE } from "../../../config/codes";
import { faceOf, TEXT } from "../../../config/meetingText";
import { can, useMe } from "../../../lib/session";
import { Forbidden } from "../../MenuPage";
import form from "../../../components/ui/Form.module.css";
import page from "../../../components/ui/Page.module.css";
import table from "../../../components/ui/Table.module.css";
import { Insight, OpsInline, pickMetrics, useClock, type Clock } from "./Stage";
import { Board } from "./Board";
import { Kpis } from "./Kpi";
import { Compare, useStyleFacts } from "./Compare";
import { AskBox, Asked, Past } from "./Rounds";
import { AskList } from "./AskList";
import { useStyleCard } from "./styleCard";
import stage from "./Stage.module.css";
import styles from "./Meeting.module.css";

// 운영 회의실 (켜기-회의 A, AI-226 B, 회의실-화면 A). 도우미 목록에 회의실이 있는 사람에게만 열린다. 읽기만 하고 처리 단추는 두지 않는다.
const AGENTS = ["PRICE_REVIEW", "SALES_ANALYST", "OPERATIONS_ASSISTANT", "DAILY_CHECK_EXPLAINER"];
const NONE = new Map<string, never>(), NO_CLOCK: Clock = { lanes: [], elapsed: 0, ops: undefined, allowed: false };
const START: [string, number][] = [["아침 회의", 0], ["지난주 매출 회의", 1], ["가격 결재 전 회의", 2]];   // 서버의 예시 질문 차례

export function MeetingPage() {
  const q = useAgentsQuery();
  if (q.isLoading) return <Loading />;
  const agent = q.data?.find((a) => a.agentCd === AGENT.MEETING);
  return agent ? <Room agent={agent} /> : <Forbidden />;
}

function Room({ agent }: { agent: AiAgent }) {
  const c = useAiConversation(aiApi, agent.agentCd, "meeting");
  const turn = c.turns.at(-1), run = turn?.run, done = isDone(run), told = done && (run!.status === "SUCCEEDED" || run!.status === "PARTIALLY_SUCCEEDED");
  const samples = examplesOf(agent), [wide, setWide] = useState(false), now = useRef<HTMLDivElement>(null), spots = useRef(new Map<string, DOMRect>());
  // 앞 회차에서 견준 상품과, 이미 붙여 물은 상품. 하나면 저절로 붙이고 사람이 뗄 수 있다
  const asked = styleOf(turn), styleNos = [...new Set([...(asked ? [asked] : []), ...followStyles(c.turns.map((t) => t.run?.answer))])];
  const [picked, setPicked] = useState<{ at?: string; no: string | null }>({ no: null });
  const styleNo = picked.at === turn?.key && turn ? picked.no : asked ?? (styleNos.length === 1 ? styleNos[0] : null);
  // 말로 시작한 회의의 답만 저절로 읽는다. 글로만 묻거나 새로고침으로 다시 열린 답은 읽지 않는다
  const spoke = useRef(false), waiting = useRef(false);
  // 되묻는 회차: 고른 요청을 처음 질문과 함께 다시 보낸다. 고르기만으로는 보내지 않는다
  const waitingFor = told ? readMeeting(run!.answer)?.ask ?? null : null;
  const [choice, setChoice] = useState<{ at?: string; no: string | null; hint: string; near: string[] }>({ no: null, hint: "", near: [] }), now1 = choice.at === turn?.key ? choice : { no: null, hint: "", near: [] };
  // 회의의 번호를 아직 모르면(앞 회의를 읽지 못함) 보내지 않는다: 그대로 보내면 사람 모르게 새 회의가 된다
  const lost = !!turn && !c.busy && c.turns.some((t) => t.runNo) && !c.turns.some((t) => t.run?.conversationNo), start = startOf(c.turns), asks = c.turns.slice(start).filter((t) => t.runNo && !isAsk(t)).length;
  const [ending, setEnding] = useState(false);
  const context = !turn ? undefined : waitingFor && now1.no ? { screenCd: "PRICE_REQUEST", targetNo: now1.no } : styleNo ? { screenCd: "STYLE_DETAIL", targetNo: styleNo } : undefined;
  const v = useMeetingVoice({ busy: c.busy, accepted: !!turn?.runNo, onSend: (t) => { const ok = !lost && !!c.ask(t, context); if (ok) setEnding(false); waiting.current = ok && spoke.current; return ok; } });
  const pick = (x: WaitingRequest) => {
    setChoice({ at: turn?.key, no: x.requestNo, hint: TEXT.askPicked(waitingFor!.requests.indexOf(x) + 1, x.styleNm ?? x.styleNo), near: [] });
    v.setDraft(turn!.question);
  };
  const heard = v.state === "confirm" ? v.draft : null, last = useRef<string | null>(null);
  useEffect(() => {   // 고르는 말이면 줄을 짚는다. 고르는 말이 아니면 보통의 질문으로 둔다
    if (heard === last.current) return;
    last.current = heard;
    const l = waitingFor?.requests, p = l && heard && heard !== turn?.question ? pickBySpeech(heard, l.map((x) => ({ no: x.requestNo, name: x.styleNm ?? x.styleNo, discountRt: x.maxDiscountRt }))) : null;
    if (!p) return;
    if (p.kind === "picked") return pick(l![p.at]);
    v.discard();
    setChoice({ at: turn?.key, no: p.kind === "clear" ? null : now1.no, hint: p.kind === "many" ? TEXT.askMany(p.at.map((i) => i + 1)) : p.kind === "none" ? TEXT.askNone : "", near: p.kind === "many" ? p.at.map((i) => l![i].requestNo) : [] });
  });
  const { saying } = v, voice = { ...v, press: () => { spoke.current = true; v.press(); } };
  useEffect(() => {
    if (c.busy || !told || !waiting.current) return;
    waiting.current = false;
    v.read(now.current);
  });
  useEffect(() => {   // 지금 읽는 문장을 화면에서 짚는다
    now.current?.querySelectorAll("[data-say]").forEach((e) => e.toggleAttribute("data-saying", !!saying && (e.textContent ?? "").replace(/\s+/g, " ").trim() === saying));
  }, [saying]);
  const box = (children?: ReactNode) => <AskBox next={c.turns.some((t) => t.runNo) ? asks + 1 : null} lost={lost ? () => c.turns.forEach((t) => t.error && c.retry(t)) : undefined} chosen={!!waitingFor && !!now1.no} v={voice} again={!!turn} busy={c.busy} styleNos={turn ? styleNos : []} styleNo={turn ? styleNo : null} onStyle={(no) => setPicked({ at: turn?.key, no })} onSend={v.send} onRead={told ? () => v.read(now.current, [], true) : undefined}>{children}</AskBox>;

  return (
    <div className={stage.room} data-voice={v.state} data-start={!turn || undefined}>
      <div className={stage.headLine} data-wide={wide ? "" : undefined}>
        <h1 className={page.title}>{TEXT.title}</h1>
        <div className={page.buttons}>
          {turn && c.busy && turn.runNo && <button type="button" className={page.toolSmall} disabled={turn.canceling} onClick={c.cancel}>{turn.canceling ? "취소하는 중…" : "취소"}</button>}
          {turn && <button type="button" className={page.toolSmall} disabled={c.busy} aria-expanded={ending} onClick={() => setEnding(!ending)}>{c.busy ? "정리하는 중…" : "새 회의"}</button>}
          <button type="button" className={page.toolSmall} aria-pressed={wide} onClick={() => setWide(!wide)}>{wide ? TEXT.narrow : TEXT.wide}</button>
        </div>
      </div>
      {turn && ending && !c.busy && (
        <div className={stage.ending} role="group" aria-label="새 회의 시작 확인"><p>{TEXT.endAsk(asks)}</p>
          <button type="button" className={page.toolSmall} autoFocus onClick={() => setEnding(false)}>{TEXT.endNo}</button>
          <button type="button" className={page.search} onClick={() => { v.stop(); v.discard(); spoke.current = false; setEnding(false); setPicked({ no: null }); c.reset(); }}>{TEXT.endYes}</button></div>)}
      {!turn && <p className={form.small} role="note">{TEXT.note}</p>}
      {!turn && (
        <Board idle list={[]} agents={AGENTS} clock={NO_CLOCK} status="" labels={NONE} reads={NONE} basis={[]} unit="개" check={null} done={false} merging={false} voice={v.state} spots={spots}>
          <div className={stage.pending}><h2>종합 결과</h2><p>안건을 말하거나 적으면 총괄 에이전트가 업무를 나누어 맡기고, 결과가 이곳에 모입니다.</p></div>
        </Board>)}
      {!turn && box(
        <ul className={styles.starts} aria-label="회의 고르기">
          {START.filter(([, i]) => samples[i]).map(([name, i]) => <li key={name}><button type="button" className={page.toolSmall} onClick={() => v.setDraft(samples[i])}>{name}</button></li>)}
        </ul>)}
      {turn && (
        <ol className={stage.rounds} aria-label="회차">
          {/* 되묻기만 한 차례와 접수되지 않은 질문은 회차로 세지 않는다: 조사한 것부터 1차 */}
          {/* 이어 묻지 못해 새로 시작했으면 거기서부터 다시 1차. 앞 회의의 값을 "1차와 같음"처럼 견주지 않는다 (HX-47) */}
          {c.turns.map((t, i) => { const old = i < start, before = c.turns.slice(old ? 0 : start, i).filter((x) => !isAsk(x) && !refusedTurn(x)), no = before.length + 1, label = (old ? TEXT.oldMeeting : "") + (refusedTurn(t) && i < c.turns.length - 1 ? TEXT.refusedRound : isAsk(t) ? TEXT.askRound : TEXT.round(no)); return (
            <li key={t.key} aria-label={label}>
              {i < c.turns.length - 1 ? <Past turn={t} label={label} no={no}>{t.run && t.run.answer ? <Report run={t.run} /> : null}</Past> : <Now renewed={start > 0 && i === start} c={c} turn={t} label={label} no={no} box={now} ask={box()} list={waitingFor && <AskList ask={waitingFor} text={readAnswer(run!.answer)?.text} picked={now1.no} hint={now1.hint} near={now1.near} onPick={pick} />} before={before} voice={v.state} />}
            </li>
          ); })}
        </ol>
      )}
      <p className={form.small}>AI 답은 틀릴 수 있습니다. 업무 처리는 관련 화면에서 직접 하세요. 질문과 답은 30일 뒤 지워집니다.</p>
    </div>
  );
}

/** 지금 회의가 시작한 차례. 이어 묻지 못해 새 회의로 물었으면 그 차례부터다. 새로고침 뒤에는 회의의 번호가 바뀐 자리로 안다 */
function startOf(turns: AiTurn[]): number {
  let at = 0, no: string | undefined;
  turns.forEach((t, i) => { const n = t.run?.conversationNo; if (i && (t.fresh || (n && no && n !== no))) at = i; no = n ?? no; });
  return at;
}
const isAsk = (t: AiTurn) => !!readMeeting(t.run?.answer)?.ask;

/** 앞 회차에서 이 상품의 가격 요청을 찾은 것. 어느 요청의 어느 옵션인지만 쓰고, 재고와 요청의 상태는 비교할 때 다시 읽는다 */
function priorOf(before: AiTurn[], no: string | null | undefined): Metrics | undefined {
  for (const t of no ? [...before].reverse() : []) {
    const m = pickMetrics(readMeeting(t.run?.answer), no!).first;
    if (m?.styleNo === no && m!.discount && m!.requestNo) return { styleNo: no!, pairs: [], discount: m!.discount, requestNo: m!.requestNo, stock: m!.stock };
  }
}

/** 바로 앞 회차의 값: 같은 상품이면 무엇이 달라졌는지 나란히 적는다 */
function lastOf(before: AiTurn[]): { round: number; list: Metrics[] } | undefined {
  const t = before.at(-1), m = readMeeting(t?.run?.answer);
  return m ? { round: before.length, list: metricsOf(m.conflicts, m.basis) } : undefined;
}

/** 그 회차가 다룬 상품 하나. 서버가 정한 대상이 먼저, 없으면 결론의 상품, 아직 답이 없으면 붙여 물은 상품. 여럿이면 말하지 않는다 */
function aboutOf(t: AiTurn): string | null {
  const m = readMeeting(t.run?.answer);
  if (!m) return styleOf(t);
  const l = m.subjectStyles.length ? m.subjectStyles : [...m.conclusions.keys()];
  return l.length === 1 ? l[0] : l.length ? null : pickMetrics(m, t.question).first?.styleNo ?? styleOf(t);
}
/** 앞 회차와 다른 상품을 보게 되면 한 번 알린다 */
function Changed({ before, turn }: { before: AiTurn[]; turn: AiTurn }) {
  const to = aboutOf(turn), from = [...before].reverse().map(aboutOf).find((x) => x) ?? null, a = useStyleCard(from ?? undefined, undefined), b = useStyleCard(to ?? undefined, undefined);
  return from && to && from !== to ? <p className={form.notice} role="note">{TEXT.changed(a.name ?? from, b.name ?? to)}</p> : null;
}

/** 지금 회차: 사람의 질문을 크게, 그 아래에 조사와 결론 */
function Now({ renewed, c, turn, label, no, box, ask, list, before, voice }: { /** 이어 물었는데 서버가 새 회의로 시작함 */ renewed: boolean; label: string; list: ReactNode; c: ReturnType<typeof useAiConversation>; turn: AiTurn; no: number; box: RefObject<HTMLDivElement | null>; ask: ReactNode; before: AiTurn[]; voice: VoiceState }) {
  const run = turn.run, done = isDone(run);
  useEffect(() => {
    if (no > 1) box.current?.scrollIntoView({ block: "start", behavior: matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth" });
  }, [no, box]);
  return (
    <div className={`${styles.body} ${stage.now}`} ref={box}>
      {turn.error && <Asked label={label} question={turn.question} styleNo={styleOf(turn)} requestNo={requestOf(turn)} />}
      {no > 1 && <Changed before={before} turn={turn} />}
      {renewed && <p className={form.notice} role="note">{TEXT.fresh}</p>}
      {turn.error && <Fail text={turn.error.status === 403 || turn.error.status === 404 ? TEXT.notFound : turn.error.status === 503 && !turn.runNo ? TEXT.notAccepted : sendErrorText(turn.error.status === 503 ? { ...turn.error, status: 502 } : turn.error)} retry={canRetry(turn) ? () => c.retry(turn) : undefined} />}
      {turn.stalled && <Fail text="결과가 늦어지고 있습니다. 회의는 아직 끝나지 않았습니다. 계속 확인을 누르면 이어서 기다립니다." retry={() => c.retry(turn)} action="계속 확인" />}
      {done && run!.status === "FAILED" && <Fail text={run!.failure?.code === "SPEND_LIMIT" ? `${failureText(run!.failure)} 다시 보내도 같습니다. 담당자에게 알려 주세요.` : TEXT.stopped[run!.failure?.code ?? ""] ?? failureText(run!.failure)} retry={canRetry(turn) ? () => c.retry(turn) : undefined} action="다시 시작" />}
      {done && run!.status === "CANCELED" && <p className={form.notice}>회의를 취소했습니다.</p>}
      {!turn.error && (
        <>
          {list ? <><Asked label={label} question={turn.question} styleNo={styleOf(turn)} requestNo={requestOf(turn)} />{list}</> : <Stage key={turn.runNo ?? "wait"} asked={<Asked label={label} question={turn.question} styleNo={styleOf(turn)} requestNo={requestOf(turn)} />} run={run} runNo={turn.runNo} question={`${turn.question} ${styleOf(turn) ?? ""}`} done={done} again={no > 1} prior={priorOf(before, styleOf(turn))} before={lastOf(before)} voice={voice} />}
          {!list && done && (run!.status === "SUCCEEDED" || run!.status === "PARTIALLY_SUCCEEDED") && <Report run={run!} />}
        </>
      )}
      {ask}
    </div>
  );
}

const Fail = ({ text, retry, action = "다시 시도" }: { text: string; retry?: () => void; action?: string }) => (
  <p className={form.alert} role="alert">{text} {retry && <button type="button" className={form.textLink} onClick={retry}>{action}</button>}</p>
);

/** 도는 동안에는 시각 축과 에이전트, 끝나면 종합 카드가 맨 위에. 같은 자리에서 이 실행의 관제를 펼친다 */
function Stage({ run, runNo, question, done, again, prior, before, voice, asked }: { asked: ReactNode; run?: AiRun; runNo?: string; question?: string; done: boolean; again: boolean; prior?: Metrics; before?: { round: number; list: Metrics[] }; voice: VoiceState }) {
  const clock = useClock(run, runNo), l = childrenOf(run), spots = useRef(new Map<string, DOMRect>()), top = useRef<HTMLDivElement>(null);
  const [ops, setOps] = useState(false), [live, setLive] = useState(false);
  if (run && !done && !live) setLive(true);   // 끝나는 것을 이 화면이 보았을 때만 모이는 움직임을 한다
  const ok = done && (run!.status === "SUCCEEDED" || run!.status === "PARTIALLY_SUCCEEDED"), found = ok ? readMeeting(run!.answer) : null;
  const picked = pickMetrics(found, question), soon = done || !l ? undefined : arrived(l, question);
  const first = picked.first ?? soon, others = picked.others;   // 도는 동안에는 도착한 값만
  const card = useStyleCard(first?.styleNo ?? prior?.styleNo, first?.stock?.what ?? prior?.stock?.what);
  // 이번 회차에 가격 요청을 다시 견주지 않았어도, 같은 상품의 요청을 앞에서 찾았으면 대안을 볼 수 있다
  const pair = !ok ? undefined : first?.discount ? first : prior && (!first || first.styleNo === prior.styleNo) ? { ...prior, stock: first?.stock ?? prior.stock } : undefined;
  const facts = useStyleFacts(first?.styleNo);
  const reads = new Map((l ?? []).map((c) => [c.agentCd, readOf(c, found)])), labels = new Map((l ?? []).flatMap((c) => { const x = readLabel(c, readOf(c, found), done); return x ? [[c.agentCd, x] as const] : []; }));
  useEffect(() => {
    if (live && ok) top.current?.scrollIntoView({ block: "start" });
  }, [live, ok]);
  if (l === null) return <p className={form.alert} role="alert">에이전트의 상태를 읽지 못했습니다.</p>;
  const started = l.filter((c) => !isSkipped(c)), over = started.filter(isEnded), ended = over.length, merging = !done && started.length > 0 && ended === started.length;
  const good = (c: Child) => complete(c, reads.get(c.agentCd) ?? null), found1 = over.filter((c) => usable(reads.get(c.agentCd) ?? null));
  const chief = !started.length && ok ? "답변 완료" : TEXT.chiefDone(run?.status === "CANCELED", ok ? found1.length : 0, started.length, over.every(good), run?.status === "PARTIALLY_SUCCEEDED");
  const status = started.length ? TEXT.progress(started.length, over.filter(good).length, over.filter((c) => !good(c)).map((c) => labels.get(c.agentCd) ?? TEXT.status[c.status]), l.length - started.length, merging) : done ? "" : TEXT.assigning;
  // 물은 기간과 조회한 기간이 다르면 결론보다 먼저 보이고 먼저 읽는다: 뒤에 나오면 앞의 값이 물은 기간의 것처럼 들린다
  const otherPeriod = found?.asked?.matched === false ? <p className={form.notice} role="note" data-say>{TEXT.otherPeriod(found.asked.label, found.asked.from, found.asked.to)}</p> : null;
  const read = readTime(found), came = (cd: string) => l.some((c) => c.agentCd === cd && usable(reads.get(cd) ?? null));
  return (
    <div className={stage.stage} ref={top}>
      <div className={stage.nowHead}>
        {asked}
        <p className={stage.phase} role="status">{!done && <i aria-hidden="true" />}{done ? (ended ? TEXT.phaseDone(again, found1.length, started.length) : "") : TEXT.phase(again, started.length, merging)}{done && read && <small>{TEXT.readAt(read.slice(11, 19))}</small>}</p>
        <p className={stage.timer} title={runNo && `실행 ${runNo.slice(0, 8)}`}>전체 <b>{(clock.elapsed / 1000).toFixed(1)}초</b></p>
      </div>
      <Board list={l} agents={AGENTS} clock={clock} status={status} ended={chief} labels={labels} reads={reads} question={question} basis={found?.basis ?? []} metrics={first} unit={card.unit} check={found?.systemCheck ?? null} byServer={found !== null && found.compared !== null} done={done} merging={merging} voice={voice} spots={spots}>
        {ok && first ? <Insight lead={<>{otherPeriod}{reads.get("PRICE_REVIEW") === "EMPTY" && !first.discount && <p className={form.notice} role="note" data-say>{TEXT.noRequest}</p>}</>} request={reads.get("PRICE_REVIEW") !== "EMPTY" || !!first.discount} m={first} told={found!.compareText ?? found!.conclusions.get(first.styleNo)} card={card} others={others} answer={again && done && over.every(good)} fake={readAnswer(run!.answer)?.fake === true} />
          : ok && found && found.conclusions.size > 0 ? (   /* 상품이 여럿이고 갈린 판단이 없음: 서버가 상품마다 쓴 결론 (HX-43) */
            <section className={`${stage.incomplete} ${stage.many}`} aria-labelledby="many-h">{otherPeriod}<h2 id="many-h">{TEXT.many(found.conclusions.size)}</h2><ul>{[...found.conclusions].map(([no, x]) => <li key={no}><b>{no}</b><span data-say>{x}</span></li>)}</ul>{!over.every(good) && <p>{TEXT.notNormal}</p>}</section>)
          : ok && found && found.keyLines.length > 0 ? (   /* 견줄 상품이 없는 질문: 서버가 조회한 값으로 쓴 핵심 줄 (HX-49) */
            <section className={`${stage.incomplete} ${stage.many}`} aria-labelledby="keys-h">{otherPeriod}<h2 id="keys-h">{TEXT.keyLines}</h2>{readAnswer(run!.answer)?.fake === true && <p><span className={table.badge}>{FAKE}</span></p>}
              <ul>{found.keyLines.map((x) => <li key={x.agentCd + x.text}><b>{faceOf(x.agentCd, x.agentCd).name}</b><span data-say>{x.text}</span></li>)}</ul>
              {over.filter((c) => labels.has(c.agentCd) && !good(c)).map((c) => <p key={c.agentCd}>{faceOf(c.agentCd, c.name).name}: {labels.get(c.agentCd)}</p>)}{!over.every(good) && <p>{TEXT.notNormal}</p>}</section>)
          : ok && l.length > 0 ? <section className={stage.incomplete}>{otherPeriod}{found && found.compared !== false && !found.notCompared.length && over.every(good) ? <><h2>{TEXT.none}</h2><p>{TEXT.noneNote}</p></> : <><h2>{TEXT.incomplete}</h2>{over.filter((c) => labels.has(c.agentCd) && !good(c)).map((c) => <p key={c.agentCd}>{faceOf(c.agentCd, c.name).name}: {labels.get(c.agentCd)}</p>)}{found?.notCompared.map((x) => <p key={x}>{x}</p>)}<p>{TEXT.notNormal}</p></>}</section>
            : <div className={stage.pending} data-merging={merging || undefined}><h2>종합 결과</h2>{ok && !l.length && readAnswer(run!.answer)?.text && <p data-say>{readAnswer(run!.answer)!.text}</p>}{started.length > 0 && !done && <p><b>{over.length}</b> / {started.length} 도착</p>}<p>{ok && !l.length ? "이번에는 에이전트를 부르지 않았습니다." : done ? "종합한 결과가 없습니다." : merging ? "총괄 에이전트가 결과를 모으고 있습니다." : "에이전트의 결과가 도착하면 이곳에 모입니다."}</p></div>}
      </Board>
      <Kpis m={first} at={ok ? read : null} facts={facts} rankings={found?.rankings ?? []} check={(came("DAILY_CHECK_EXPLAINER") && found?.systemCheck) || null} waiting={done ? [] : started.map((c) => ({ cd: c.agentCd, ended: isEnded(c) }))} unit={card.unit} before={before && { round: before.round, m: before.list.find((x) => x.styleNo === first?.styleNo) }} spots={spots} move={live}>
        {pair && <Compare key={pair.styleNo} m={pair} unit={card.unit} start={again && came("PRICE_REVIEW") && !came("SALES_ANALYST")} />}
      </Kpis>
      {ops && <OpsInline clock={clock} runNo={runNo!} labels={labels} />}
      {clock.allowed && runNo && <div className={page.buttons}><button type="button" className={page.toolSmall} aria-expanded={ops} onClick={() => setOps(!ops)}>{ops ? TEXT.opsClose : TEXT.ops}</button></div>}
    </div>
  );
}

/** 서버가 마지막 호출의 실패를 적는 말 (AiMeeting.NOT_ORDERED) */
const NO_ORDER = "급한 차례 정하기", ORDER_ITEM = "급한 차례 정하기 (정해 둔 차례로 보임)";
/** 서버의 글에도 같은 말이 "확인하지 못한 부분"으로 들어 있다. 조회하지 못한 자료가 아니므로 그 항목만 빼고 noOrder로 따로 알린다. 다른 항목은 그대로 둔다 */
const withoutOrder = (t: string) => t.split("\n").flatMap((l) => {
  if (!l.startsWith("확인하지 못한 부분: ") || !l.includes(ORDER_ITEM)) return [l];
  const rest = l.replace(`, ${ORDER_ITEM}`, "").replace(`${ORDER_ITEM}, `, "");
  return rest.includes(ORDER_ITEM) ? [] : [rest];
}).join("\n");

function Report({ run }: { run: AiRun }) {
  const answer = readAnswer(run.answer), found = readMeeting(run.answer), all = childrenOf(run) ?? [], unordered = (run.missingParts ?? []).some((x) => x.startsWith(NO_ORDER)), missing = missingWith((run.missingParts ?? []).filter((x) => !x.startsWith(NO_ORDER)), all, found);
  const name = (x: string) => renamed(x, all, (c) => faceOf(c.agentCd, c.name).name), m1 = found?.conflicts[0]?.styleNo, unit = useStyleCard(m1 && found!.conflicts.every((c) => c.styleNo === m1) ? m1 : undefined, undefined).unit;
  const told = all.filter((c) => c.answer.text && usable(readOf(c, found)) && wrote(c)), at = (c: Child) => { const i = found?.order.indexOf(c.agentCd) ?? -1; return i < 0 ? told.length : i; };
  const parts = [...told].sort((a, b) => at(a) - at(b));   // 총괄이 고른 차례. 고르지 않은 부분도 뒤에 남는다 (AI-142 B)
  const byServer = found !== null && found.compared !== null;   // 부분의 글을 서버가 썼으면 "AI 작성"이라고 하지 않는다
  if (!answer) return <p className={form.alert} role="alert">보고서의 형식이 잘못되어 보여 드릴 수 없습니다.</p>;
  return (
    <SectionCard title="종합 보고서">
      <div className={`${styles.body} ${styles.report}`}>
        {missing.length > 0 && <p className={form.notice} role="note"><strong>확인하지 못한 부분</strong> {name(missing.join(", "))}. {TEXT.notNormal}</p>}
        {unordered && <p className={form.notice} role="note">{TEXT.noOrder}</p>}
        <p className={styles.lead}><span className={table.badge}>{answer.fake ? "테스트 모델 답" : "AI 업무 배정 · 글은 서버가 정리"}</span> <span data-say>{name(withoutOrder(answer.text))}</span></p>
        {answer.execution && <Execution e={answer.execution} />}
        {!found && all.some((c) => c.answer.text) && <p className={form.alert}>교차 분석 결과를 읽지 못했습니다.</p>}
        <details>
        <summary>상세 보고서</summary>
        <div className={styles.body}>
        {found?.systemCheck && <p className={form.small}><b>매일 검증</b> {systemCheckText(found.systemCheck).join(" · ")}{found.systemCheck.readAt && ` · ${shortDateTime(found.systemCheck.readAt)} 기준`}</p>}
        {found && <Conflicts m={found} name={name} unit={unit} />}
        {answer.links.length > 0 && <section><h3>확인할 화면</h3><ul>{answer.links.map((l) => <li key={l.path + l.label}><Link className={form.textLink} to={l.path}>{l.label}</Link></li>)}</ul></section>}
        {parts.length > 0 && (
          <details>
            <summary>{TEXT.answers} {parts.length}개{!byServer && ` · ${TEXT.aiWritten}`}</summary>
            <div className={styles.body}>
              {!byServer && <p className={form.small}>{TEXT.answersNote}</p>}
              {parts.length > 0 && (
                <section>
                  <h3>부분별 정리</h3>
                  <ul className={styles.parts}>{parts.map((c) => <li key={c.agentCd}><span className={table.badge}>{faceOf(c.agentCd, c.name).name}{AI_BADGE[c.agentCd] && ` · ${AI_BADGE[c.agentCd]}`}{!AI_BADGE[c.agentCd] && !byServer && ` · ${TEXT.aiWritten}`}</span> <span className={styles.lead}>{c.answer.text}</span>
                    <AnswerTables tables={readAnswer({ ...c.answer, tables: c.answer.tables ?? [] })?.tables ?? []} max={3} />
                    {(found?.basis ?? []).filter((b) => b.agent === c.name).map((b, i) => <p key={i} className={form.small}>근거: {[b.what, b.period, b.scope, b.readAt && `${shortDateTime(b.readAt)} 기준`, !b.whole && "일부만 읽음"].filter(Boolean).join(" · ")}</p>)}
                  </li>)}</ul>
                </section>
              )}
              {answer.checkPoints.length > 0 && <section><h3>확인할 점 · {TEXT.aiWritten}</h3><ol>{answer.checkPoints.map((x, i) => <li key={i}>{x}</li>)}</ol></section>}
            </div>
          </details>
        )}
        {found && found.basis.length > 0 && <BasisTable l={found.basis.map((b) => ({ ...b, agent: name(b.agent) }))} />}
        </div>
        </details>
      </div>
    </SectionCard>
  );
}

/** name: 서버의 도우미 이름을 화면의 이름으로, unit: 상품이 하나일 때 그 상품을 세는 말 */
function Conflicts({ m, name, unit }: { m: Meeting; name: (s: string) => string; unit: string }) {
  const { data: me } = useMe();
  return (
    <section>
      <h3>{TEXT.ruleLong}: 상품 {new Set(m.conflicts.map((c) => c.styleNo)).size}개{m.conflicts.length > 0 && ` · 조합 ${m.conflicts.length}개`}</h3>
      {m.conflicts.length === 0 && <p className={form.small}>{TEXT.none} {TEXT.noneNote}</p>}
      <ol className={styles.conflicts}>
        {m.conflicts.map((c) => (
          <li key={c.styleNo + c.pair}>
            <h4>{c.styleNo} · {c.pair}</h4>
            <ul>{c.sides.map((s) => <li key={s.agent + s.fact}>{name(s.agent)}: {/^(재고|판매 순위) /.test(s.fact) ? s.fact.replace(/(\d)장/g, `$1${unit}`) : s.fact}</li>)}</ul>
            <div className={page.rowTools}>
              {can(me, "INV_STOCK") && <Link className={form.textLink} to={`/stocks?styleNo=${c.styleNo}`}>{TEXT.links.stock}</Link>}
              {can(me, "PRD_PRICE_CHANGE") && <Link className={form.textLink} to={`/products/price-changes?styleNo=${c.styleNo}`}>{TEXT.links.price}</Link>}
              {can(me, "SYS_STAT_PRODUCT") && <Link className={form.textLink} to={`/stats/simulator?target=STYLE&styleNo=${c.styleNo}`}>{TEXT.links.simulate}</Link>}
            </div>
          </li>
        ))}
      </ol>
      {m.notCompared.length > 0 && <ul className={form.small}>{m.notCompared.map((x) => <li key={x}>{x}</li>)}</ul>}
    </section>
  );
}

function BasisTable({ l }: { l: Meeting["basis"] }) {
  const differ = new Set(l.map((b) => b.period).filter(Boolean)).size > 1 || new Set(l.map((b) => b.scope).filter(Boolean)).size > 1;
  return (
    <details>
      <summary>기준 (근거 {l.length}개)</summary>
      {differ && <p className={form.small}>부분마다 기간이나 담당 범위가 달라 숫자를 직접 비교할 수 없습니다.</p>}
      <div className={table.wrap}>
        <table className={table.table}>
          <thead><tr><th scope="col">부분</th><th scope="col">읽은 자료</th><th scope="col">기간</th><th scope="col">담당 범위</th><th scope="col">읽은 시각</th><th scope="col">다 읽었는지</th></tr></thead>
          <tbody>{l.map((b, i) => <tr key={i}><td className={table.nowrap}>{b.agent}</td><td>{b.what}</td><td className={table.nowrap}>{b.period ?? "-"}</td><td className={table.nowrap}>{b.scope ?? "-"}</td><td className={table.nowrap}>{b.readAt ? shortDateTime(b.readAt) : "-"}</td><td>{b.whole ? "예" : "일부만"}</td></tr>)}</tbody>
        </table>
      </div>
    </details>
  );
}
