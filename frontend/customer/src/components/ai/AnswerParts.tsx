import Link from "next/link";
import { cellText, keepTogether, type AiAnswer } from "@/lib/aiRun";
import styles from "./Ai.module.css";

// 답의 공통 조각: 표, 확인할 것·링크·출처. 보통 답(AiConversation)과 상품 찾기 답(FindAnswer)이 함께 쓴다. 답은 글자로만 그린다

export function AnswerTables({ answer: a }: { answer: AiAnswer }) {
  return (
    <>
      {a.tables.map((t, i) => (
        <div key={i} className={styles.tableWrap}>
          <table className={styles.table} aria-label={t.title ?? `Table ${i + 1}`}>
            <thead>
              <tr>
                {t.columns.map((h, j) => (
                  <th key={j} scope="col">
                    {h}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody>
              {t.rows.map((r, j) => (
                <tr key={j}>
                  {r.map((c, k) => {
                    const v = cellText(c, "Yes", "No");
                    return (
                      <td key={k} className={keepTogether(v) ? styles.nowrap : undefined}>
                        {v}
                      </td>
                    );
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ))}
    </>
  );
}

export function AnswerNotes({ answer: a, partial, ko = false }: { answer: AiAnswer; partial: boolean; ko?: boolean }) {
  return (
    <>
      {a.checkPoints.length > 0 && (
        <ul>
          {a.checkPoints.map((p, i) => (
            <li key={i}>{p}</li>
          ))}
        </ul>
      )}
      {!partial && a.execution && <p role="note">{a.execution.text}</p>}
      {partial && <p>{ko ? "확인하지 못한 것이 있어 답이 모자랄 수 있어요." : "Some information couldn't be checked, so this answer may be incomplete."}</p>}
      {a.links.length > 0 && (
        <ul>
          {a.links.map((l) => (
            <li key={l.path + l.label}>
              <Link href={l.path}>{l.label}</Link>
            </li>
          ))}
        </ul>
      )}
      {a.sources.length > 0 && (
        <details className={styles.sources}>
          <summary>
            {a.sources.length} source{a.sources.length > 1 ? "s" : ""}
          </summary>
          <ul>
            {a.sources.map((s, i) => (
              <li key={i}>{s.path ? <Link href={s.path}>{s.label}</Link> : s.label}</li>
            ))}
          </ul>
        </details>
      )}
    </>
  );
}
