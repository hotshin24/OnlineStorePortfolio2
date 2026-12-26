import type { FormEvent, ReactNode } from "react";
import { faceOf, TEXT } from "../../../config/meetingText";
import { isDone, type AiTurn } from "../../../lib/aiRun";
import { refusedTurn, styleOf, childrenOf, readLabel, readMeeting, readOf, readTime } from "../../../lib/meeting";
import { VOICE_STATE, type MeetingVoice } from "../../../lib/meetingVoice";
import form from "../../../components/ui/Form.module.css";
import page from "../../../components/ui/Page.module.css";
import { colors, conclusion, Icon, pickMetrics } from "./Stage";
import { PastOps } from "./PastOps";
import { useStyleCard } from "./styleCard";
import styles from "./Stage.module.css";

// 회차가 이어지는 회의 (HACDS-1 A). 사람이 물은 말이 회의의 중심이고, 앞 회차는 2차가 도는 동안에도 그대로 남는다.

/** 사람의 질문. 상품은 화면이 함께 보낸 것을 숨기지 않고 보인다 */
export function Asked({ label, question, styleNo, requestNo }: { label: string; question: string; styleNo?: string | null; requestNo?: string | null }) {
  const card = useStyleCard(styleNo ?? undefined, undefined);
  return (
    <div className={styles.asked}>
      <span className={styles.no}>{label}</span>
      <svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><circle cx="12" cy="7.5" r="4.2" /><path d="M3.5 21c0-4.7 3.8-7.6 8.5-7.6s8.5 2.9 8.5 7.6z" /></svg>
      <div><small>{TEXT.human}{styleNo && <> · {TEXT.subject}: {card.name ? `${card.name} ${styleNo}` : styleNo}</>}{requestNo && <> · 고른 요청: {requestNo}</>}</small><p>{question || "(질문을 불러오는 중)"}</p></div>
    </div>
  );
}

/** 끝난 앞 회차: 질문, 조사한 에이전트, 결론과 조회한 때. 자세한 보고서는 접어 둔다 */
export function Past({ turn, label, no, children }: { turn: AiTurn; label: string; no: number; children: ReactNode }) {
  const run = turn.run, found = run?.answer ? readMeeting(run.answer) : null, { first } = pickMetrics(found, `${turn.question} ${styleOf(turn) ?? ""}`);
  const card = useStyleCard(first?.styleNo, first?.stock?.what), l = childrenOf(run) ?? [], read = readTime(found);
  const gist = found?.ask ? `결재를 기다리는 요청이 ${found.ask.totalCnt}건이라 고르기를 물었습니다.` : first ? `${card.name ? `${card.name} · ` : ""}${found!.compareText ?? found!.conclusions.get(first.styleNo) ?? conclusion(first, card.unit)}` : refusedTurn(turn) ? "접수되지 않은 질문입니다. 조사하지 않았습니다." : turn.error ? "이 회차의 기록을 읽지 못했습니다." : !isDone(run) ? "기록을 읽는 중입니다." : run?.status === "FAILED" ? "이 회차는 끝까지 조사하지 못했습니다." : run?.status === "CANCELED" ? "취소한 회차입니다." : TEXT.none;
  return (
    <details className={styles.past}>
      <summary><span className={styles.no}>{label}</span><span className={styles.ask}>{turn.question || "(질문을 불러오는 중)"}</span><span className={styles.gist}>{read && `${TEXT.readAt(read.slice(11, 19))} · `}{gist}</span></summary>
      <div>
        <ul className={styles.did} aria-label="조사한 에이전트">
          {l.map((c) => { const f = faceOf(c.agentCd, c.name); return <li key={c.agentCd} style={colors(f)}><Icon name={f.icon} />{f.name} <small>{readLabel(c, readOf(c, found), true) ?? TEXT.status[c.status]}</small></li>; })}
        </ul>
        {read && <p className={form.small}>{TEXT.earlier}</p>}
        {children}
        {turn.runNo && isDone(run) && <PastOps runNo={turn.runNo} no={no} labels={new Map(l.flatMap((c) => { const x = readLabel(c, readOf(c, found), true); return x ? [[c.agentCd, x] as const] : []; }))} />}
      </div>
    </details>
  );
}

/** 누가 말하는 차례인지. 뒷자리에서도 읽히게 크게. 말하는 것은 사람과 진행자 둘뿐이고, 에이전트는 함께 조사한다 */
const WHO: Partial<Record<MeetingVoice["state"], string>> = { listening: "회의 진행자가 말하는 중", confirm: "들은 문장을 확인해 주세요", sending: "질문을 보냈습니다", waiting: "AI가 조사하는 중", reading: "총괄 에이전트가 말하는 중" };

/**
 * 묻는 칸 하나로 처음과 이어 묻기를 모두 한다. 말과 글을 언제든 바꿔 쓴다 (HACDS-1 A, HACDS-2 A). 상태와 규칙은 lib/meetingVoice.ts(13번)에 있다.
 * 앞 회차에서 견준 상품이 하나면 그 상품을, 둘 이상이면 사람이 고른 것을 함께 보낸다.
 */
export function AskBox({ v, next, lost, again, busy, styleNos, styleNo, onStyle, onSend, onRead, chosen, children }: { /** 다음 질문의 회차. 접수된 질문이 아직 없으면 null */ next: number | null; /** 앞 회의를 읽지 못함: 다시 읽는 일 */ lost?: () => void; /** 되묻는 목록에서 요청을 골랐는가 */ chosen?: boolean;
  v: MeetingVoice; again: boolean; busy: boolean; styleNos: string[]; styleNo: string | null; onStyle: (no: string | null) => void; onSend: () => void; onRead?: () => void; children?: ReactNode;
}) {
  const card = useStyleCard(styleNo ?? undefined, undefined), send = (e: FormEvent) => { e.preventDefault(); onSend(); };
  const talk = v.state === "listening" ? "그만 듣기" : v.state === "reading" ? "멈추고 말하기" : v.state === "confirm" ? "다시 말하기" : v.state === "checking" ? "음성 준비 중" : "누르고 말하기";
  const label = v.state === "confirm" ? "이렇게 들었습니다. 고친 뒤 보내세요" : again ? "글로 묻기" : "무엇을 볼까요?";
  const few = styleNos.length > 3 ? 1 : 3, radio = (x: string) => <label key={x} className={form.check}><input type="radio" name="follow-style" checked={x === styleNo} onChange={() => onStyle(x)} />{x}</label>;
  const can = v.state !== "unsupported" && v.state !== "download";
  return (
    <section className={styles.askBox} aria-label="말이나 글로 묻기" data-voice={v.state}>
      <div className={styles.askRow}>
        {can ? <button type="button" className={styles.mic} disabled={busy || v.state === "checking"} onClick={v.press} aria-pressed={v.state === "listening"}><svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden="true"><rect x="9" y="3" width="6" height="11" rx="3" /><path d="M5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v3" /></svg>{talk}</button> : <span />}
        <div className={styles.talk}>
          <p className={styles.who2} role="status">
            {VOICE_STATE[v.state] ? <><b>{VOICE_STATE[v.state]}</b> {v.state === "confirm" ? (chosen ? "고른 요청으로 아래 질문을 보냅니다" : "이렇게 들었습니다. 고친 뒤 보낼 수 있습니다") : v.state !== "listening" && v.state !== "reading" && WHO[v.state]}</> : v.state === "idle" && <>{again ? TEXT.follow : "안건을 말하거나 적어 주세요"}</>} <i className={styles.which} data-going={next !== null || undefined}>{next !== null ? TEXT.going(next) : TEXT.starting}</i>
            {v.state === "listening" && <><i className={styles.wave} data-on={v.sound || undefined} aria-hidden="true">{Array.from({ length: 14 }, (_, i) => <i key={i} />)}</i><span>{v.interim || (v.sound ? "말소리가 들어옵니다" : "말씀하세요")}</span></>}
            {v.state === "reading" && v.saying && <span>{v.saying}</span>}
            {v.state === "unsupported" && <small>이 브라우저는 이 컴퓨터 안에서 말을 글자로 바꾸지 못합니다. 글로 물어 주세요.</small>}
          </p>
          {v.error && <p className={form.alert} role="alert">{v.error}</p>}
          {lost && <p className={form.alert} role="alert">{TEXT.lost} <button type="button" className={form.textLink} onClick={lost}>{TEXT.again}</button></p>}
          <form aria-label={again ? "이어 묻기" : "회의 시작"} onSubmit={send}>
            {children}
            {/* 결론의 상품이 맨 앞. 많으면 나머지는 접는다: 묻는 칸이 그래프를 가리지 않게 */}
            {styleNos.length > 1 && <fieldset><legend>{TEXT.choose}</legend>{styleNos.slice(0, few).map(radio)}{styleNos.length > few && <details open={!!styleNo && styleNos.indexOf(styleNo) >= few || undefined}><summary>다른 상품 고르기 {styleNos.length - few}개</summary>{styleNos.slice(few).map(radio)}</details>}</fieldset>}
            <div className={styles.sendRow}>
              <label className={form.field}><span>{label}</span>
                <textarea className={form.control} rows={1} placeholder={label} maxLength={1000} value={v.draft} disabled={v.state === "listening"} onChange={(e) => v.setDraft(e.target.value)} required /></label>
              <button type="submit" className={page.search} disabled={busy || !!lost || !v.draft.trim() || v.state === "listening"}>{again ? TEXT.send : "회의 시작"}</button>
              {v.state === "confirm" && <button type="button" className={page.toolSmall} onClick={v.discard}>지우기</button>}
              {v.state === "download" && <button type="button" className={page.toolSmall} onClick={() => void v.install()}>한국어 음성 자료 받기</button>}
              {v.state === "reading" ? <button type="button" className={page.toolSmall} onClick={v.stop}>읽기 멈춤</button> : onRead && !v.muted && <button type="button" className={page.toolSmall} disabled={busy} onClick={onRead}>전체 듣기</button>}
              <button type="button" className={page.toolSmall} aria-pressed={v.muted} onClick={() => v.setMuted(!v.muted)}>{v.muted ? "소리 켜기" : "소리 끄기"}</button>
            </div>
            {styleNo ? <p className={styles.subject}>{TEXT.subject}: <b>{card.name ? `${card.name} ${styleNo}` : styleNo}</b> <button type="button" className={form.textLink} onClick={() => onStyle(null)}>{TEXT.detach}</button> · {TEXT.followNote}</p>
              : styleNos.length === 1 ? <p className={styles.subject}>{TEXT.noSubject} <button type="button" className={form.textLink} onClick={() => onStyle(styleNos[0])}>{styleNos[0]} 붙이기</button></p> : again && <p className={styles.subject}>{TEXT.followNote}</p>}
          </form>
        </div>
      </div>
    </section>
  );
}
