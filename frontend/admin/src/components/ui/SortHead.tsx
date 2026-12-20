// 정렬 머리칸 (새 공용, 관리자 28 IM-935 B): 눌러 오름·내림을 바꾸는 표 머리. 처음 방향은 쓰는 쪽이 정함(날짜 표는 최신이 위).
// 접근성: th에 aria-sort, 버튼 이름에 지금 방향.
import table from "./Table.module.css";

export type SortDir = "asc" | "desc";

export function SortHead({ label, dir, onToggle }: { label: string; dir: SortDir; onToggle: () => void }) {
  return (
    <th aria-sort={dir === "asc" ? "ascending" : "descending"}>
      <button type="button" className={table.sortHead} onClick={onToggle}
        aria-label={`${label}, ${dir === "asc" ? "오래된 순" : "최신 순"} (눌러 바꾸기)`}>
        {label} <span aria-hidden="true">{dir === "asc" ? "▴" : "▾"}</span>
      </button>
    </th>
  );
}
