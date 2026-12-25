import { Link } from "react-router";
import { AREAS, handling, nameOf, severity, target, type Finding } from "../../lib/designReview";
import { shortDateTime } from "../../lib/format";
import table from "../../components/ui/Table.module.css";
import { FoundByBadge, ResultBadge, ReviewTable } from "./ReviewFrame";

/** 결함 목록 (화면 2, 3, 4가 함께 씀). 줄을 고르면 결함 화면에서 상세를 연다 */
export function FindingTable({ label, list, hrefOf, selectedId, empty }: { label: string; list: Finding[]; hrefOf: (f: Finding) => string; selectedId?: string | null; empty?: string }) {
  return (
    <ReviewTable label={label} head={["무엇", "어디", "영역", "결과", "찾은 쪽", "심한 정도", "처리", "처음 찾은 때"]} empty={empty}>
      {list.map((f) => <tr key={f.id} aria-current={f.id === selectedId ? "true" : undefined}>
        <td><Link to={hrefOf(f)}>{f.item}</Link></td><td><code>{target(f)}</code></td><td>{nameOf(AREAS, f.area)}</td><td><ResultBadge r={f.result} /></td><td><FoundByBadge f={f.foundBy} /></td>
        <td>{severity(f)}</td><td>{handling(f)}</td><td className={table.nowrap}>{f.firstFoundAt ? shortDateTime(f.firstFoundAt) : "기록 없음"}</td>
      </tr>)}
    </ReviewTable>
  );
}
