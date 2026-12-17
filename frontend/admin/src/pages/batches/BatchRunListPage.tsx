import { Link, useNavigate } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Pagination } from "../../components/ui/Pagination";
import { SelectField } from "../../components/ui/DialogParts";
import { useSearchForm } from "../../lib/useSearchForm";
import { errorText } from "../../lib/errors";
import { num, shortDateTime } from "../../lib/format";
import { fetchJobs, fetchRuns, RUN_KEYS } from "../../lib/batches";
import { BATCH_RUN_STATUS, EXECUTION_TRIGGER, label } from "../../config/codes";
import { BatchTabs } from "./BatchTabs";
import { RunBadge } from "./BatchJobPage";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 관리자 14 배치 실행 이력 (설계 운영 ③ 12, BT-1 A·BT-13 A, 구현 IM-436 A). 조건·쪽은 주소, 기간을 비우면 서버 기본
export function BatchRunListPage() {
  const navigate = useNavigate();
  const sf = useSearchForm(RUN_KEYS, () => ({}));
  const { draft, query, set } = sf;
  const jobs = useQuery({ queryKey: ["batchJobs"], queryFn: fetchJobs });
  const { data, error, isFetching, refetch } = useQuery({ queryKey: ["batchRuns", query.toString()], queryFn: () => fetchRuns(query), placeholderData: keepPreviousData });
  const jobList = (jobs.data ?? []).map((j) => [j.jobCd, `${j.jobCd} ${j.jobNm}`] as const);
  return (
    <>
      <div className={styles.pageHead}><h1 className={styles.title}>배치</h1></div>
      <BatchTabs />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="실행 이력 검색">
        <div className={styles.filterRow}>
          <SelectField label="작업" value={draft.jobCd} onChange={(v) => set("jobCd", v)} list={jobList} empty="전체" />
          <SelectField label="결과" value={draft.status} onChange={(v) => set("status", v)} list={BATCH_RUN_STATUS} empty="전체" />
          <label className={form.field}>
            <span>시작 일자</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />~
              <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
            </span>
          </label>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
            <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
          </div>
        </div>
      </form>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {data && (
        <section aria-label="실행 이력 결과" aria-busy={isFetching}>
          <p className={styles.count}>실행 <b>{num(data.totalCnt)}</b>건</p>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead><tr><th>실행</th><th>작업</th><th>계기</th><th className={table.num}>차수</th><th>기준 일자</th><th>시작</th><th>끝</th><th>결과</th><th className={table.num}>대상·성공·실패·건너뜀</th></tr></thead>
              <tbody>
                {data.items.length === 0 && <tr><td colSpan={9} className={table.empty}>조건에 맞는 실행이 없습니다.</td></tr>}
                {data.items.map((r) => (
                  <tr key={r.batchRunId} className={table.clickable} onClick={() => navigate(`/batches/runs/${r.batchRunId}`)}>
                    <td><Link to={`/batches/runs/${r.batchRunId}`} onClick={(e) => e.stopPropagation()}>#{r.batchRunId}</Link></td>
                    <td className={table.nowrap}>{r.jobCd}</td>
                    <td className={table.nowrap}>{label(EXECUTION_TRIGGER, r.executionTriggerCd)}{r.executedByAdminNm ? ` · ${r.executedByAdminNm}` : ""}</td>
                    <td className={table.num}>{r.attemptSn}</td>
                    <td className={table.nowrap}>{r.baseDt ?? "-"}</td>
                    <td className={table.nowrap}>{shortDateTime(r.startedAt)}</td>
                    <td className={table.nowrap}>{shortDateTime(r.endedAt)}</td>
                    <td><RunBadge status={r.batchRunStatusCd} /></td>
                    <td className={table.num}>{r.targetCnt} · {r.successCnt} · {r.failureCnt} · {r.skipCnt}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} sizes={[50, 100]} onPage={(p) => sf.go({ page: String(p) })} onSize={(s) => sf.go({ size: String(s), page: "1" })} />
        </section>
      )}
    </>
  );
}
