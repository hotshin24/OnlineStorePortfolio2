import { Link } from "react-router";
import { useState } from "react";
import { AI_BADGE } from "../../config/codes";
import { cellText, keepTogether, type AiAnswer, type AiDraft, type AiExecution } from "../../lib/aiRun";
import form from "../ui/Form.module.css";
import table from "../ui/Table.module.css";
import styles from "./Ai.module.css";

// AI 답 한 개 (IM-1003 A). 모두 글자로만 그린다: HTML·모델이 쓴 주소는 링크가 되지 않고, 링크는 서버가 준 사이트 안 경로뿐이다.
/** 초안을 넣을 편집 창. put은 저장하지 않고 창을 채워 열기만 한다. filled: 이미 적어 둔 글이 있는 칸인지 */
export type DraftTarget = { put: (field: string, value: string) => void; filled: (field: string) => boolean };

/** 테스트 모델은 외부 AI를 호출하지 않는다는 안내를 이름 곁에 늘 둔다 (용어-1 A) */
export const FAKE = "테스트 모델 답 · 외부 AI를 호출하지 않는 시험용 응답";

export function AiAnswerView({ answer, missing, drafts, agentCd, asOf }: { /** 언제의 자료로 쓴 답인지. 때를 따로 적는 자리(회의실)에서는 주지 않는다 */ asOf?: string | null; answer: AiAnswer; missing?: string[] | null; drafts?: DraftTarget; agentCd?: string }) {
  const own = agentCd ? AI_BADGE[agentCd] : undefined;
  return (
    <article className={styles.answer} aria-label="AI 답">
      <span className={styles.badge}>{own ? own + (answer.fake ? ` · ${FAKE}` : "") : answer.fake ? FAKE : "AI 제안 · 확정 전"}</span>
      {asOf && <p className={form.small}>{asOf}</p>}
      {answer.execution && <Execution e={answer.execution} />}
      {answer.text && <p>{answer.text}</p>}
      <AnswerTables tables={answer.tables} />
      {answer.drafts.length > 0 && <p className={form.notice}>확인할 말은 정해 둔 낱말로 찾아 빠지는 것이 있습니다. 알림이 없어도 소재, 제조국, 기능을 상품 정보와 직접 맞춰 본 뒤 저장해 주세요.</p>}
      {answer.drafts.length > 0 && (
        <dl className={styles.draft}>
          {answer.drafts.map((d) => (
            <div key={d.field}>
              <dt>{d.label}</dt>
              <dd>
                {d.value}
                {!!d.toCheck?.length && <p className={form.notice}><b>확인 필요:</b> {d.toCheck.join(", ")}. 등록된 상품 정보에서 근거를 찾지 못했습니다.</p>}
                {drafts && <PutDraft draft={d} target={drafts} />}
              </dd>
            </div>
          ))}
        </dl>
      )}
      {answer.checkPoints.length > 0 && <><h3>확인할 곳</h3><ul>{answer.checkPoints.map((c, i) => <li key={i}>{c}</li>)}</ul></>}
      {!!missing?.length && <><h3>답하지 못한 부분</h3><ul>{missing.map((c, i) => <li key={i}>{c}</li>)}</ul></>}
      {answer.links.length > 0 && <><h3>관련 화면</h3><ul>{answer.links.map((l) => <li key={l.path + l.label}><Link to={l.path}>{l.label}</Link></li>)}</ul></>}
      {answer.sources.length > 0 && (
        <details className={styles.sources}>
          <summary>출처 {answer.sources.length}개</summary>
          <ul>{answer.sources.map((s, i) => <li key={i}>{s.path ? <Link to={s.path}>{s.label}</Link> : s.label}{s.readAt && ` · ${s.readAt.replace("T", " ").slice(0, 16)} 기준`}</li>)}</ul>
        </details>
      )}
    </article>
  );
}

/** 답의 표. 회의실의 보고서는 앞의 몇 줄만 보인다 (max) */
export function AnswerTables({ tables, max = Infinity }: { tables: AiAnswer["tables"]; max?: number }) {
  return (
    <>
      {tables.map((t, i) => (
        <div key={i} className={table.wrap}>
          <table className={table.table} aria-label={t.title ? undefined : `답의 표 ${i + 1}`}>
            {t.title && <caption>{t.title}</caption>}
            <thead><tr>{t.columns.map((c, j) => <th key={j}>{c}</th>)}{t.rowPaths && <th scope="col">화면</th>}</tr></thead>
            <tbody>
              {t.rows.length === 0 && <tr><td colSpan={t.columns.length + (t.rowPaths ? 1 : 0)} className={table.empty}>결과가 없습니다.</td></tr>}
              {t.rows.slice(0, max).map((r, j) => <tr key={j}>{r.map((c, k) => { const v = cellText(c, "예", "아니오"); return <td key={k} className={keepTogether(v) ? table.nowrap : undefined}>{v}</td>; })}{t.rowPaths && <td className={table.nowrap}>{t.rowPaths[j] ? <Link to={t.rowPaths[j]} aria-label={`${r[0]} 상세 보기`}>상세</Link> : "-"}</td>}</tr>)}
            </tbody>
          </table>
          {t.rows.length > max && <p className={form.small}>앞의 {max}줄만 보입니다. 모두 {t.rows.length}줄은 위의 도우미 카드에 있습니다.</p>}
        </div>
      ))}
    </>
  );
}

/** 서버가 적은 실행 상태: AI의 글과 따로 두어, 글이 무엇이라고 하든 바뀐 것이 없음을 보인다 */
export function Execution({ e }: { e: AiExecution }) {
  return (
    <div className={form.notice} role="note" aria-label="실행 상태">
      <strong>실행 상태</strong> {e.text}
      {e.records.length > 0 && <ul>{e.records.map((r) => <li key={r.what + r.status}>{r.state === "COMPLETED" ? "끝난 기록" : "결정 기다림"}: {r.path ? <Link to={r.path}>{r.what}</Link> : r.what} · {r.status}</li>)}</ul>}
    </div>
  );
}

/** "이 칸에 넣기". 적어 둔 글이 있으면 바꾸기 전에 한 번 묻는다 */
function PutDraft({ draft: d, target }: { draft: AiDraft; target: DraftTarget }) {
  const [asking, setAsking] = useState(false);
  const link = (text: string, onClick: () => void) => <button type="button" className={form.textLink} onClick={onClick}>{text}</button>;
  if (!asking) return <div>{link("이 칸에 넣기", () => (target.filled(d.field) ? setAsking(true) : target.put(d.field, d.value)))}</div>;
  return (
    <div role="status">
      이미 적어 둔 글이 있습니다. 편집 창에서 바꿔 넣을까요? {link("바꿔 넣기", () => (setAsking(false), target.put(d.field, d.value)))} {link("그만두기", () => setAsking(false))}
    </div>
  );
}
