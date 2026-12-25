import { useState, type FormEvent } from "react";
import { Link } from "react-router";
import { AiAnswerView } from "../../../components/ai/AiAnswerView";
import { Loading } from "../../../components/ui/Loading";
import { SectionCard } from "../../../components/ui/SectionCard";
import { AGENT, aiApi, canRetry, examplesOf, failureText, sendErrorText, useAgentsQuery, type AiAgent } from "../../../lib/ai";
import { isDone, readAnswer, useAiConversation, type AiRun } from "../../../lib/aiRun";
import { shortDateTime } from "../../../lib/format";
import { CHILD_STATUS, childrenOf, isEnded, isSkipped, missingWith, readLabel, readMeeting, readNote, readOf, systemCheckText, usable, wrote, type Child, type Meeting, type Read } from "../../../lib/meeting";
import { AI_BADGE } from "../../../config/codes";
import { can, useMe } from "../../../lib/session";
import { Forbidden } from "../../MenuPage";
import form from "../../../components/ui/Form.module.css";
import page from "../../../components/ui/Page.module.css";
import table from "../../../components/ui/Table.module.css";
import styles from "./Meeting.module.css";

// 운영 회의실 (켜기-회의 A, AI-226 B, 회의실-화면 A). 도우미 목록에 회의실이 있는 사람에게만 열린다. 읽기만 하고 처리 단추는 두지 않는다.
const START: [string, number][] = [["아침 회의", 0], ["지난주 매출 회의", 1], ["가격 결재 전 회의", 2]];   // 서버의 예시 질문 차례

export function MeetingPage() {
  const q = useAgentsQuery();
  if (q.isLoading) return <Loading />;
  const agent = q.data?.find((a) => a.agentCd === AGENT.MEETING);
  return agent ? <Room agent={agent} /> : <Forbidden />;
}

function Room({ agent }: { agent: AiAgent }) {
  const c = useAiConversation(aiApi, agent.agentCd, "meeting");
  const [text, setText] = useState("");
  const turn = c.turns.at(-1), run = turn?.run, done = isDone(run);
  const samples = examplesOf(agent);

  const start = (e: FormEvent) => {
    e.preventDefault();
    if (text.trim() && !c.busy) c.ask(text);
  };

  return (
    <>
      <div className={page.pageHead}><h1 className={page.title}>운영 회의실</h1></div>
      <p className={form.small} role="note">여러 도우미가 자료를 나눠 읽고 한 보고서로 정리합니다. 읽기만 하며 승인이나 재실행은 하지 않습니다.</p>
      <form className={page.filters} aria-label="회의 시작" onSubmit={start}>
        {turn ? (
          <>
            <p className={styles.lead}><b>이번 회의</b> {turn.question || "(질문을 불러오는 중)"}</p>
            <div className={page.buttons}>
              {c.busy && turn.runNo && <button type="button" className={page.toolSmall} disabled={turn.canceling} onClick={c.cancel}>{turn.canceling ? "취소하는 중…" : "취소"}</button>}
              <button type="button" className={page.search} disabled={c.busy} onClick={() => { setText(""); c.reset(); }}>{c.busy ? "정리하는 중…" : "새 회의"}</button>
            </div>
          </>
        ) : (
          <>
            <ul className={styles.starts} aria-label="회의 고르기">
              {START.filter(([, i]) => samples[i]).map(([name, i]) => <li key={name}><button type="button" className={page.toolSmall} onClick={() => setText(samples[i])}>{name}</button></li>)}
            </ul>
            <label className={form.field}>
              <span>무엇을 볼까요?</span>
              <textarea className={form.control} rows={3} maxLength={1000} value={text} onChange={(e) => setText(e.target.value)} required />
            </label>
            <div className={page.buttons}><button type="submit" className={page.search} disabled={!text.trim()}>회의 시작</button></div>
          </>
        )}
      </form>

      {turn?.error && <Fail text={sendErrorText(turn.error)} retry={canRetry(turn) ? () => c.retry(turn) : undefined} />}
      {turn?.stalled && <Fail text="보고서가 늦어지고 있습니다. 회의가 아직 끝나지 않았습니다." retry={() => c.retry(turn)} action="계속 확인" />}
      {done && run!.status === "FAILED" && <Fail text={failureText(run!.failure)} retry={canRetry(turn!) ? () => c.retry(turn!) : undefined} action="다시 시작" />}
      {done && run!.status === "CANCELED" && <p className={form.notice}>회의를 취소했습니다.</p>}
      {turn && !turn.error && (
        <div className={styles.body}>
          <Members run={run} done={done} />
          {done && (run!.status === "SUCCEEDED" || run!.status === "PARTIALLY_SUCCEEDED") && <Report run={run!} />}
        </div>
      )}
      <p className={form.small}>AI 답은 틀릴 수 있습니다. 업무 처리는 관련 화면에서 직접 하세요. 질문과 답은 30일 뒤 지워집니다.</p>
    </>
  );
}

const Fail = ({ text, retry, action = "다시 시도" }: { text: string; retry?: () => void; action?: string }) => (
  <p className={form.alert} role="alert">{text} {retry && <button type="button" className={form.textLink} onClick={retry}>{action}</button>}</p>
);

function Members({ run, done }: { run?: AiRun; done: boolean }) {
  const l = childrenOf(run);
  if (l === null) return <p className={form.alert} role="alert">도우미의 상태를 읽지 못했습니다.</p>;
  if (l.length === 0) return done ? null : <p className={form.small} role="status">어느 도우미가 볼지 정하는 중…</p>;
  const started = l.filter((c) => !isSkipped(c)), ended = started.filter(isEnded).length, skipped = l.length - started.length, found = done ? readMeeting(run!.answer) : null;
  return (
    <SectionCard title="참여한 도우미">
      <p className={form.small} role="status" aria-live="polite">
        {started.length}개 가운데 {ended}개 끝남{skipped > 0 && ` · 참여하지 않음 ${skipped}개`}{!done && ended === started.length && started.length > 0 && " · 보고서를 모으는 중…"}
      </p>
      <ul className={styles.members}>{l.map((c) => <Member key={c.agentCd} c={c} read={readOf(c, found)} done={done} />)}</ul>
    </SectionCard>
  );
}

/** read: 자료를 읽지 않은 도우미의 글과 수는 확인된 결과로 읽히므로 보이지 않는다 (HX-32) */
function Member({ c, read, done }: { c: Child; read: Read | null; done: boolean }) {
  const id = `member-${c.agentCd}`, note = readNote(c, read, done), answer = (read === null || usable(read)) && wrote(c) && c.answer.text ? readAnswer({ ...c.answer, tables: c.answer.tables ?? [] }) : null;
  return (
    <li className={`${styles.member} ${isSkipped(c) ? styles.skipped : ""}`} aria-labelledby={id}>
      <h3 id={id}>{c.name} <span className={c.status === "FAILED" || read === "FAILED" || read === "NOT_READ" || read === "NO_BASIS" ? table.badgeStrong : table.badge}>{readLabel(c, read, done) ?? CHILD_STATUS[c.status]}</span></h3>
      {note && <p className={form.small}>{note}{read !== "EMPTY" && read !== "UNKNOWN" && " 문제가 없다는 뜻이 아닙니다."}</p>}
      {c.status === "NOT_PERMITTED" && <p className={form.small}>이 자료를 볼 권한이 없어 시작하지 않았습니다. 문제가 없다는 뜻이 아닙니다.</p>}
      {c.status === "NOT_AVAILABLE" && <p className={form.small}>이 도우미를 지금 쓸 수 없어 건너뛰었습니다. 문제가 없다는 뜻이 아닙니다.</p>}
      {/* 총괄이 나누며 쓴 질문(c.question)은 보이지 않는다: 자료를 읽기 전에 AI가 쓴 글이라 근거가 없다 (AI-142 B) */}
      {c.failure && <p className={form.alert}>{c.failure}</p>}
      {(c.elapsedMs !== null || c.costUsd !== null) && (
        <dl className={table.dl}>
          {c.elapsedMs !== null && <><dt>걸린 시간</dt><dd>{(c.elapsedMs / 1000).toFixed(1)}초</dd></>}
          {c.inputTokens !== null && c.outputTokens !== null && <><dt>토큰</dt><dd>입력 {c.inputTokens.toLocaleString("ko-KR")}, 출력 {c.outputTokens.toLocaleString("ko-KR")}</dd></>}
          {c.costUsd !== null && <><dt>비용</dt><dd>${c.costUsd.toFixed(4)}</dd></>}
        </dl>
      )}
      {answer && <details><summary>답과 근거</summary><AiAnswerView answer={answer} agentCd={c.agentCd} /></details>}
    </li>
  );
}

function Report({ run }: { run: AiRun }) {
  const answer = readAnswer(run.answer), found = readMeeting(run.answer), all = childrenOf(run) ?? [], missing = missingWith(run.missingParts ?? [], all, found);
  const told = all.filter((c) => c.answer.text && usable(readOf(c, found)) && wrote(c)), at = (c: Child) => { const i = found?.order.indexOf(c.agentCd) ?? -1; return i < 0 ? told.length : i; };
  const parts = [...told].sort((a, b) => at(a) - at(b));   // 총괄이 고른 차례. 고르지 않은 부분도 뒤에 남는다 (AI-142 B)
  if (!answer) return <p className={form.alert} role="alert">보고서의 형식이 잘못되어 보여 드릴 수 없습니다.</p>;
  return (
    <SectionCard title="종합 보고서">
      <div className={`${styles.body} ${styles.report}`}>
        {missing.length > 0 && <p className={form.notice} role="note"><strong>확인하지 못한 부분</strong> {missing.join(", ")}. 이 부분에 문제가 없다는 뜻이 아닙니다.</p>}
        <p className={styles.lead}><span className={table.badge}>{answer.fake ? "가짜 모델 답 · 시험용" : "AI가 고른 차례 · 글은 서버가 옮김"}</span> {answer.text}</p>
        {found?.asked?.matched === false && <p className={form.notice} role="note"><strong>조회 기간이 질문과 다릅니다</strong> 질문한 기간은 {found.asked.label} ({found.asked.from} ~ {found.asked.to})입니다. 아래 기준의 기간으로 읽으세요.</p>}
        {found?.systemCheck && <p className={form.small}><b>매일 검증</b> {systemCheckText(found.systemCheck).join(" · ")}{found.systemCheck.readAt && ` · ${shortDateTime(found.systemCheck.readAt)} 기준`}</p>}
        {parts.length > 0 && (
          <section>
            <h3>부분별 정리</h3>
            <ul className={styles.parts}>{parts.map((c) => <li key={c.agentCd}><span className={table.badge}>{c.name}{AI_BADGE[c.agentCd] && ` · ${AI_BADGE[c.agentCd]}`}</span> <span className={styles.lead}>{c.answer.text}</span>
              {(found?.basis ?? []).filter((b) => b.agent === c.name).map((b, i) => <p key={i} className={form.small}>근거: {[b.what, b.period, b.scope, b.readAt && `${shortDateTime(b.readAt)} 기준`, !b.whole && "일부만 읽음"].filter(Boolean).join(" · ")}</p>)}
            </li>)}</ul>
          </section>
        )}
        {found ? <Conflicts m={found} /> : all.some((c) => c.answer.text) && <p className={form.alert}>갈린 판단을 읽지 못했습니다.</p>}
        {answer.checkPoints.length > 0 && <section><h3>확인할 점</h3><ol>{answer.checkPoints.map((x, i) => <li key={i}>{x}</li>)}</ol></section>}
        {answer.links.length > 0 && <section><h3>확인할 화면</h3><ul>{answer.links.map((l) => <li key={l.path + l.label}><Link className={form.textLink} to={l.path}>{l.label}</Link></li>)}</ul></section>}
        {found && found.basis.length > 0 && <BasisTable l={found.basis} />}
      </div>
    </SectionCard>
  );
}

function Conflicts({ m }: { m: Meeting }) {
  const { data: me } = useMe();
  return (
    <section>
      <h3>판단이 갈린 상품 ({m.conflicts.length})</h3>
      {m.conflicts.length === 0 && <p className={form.small}>같은 품번이 나온 부분에서는 갈린 판단을 찾지 못했습니다. 모든 판단이 같다는 뜻이 아닙니다.</p>}
      <ol className={styles.conflicts}>
        {m.conflicts.map((c) => (
          <li key={c.styleNo + c.pair}>
            <h4>{c.styleNo} · {c.pair}</h4>
            <ul>{c.sides.map((s) => <li key={s.agent + s.fact}>{s.agent}: {s.fact}</li>)}</ul>
            <div className={page.rowTools}>
              {can(me, "INV_STOCK") && <Link className={form.textLink} to={`/stocks?styleNo=${c.styleNo}`}>재고 보기</Link>}
              {can(me, "PRD_PRICE_CHANGE") && <Link className={form.textLink} to={`/products/price-changes?styleNo=${c.styleNo}`}>가격 요청 보기</Link>}
              {can(me, "SYS_STAT_PRODUCT") && <Link className={form.textLink} to={`/stats/simulator?target=STYLE&styleNo=${c.styleNo}`}>시뮬레이터에서 계산</Link>}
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
      {differ && <p className={form.small}>부분마다 기간이나 담당 범위가 달라 숫자를 직접 견줄 수 없습니다.</p>}
      <div className={table.wrap}>
        <table className={table.table}>
          <thead><tr><th scope="col">부분</th><th scope="col">읽은 자료</th><th scope="col">기간</th><th scope="col">담당 범위</th><th scope="col">읽은 시각</th><th scope="col">다 읽었는지</th></tr></thead>
          <tbody>{l.map((b, i) => <tr key={i}><td className={table.nowrap}>{b.agent}</td><td>{b.what}</td><td className={table.nowrap}>{b.period ?? "-"}</td><td className={table.nowrap}>{b.scope ?? "-"}</td><td className={table.nowrap}>{b.readAt ? shortDateTime(b.readAt) : "-"}</td><td>{b.whole ? "예" : "일부만"}</td></tr>)}</tbody>
        </table>
      </div>
    </details>
  );
}
