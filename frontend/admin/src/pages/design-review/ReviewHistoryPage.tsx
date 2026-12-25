import { commit8, useReview, type HistoryView, type Result } from "../../lib/designReview";
import { shortDateTime } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import page from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import { Cnt, ReviewFrame, ReviewTable } from "./ReviewFrame";

/** 재검증의 결과. 검사하지 못한 것을 고쳐졌다고 적지 않는다 */
const RECHECK: Record<Result, string> = { MATCH: "고쳐짐", KNOWN: "알고 두기로 함", MISMATCH: "아직 다름", ERROR: "검사가 돌지 못함", NOT_CHECKED: "검사하지 않음" };

/** 검토 이력과 재검증 결과 (6) */
export function ReviewHistoryPage() {
  const q = useReview<HistoryView>("history");
  const d = q.data;
  return (
    <ReviewFrame screen="HISTORY" q={q}>
      {d && <>
        <section className={page.block} aria-labelledby="his-run"><h2 id="his-run">검토한 기록</h2>
          <p className={form.small}>검사 규칙이 바뀐 때에는 수를 그대로 견줄 수 없습니다. 새 것이 위입니다.</p>
          <ReviewTable label="검토한 기록" head={["때", "기준 커밋", "검사 판", "다름", "새로 생김", "없어짐", "돌지 못함", "검사하지 않음"]}>
            {d.runs.map((r, i) => <tr key={r.runId}><td className={table.nowrap}>{shortDateTime(r.endedAt)}</td><td><code>{commit8(r.commit)}</code></td>
              <td><code>{r.checkVersion}</code>{d.runs[i + 1] && d.runs[i + 1].checkVersion !== r.checkVersion && <> <span className={table.badge}>검사 규칙이 바뀜</span></>}</td>
              <td><Cnt n={r.counts.MISMATCH} /></td><td><Cnt n={r.newCnt} /></td><td><Cnt n={r.goneCnt} /></td><td><Cnt n={r.counts.ERROR} /></td><td><Cnt n={r.counts.NOT_CHECKED} /></td></tr>)}
          </ReviewTable>
        </section>
        <section className={page.block} aria-labelledby="his-re"><h2 id="his-re">재검증</h2>
          <ReviewTable label="재검증 기록" head={["결함", "표", "고친 커밋", "재검증한 커밋", "결과", "때"]} empty="재검증한 기록이 없습니다.">
            {d.rechecks.map((r, i) => <tr key={i}><td>{r.item}</td><td>{r.table ? <code>{r.table}</code> : "-"}</td><td>{r.fixedCommit ? <code>{commit8(r.fixedCommit)}</code> : "기록 없음"}</td><td><code>{commit8(r.recheckedCommit)}</code></td>
              <td><span className={r.result === "MISMATCH" || r.result === "ERROR" ? table.badgeStrong : table.badge}>{RECHECK[r.result]}</span></td><td className={table.nowrap}>{shortDateTime(r.at)}</td></tr>)}
          </ReviewTable>
        </section>
      </>}
    </ReviewFrame>
  );
}
