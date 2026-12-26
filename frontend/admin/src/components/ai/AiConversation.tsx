import { useEffect, useRef, useState, type KeyboardEvent } from "react";
import { aiApi, canRetry, examplesOf, failureText, sendErrorText, type AiAgent } from "../../lib/ai";
import { isDone, readAnswer, useAiConversation, type AiAnswer, type AiContext, type AiTurn } from "../../lib/aiRun";
import { shortDateTime } from "../../lib/format";
import { AiAnswerView, type DraftTarget } from "./AiAnswerView";
import form from "../ui/Form.module.css";
import page from "../ui/Page.module.css";
import styles from "./Ai.module.css";

const MAX_QUESTION = 1000;

/** 대화 하나 (패널·업무 카드·설계 문서 쪽이 함께 씀). 도우미나 대상이 바뀌면 key로 새로 만든다 */
export function AiConversation({ agent, context, examples, drafts, ask }: {
  agent: AiAgent; context?: AiContext; examples?: string[]; drafts?: DraftTarget;
  /** 사람이 누른 단추가 정한 첫 질문. 앞 대화가 없을 때 한 번만 묻는다 */
  ask?: string;
}) {
  const c = useAiConversation(aiApi, agent.agentCd, `${agent.agentCd}.${context?.screenCd ?? ""}.${context?.targetNo ?? ""}`);
  const [text, setText] = useState("");
  const samples = examples ?? examplesOf(agent);

  const asked = useRef(false);
  useEffect(() => {
    if (!ask || asked.current || c.turns.length > 0) return;
    asked.current = true;
    c.ask(ask, context);
  });

  function submit() {
    if (!text.trim() || c.busy) return;
    c.ask(text, context);
    setText("");
  }
  function onKeyDown(e: KeyboardEvent) {
    // Enter로 보내고 Shift+Enter로 줄을 바꾼다. 한글 조합 중의 Enter는 보내지 않는다
    if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
      e.preventDefault();
      submit();
    }
  }

  return (
    <section className={styles.conversation} aria-label={`${agent.agentNm} 대화`}>
      {c.turns.length === 0 && samples.length > 0 && (
        <ul className={styles.examples} aria-label="예시 질문">
          {samples.map((q) => <li key={q}><button type="button" className={page.toolSmall} onClick={() => c.ask(q, context)}>{q}</button></li>)}
        </ul>
      )}
      <div role="log" aria-label="질문과 답">
        <ol className={styles.turns}>
        {c.turns.map((t) => (
          <li key={t.key}>
            {t.fresh && <p className={styles.state}>앞 대화가 끝나 새 대화로 물었습니다. 앞 질문의 내용은 이어지지 않습니다.</p>}
            <p className={styles.question}>{t.question || "(질문을 불러오는 중)"}</p>
            <TurnState turn={t} busy={c.busy} onRetry={() => c.retry(t)} onCancel={c.cancel} drafts={drafts} agentCd={agent.agentCd} />
          </li>
        ))}
      </ol>
      </div>
      <form className={styles.ask} onSubmit={(e) => (e.preventDefault(), submit())}>
        <label className={form.field}>
          <span>질문</span>
          <textarea className={form.control} rows={3} maxLength={MAX_QUESTION} value={text} onChange={(e) => setText(e.target.value)} onKeyDown={onKeyDown} />
        </label>
        <div className={page.rowTools}>
          {c.turns.length > 0 && <button type="button" className={page.toolSmall} disabled={c.busy} onClick={c.reset}>새 대화</button>}
          <button type="submit" className={page.search} disabled={c.busy || !text.trim()}>{c.busy ? "답하는 중…" : "보내기"}</button>
        </div>
      </form>
      <p className={form.small}>AI 답은 틀릴 수 있습니다. 업무 처리는 관련 화면에서 직접 확인하고 저장하세요. 질문과 답, 답의 근거는 30일 뒤 지워집니다.</p>
    </section>
  );
}

/** 답이 남아 있는 동안 요청이나 상품 글이 바뀔 수 있어, 언제의 자료인지 늘 보인다 (HX-54). 조회한 때를 서버가 주지 않았으면 답이 끝난 때 */
function asOfText(a: AiAnswer, finishedAt?: string): string | null {
  const at = a.sources.flatMap((s) => (s.readAt ? [s.readAt] : [])).sort(), from = shortDateTime(at[0]), to = shortDateTime(at.at(-1));
  if (!at.length) return finishedAt ? `${shortDateTime(finishedAt)}에 답했습니다. 그 뒤에 바뀐 내용은 들어 있지 않습니다.` : null;
  return `${from === to ? `${from}에` : `${from}부터 ${to} 사이에`} 조회한 자료로 답했습니다. 그 뒤에 바뀐 내용은 들어 있지 않습니다.`;
}

function TurnState({ turn: t, busy, onRetry, onCancel, drafts, agentCd }: {
  turn: AiTurn; busy: boolean; onRetry: () => void; onCancel: () => void; drafts?: DraftTarget; agentCd: string;
}) {
  const fail = (text: string, action = "다시 시도") => (
    <p className={form.alert} role="alert">
      {text} {canRetry(t) && <button type="button" className={form.textLink} disabled={busy} onClick={onRetry}>{action}</button>}
    </p>
  );
  if (t.error) return fail(sendErrorText(t.error));
  if (t.stalled) return fail("답이 늦어지고 있습니다. 실행이 아직 끝나지 않았습니다.", "계속 확인");
  const r = t.run;
  if (r && isDone(r)) {
    if (r.failure?.code === "NOT_PERMITTED" || r.failure?.code === "CHAT_CLOSED") return fail(r.failure.message ?? "이 답을 볼 수 없습니다.");
    if (r.status === "FAILED") return fail(failureText(r.failure), "다시 묻기");
    if (r.status === "CANCELED") return <p className={form.small}>취소했습니다. <button type="button" className={form.textLink} disabled={busy} onClick={onRetry}>다시 묻기</button></p>;
    const answer = readAnswer(r.answer);
    if (!answer) return fail("답의 형식이 잘못되어 보여 드릴 수 없습니다.", "다시 묻기");
    return <AiAnswerView answer={answer} missing={r.status === "PARTIALLY_SUCCEEDED" ? (r.missingParts?.length ? r.missingParts : ["일부 자료를 읽지 못했습니다."]) : null} drafts={drafts} agentCd={agentCd} asOf={asOfText(answer, r.finishedAt)} />;
  }
  const step = r?.progress?.step;
  const cnt = r?.progress?.toolCallCnt ?? 0;
  return (
    <div className={styles.state} role="status">
      <span>{t.canceling ? "취소하는 중…" : !r ? "질문을 보내는 중…" : r.status === "ACCEPTED" ? "차례를 기다리는 중…" : `${step ?? "답을 만드는 중"}…${cnt ? ` (자료 ${cnt}번 조회)` : ""}`}</span>
      {t.runNo && !t.canceling && <button type="button" className={page.toolSmall} onClick={onCancel}>취소</button>}
    </div>
  );
}
