import table from "./Table.module.css";
import styles from "./JsonView.module.css";

// JSON 칸 보기 (새 공용, 관리자 14 배치, IM-718 A): 맨 위 단계가 객체면 키 → 값 표(안쪽은 들여 쓴 원문), 아니면 원문.
// fold면 접어 두고 펼쳐 보임(실패 건). 읽을 수 없는 글은 그대로.

function parse(text: string): { ok: true; v: unknown } | { ok: false } {
  try {
    return { ok: true, v: JSON.parse(text) };
  } catch {
    return { ok: false };
  }
}

const pretty = (v: unknown) => (typeof v === "string" ? v : JSON.stringify(v, null, 2));

export function JsonView({ text, fold, label }: { text: string | null | undefined; fold?: boolean; label?: string }) {
  if (!text) return <p className={table.empty}>없음</p>;
  const p = parse(text);
  const body = !p.ok ? (
    <pre className={styles.raw}>{text}</pre>
  ) : p.v !== null && typeof p.v === "object" && !Array.isArray(p.v) ? (
    <table className={table.table}>
      <tbody>
        {Object.entries(p.v as Record<string, unknown>).map(([k, v]) => (
          <tr key={k}>
            <th scope="row" className={table.nowrap}>{k}</th>
            <td>{v !== null && typeof v === "object" ? <pre className={styles.raw}>{pretty(v)}</pre> : String(v)}</td>
          </tr>
        ))}
      </tbody>
    </table>
  ) : (
    <pre className={styles.raw}>{pretty(p.v)}</pre>
  );
  if (!fold) return body;
  const n = p.ok && Array.isArray(p.v) ? `${p.v.length}건` : "";
  return (
    <details className={styles.fold}>
      <summary>{label ?? "원문"} {n} 펼치기</summary>
      {body}
    </details>
  );
}
