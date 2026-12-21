import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { useSearchForm } from "../../lib/useSearchForm";
import { errorText } from "../../lib/errors";
import { fetchReconRuns, RECON_KEYS } from "../../lib/stocks";
import { date, dateTime, num } from "../../lib/format";
import { label, RECON_OUTCOME, RECON_RUN_STATUS, RECON_TYPE_P1 } from "../../config/codes";
import { StockTabs } from "./StockTabs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 05 재고 대사 실행 목록 (설계 관리자_재고_화면.pdf ㉒, 구현 IM-582 A). 매일 01:00 배치가 전날 기준으로 비교한다. 최근 500행.
export function ReconRunListPage() {
  const sf = useSearchForm(RECON_KEYS, () => ({}));
  const { draft, query, set } = sf;
  const { data, error, isFetching, refetch } = useQuery({
    queryKey: ["stockReconRuns", query.toString()],
    queryFn: () => fetchReconRuns(query),
    placeholderData: keepPreviousData,
  });
  return (
    <>
      <h1 className={styles.title}>재고</h1>
      <StockTabs />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="대사 실행 검색">
        <div className={styles.filterRow}>
          <SelectField label="유형" value={draft.type} onChange={(v) => set("type", v)} list={RECON_TYPE_P1} empty="전체" />
          <label className={form.field}>
            <span>기준일</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />
              ~
              <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
            </span>
          </label>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={isFetching}>
              {isFetching ? "검색 중…" : "검색"}
            </button>
            <button type="button" className={styles.reset} onClick={sf.reset}>
              초기화
            </button>
          </div>
        </div>
      </form>
      {error && (
        <p className={form.alert} role="alert">
          {errorText(error)}
        </p>
      )}
      {data && (
        <section aria-label="대사 실행 목록 결과" aria-busy={isFetching}>
          <p className={styles.count}>
            목록 <b>{num(data.length)}</b>건 {data.length === 500 && <span>최근 500건까지만 보입니다</span>}
          </p>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>기준일</th>
                  <th>유형</th>
                  <th>상태</th>
                  <th>결과</th>
                  <th className={table.num}>비교</th>
                  <th className={table.num}>차이</th>
                  <th className={table.num}>새 예외</th>
                  <th>시작 → 끝</th>
                </tr>
              </thead>
              <tbody>
                {data.length === 0 && (
                  <tr>
                    <td colSpan={8} className={table.empty}>
                      대사 실행 기록이 없습니다.
                    </td>
                  </tr>
                )}
                {data.map((r) => (
                  <tr key={r.reconciliationRunId}>
                    <td className={table.nowrap}>{date(r.reconciliationDt)}</td>
                    <td className={table.nowrap}>{label(RECON_TYPE_P1, r.reconciliationTypeCd)}</td>
                    <td>
                      {label(RECON_RUN_STATUS, r.reconciliationRunStatusCd)}
                      {r.failureCn && <div className={styles.muted}>{r.failureCn}</div>}
                    </td>
                    <td>{r.runOutcomeCd === "DIFFERENCE_FOUND" ? <span className={table.badgeStrong}>차이 발견</span> : label(RECON_OUTCOME, r.runOutcomeCd)}</td>
                    <td className={table.num}>{num(r.actualComparisonCnt)}</td>
                    <td className={table.num}>{num(r.differenceCnt)}</td>
                    <td className={table.num}>{num(r.newExceptionCnt)}</td>
                    <td className={table.nowrap}>
                      {dateTime(r.startedAt)} → {dateTime(r.endedAt)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <p className={form.small}>차이가 나면 재고 예외(확인 중)로 올라갑니다. 다시 실행은 배치 메뉴에서 합니다.</p>
        </section>
      )}
    </>
  );
}
