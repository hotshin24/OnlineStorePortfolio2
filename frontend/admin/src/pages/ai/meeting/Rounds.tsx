import { useState, type FormEvent, type ReactNode } from "react";
import { faceOf, TEXT } from "../../../config/meetingText";
import { isDone, type AiTurn } from "../../../lib/aiRun";
import { childrenOf, followStyles, readLabel, readMeeting, readOf, readTime } from "../../../lib/meeting";
import form from "../../../components/ui/Form.module.css";
import page from "../../../components/ui/Page.module.css";
import { colors, conclusion, Icon, pickMetrics } from "./Stage";
import { useStyleCard } from "./styleCard";
import styles from "./Stage.module.css";

// 회차가 이어지는 회의 (HACDS-1 A). 사람이 물은 말이 회의의 중심이고, 앞 회차는 2차가 도는 동안에도 그대로 남는다.

/** 사람의 질문. 상품은 화면이 함께 보낸 것을 숨기지 않고 보인다 */
export function Asked({ no, question, styleNo }: { no: number; question: string; styleNo?: string | null }) {
  const card = useStyleCard(styleNo ?? undefined, undefined);
  return (
    <div className={styles.asked}>
      <span className={styles.no}>{TEXT.round(no)}</span>
      <svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><circle cx="12" cy="7.5" r="4.2" /><path d="M3.5 21c0-4.7 3.8-7.6 8.5-7.6s8.5 2.9 8.5 7.6z" /></svg>
      <div><small>{TEXT.human}{styleNo && <> · {TEXT.subject}: {card.name ? `${card.name} ${styleNo}` : styleNo}</>}</small><p>{question || "(질문을 불러오는 중)"}</p></div>
    </div>
  );
}

/** 끝난 앞 회차: 질문, 조사한 에이전트, 결론과 조회한 때. 자세한 보고서는 접어 둔다 */
export function Past({ turn, no, children }: { turn: AiTurn; no: number; children: ReactNode }) {
  const run = turn.run, found = run?.answer ? readMeeting(run.answer) : null, { first } = pickMetrics(found, `${turn.question} ${turn.context?.targetNo ?? ""}`);
  const card = useStyleCard(first?.styleNo, first?.stock?.what), l = childrenOf(run) ?? [], read = readTime(found);
  return (
    <div className={styles.past}>
      <Asked no={no} question={turn.question} styleNo={turn.context?.targetNo} />
      <ul className={styles.did} aria-label="조사한 에이전트">
        {l.map((c) => { const f = faceOf(c.agentCd, c.name); return <li key={c.agentCd} style={colors(f)}><Icon name={f.icon} />{f.name} <small>{readLabel(c, readOf(c, found), true) ?? TEXT.status[c.status]}</small></li>; })}
      </ul>
      {first ? (
        <div className={styles.kept}>
          {first.discount && <p><b>{first.discount}%</b>{TEXT.discount}</p>}
          {first.rank && <p><b>{first.rank.rank}위</b>{TEXT.rank(first.rank.period)}</p>}
          {first.stock && <p><b>{first.stock.qty}{card.unit}</b>{TEXT.stock}</p>}
          <p className={styles.keptSay}>{card.name && <strong>{card.name}</strong>} {conclusion(first, card.unit)}</p>
        </div>
      ) : <p className={form.small}>{turn.error ? "이 회차의 기록을 읽지 못했습니다." : !isDone(run) ? "기록을 읽는 중입니다." : run?.status === "FAILED" ? "이 회차는 끝까지 조사하지 못했습니다." : run?.status === "CANCELED" ? "취소한 회차입니다." : TEXT.none}</p>}
      <p className={form.small}>{read && `${TEXT.readAt(read.slice(11, 19))}. `}{read && TEXT.earlier}</p>
      {children && <details><summary>{TEXT.round(no)} 보고서</summary>{children}</details>}
    </div>
  );
}

/** 이어 묻는 칸. 앞 회차에서 견준 상품이 하나면 그 상품을, 둘 이상이면 사람이 고른 것을 함께 보낸다 */
export function Follow({ answers, last, onSend }: { answers: unknown[]; last?: string; onSend: (question: string, styleNo: string | null) => void }) {
  const styleNos = followStyles(answers);
  if (last && !styleNos.includes(last)) styleNos.push(last);
  const [text, setText] = useState(""), [no, setNo] = useState<string | null>(last ?? (styleNos.length === 1 ? styleNos[0] : null)), card = useStyleCard(no ?? undefined, undefined);
  const send = (e: FormEvent) => { e.preventDefault(); if (text.trim()) onSend(text, no); };
  return (
    <form className={styles.follow} aria-label="이어 묻기" onSubmit={send}>
      {styleNos.length > 1 && no === null ? (
        <fieldset><legend>{TEXT.choose}</legend>{styleNos.map((x) => <button key={x} type="button" className={page.toolSmall} onClick={() => setNo(x)}>{x}</button>)}</fieldset>
      ) : no ? <p className={styles.subject}>{TEXT.subject}: <b>{card.name ? `${card.name} ${no}` : no}</b> <button type="button" className={form.textLink} onClick={() => setNo(null)}>{TEXT.detach}</button></p>
        : styleNos.length > 0 && <p className={styles.subject}>{TEXT.noSubject} <button type="button" className={form.textLink} onClick={() => setNo(styleNos[0])}>{styleNos[0]} 붙이기</button></p>}
      <label className={form.field}><span>{TEXT.follow}</span><textarea className={form.control} rows={2} maxLength={1000} value={text} onChange={(e) => setText(e.target.value)} required /></label>
      <div className={page.buttons}><button type="submit" className={page.search} disabled={!text.trim()}>{TEXT.send}</button><span className={form.small}>{TEXT.followNote}</span></div>
    </form>
  );
}
