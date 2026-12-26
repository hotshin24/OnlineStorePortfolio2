import type { TestStep } from "../../lib/aiAdmin";
import { shortDateTime } from "../../lib/format";
import table from "../../components/ui/Table.module.css";

/** 가상 고객의 행동 이력 (시험 상세와 쇼핑 대회가 같이 씀) */
export function StepsTable({ steps }: { steps: TestStep[] }) {
  return (
    <div className={table.wrap}>
      <table className={table.table}>
        <thead><tr><th className={table.num}>단계</th><th>시각</th><th>본 화면</th><th>한 행동</th><th>까닭 (AI가 말한 것)</th><th>결과</th><th className={table.num}>걸린 시간</th></tr></thead>
        <tbody>
          {steps.length === 0 && <tr><td colSpan={7} className={table.empty}>아직 기록된 행동이 없습니다.</td></tr>}
          {steps.map((s) => (
            <tr key={s.stepNo}><td className={table.num}>{s.stepNo}</td><td className={table.nowrap}>{shortDateTime(s.at)}</td><td>{s.path}</td><td>{s.action}</td><td>{s.reason ?? "-"}</td>
              <td>{s.error ? <span className={table.badgeStrong}>오류: {s.error}</span> : s.result ?? "-"}</td><td className={table.num}>{s.elapsedMs === null ? "-" : `${(s.elapsedMs / 1000).toFixed(1)}초`}</td></tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
