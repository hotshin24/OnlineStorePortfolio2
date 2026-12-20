import { Link } from "react-router";
import { num } from "../../lib/format";
import styles from "./TodoGrid.module.css";

// 할 일 칸 (새 공용, 관리자 33 IM-951~IM-953): 홈 "오늘의 할 일" 칸을 옮김. 칸마다 이름·건수, 누르면 그 조건 목록, 0이면 흐리게.
// 목록 조건이 없는 숫자는 링크 없이 보인다.
// text를 주면 건수 대신 그 글자(예: 다음 기한 날짜), late면 기한 지남 강조(굵은 테두리 + "기한 지남" 글자, 색만으로 구분하지 않음)
export type TodoCell = { key: string; label: string; count: number; to?: string; note?: string; text?: string; late?: boolean };

export function TodoGrid({ cells, label }: { cells: TodoCell[]; label: string }) {
  return (
    <ul className={styles.cells} aria-label={label}>
      {cells.map((c) => {
        const body = (
          <>
            {c.label}
            <b className={c.text !== undefined ? styles.textVal : undefined}>{c.text ?? num(c.count)}</b>
            {c.note && <small>{c.note}</small>}
          </>
        );
        return (
          <li key={c.key} className={c.late ? styles.late : c.text === undefined && c.count === 0 ? styles.zero : undefined}>
            {c.to ? <Link to={c.to}>{body}</Link> : <span>{body}</span>}
          </li>
        );
      })}
    </ul>
  );
}
