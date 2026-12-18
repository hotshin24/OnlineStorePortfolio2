import table from "./Table.module.css";
import styles from "./Loading.module.css";

// 관리자 앱 공용 불러오는 중 표시 (관리자 18, IM-755 A): 쪽마다 따로 쓰던 "불러오는 중…" 글자를 하나로.
// role="status"라 화면 읽기 프로그램에도 알린다. 글 줄 안(표 빈 칸·설명 글자)에서는 inline으로 span을 쓴다.
export function Loading({ inline = false }: { inline?: boolean }) {
  return inline ? (
    <span role="status">불러오는 중…</span>
  ) : (
    <p className={styles.loading} role="status">
      불러오는 중…
    </p>
  );
}

/** 표 본문의 불러오는 중 한 줄 (공용 Table.module.css .empty 칸) */
export function LoadingRow({ cols }: { cols: number }) {
  return (
    <tr>
      <td colSpan={cols} className={table.empty} role="status">
        불러오는 중…
      </td>
    </tr>
  );
}
