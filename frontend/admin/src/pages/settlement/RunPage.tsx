import { useState } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { Pagination } from "../../components/ui/Pagination";
import { label, RECONCILIATION_KIND, SETTLEMENT_RUN_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, num, shortDateTime, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { fetchRuns, RUN_KEYS, startRun } from "../../lib/settlementRecon";
import { useSafeAction } from "../../lib/useSafeAction";
import { useSearchForm } from "../../lib/useSearchForm";
import { ReconTabs } from "./ReconTabs";
import { DataTable, EmptyRow, NotReady, SourceNote } from "./SettlementParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 대사 실행 기록 (4차 정산, 30번). 같은 대상을 다시 돌리면 차수가 늘고 앞 실행은 지우지 않는다.
const HEADS = [["종류"], ["상대"], ["기간"], ["차수", true], ["우리", true], ["상대 자료", true], ["차이", true], ["실행"], ["상태"]] as const;
const both = (cnt?: number | null, amt?: number | null) => (cnt == null ? "-" : `${num(cnt)}건, ${won(amt)}`);

export function RunPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(RUN_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const [open, setOpen] = useState(false);
  const [notice, setNotice] = useState("");
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["settlementRuns", query.toString()], queryFn: () => fetchRuns(query), placeholderData: keepPreviousData });
  return (
    <>
      <h1 className={styles.title}>대사</h1>
      <ReconTabs />
      {data && <SourceNote data={data} />}
      <form className={styles.filters} aria-label="대사 실행 검색" onSubmit={sf.submit(refetch)}>
        <SelectField label="대사 종류" value={draft.kind} onChange={(v) => set("kind", v)} empty="전체" list={RECONCILIATION_KIND} />
        <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} empty="전체" list={SETTLEMENT_RUN_STATUS} />
        <label className={form.field}><span>대사 기간 시작</span><input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} /></label>
        <label className={form.field}><span>대사 기간 끝</span><input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} /></label>
        <div className={styles.buttons}><button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button><button type="button" className={styles.reset} onClick={sf.reset}>초기화</button></div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {!data ? <NotReady loading={isLoading} error={error} retry={() => void refetch()} /> : (
        <>
          {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
          <div className={styles.countRow}>
            <p className={styles.count}>목록 <span>{num(data.totalCnt)}</span>건</p>
            {can(me, "SCM_SETTLEMENT_RECONCILIATION", "WRITE") && <button type="button" className={styles.tool} onClick={() => { setNotice(""); setOpen(true); }}>대사 실행</button>}
          </div>
          <DataTable label="대사 실행 목록" heads={HEADS}>
            {data.items.length === 0 ? <EmptyRow cols={HEADS.length}>실행한 대사가 없습니다.</EmptyRow> : data.items.map((r) => (
              <tr key={r.settlementRunId}>
                <th scope="row" className={table.nowrap}>{label(RECONCILIATION_KIND, r.reconciliationKindCd)}</th><td className={table.nowrap}>{r.vendorNm ?? "-"}</td><td className={table.nowrap}>{date(r.periodStartDt)} ~ {date(r.periodEndDt)}</td><td className={table.num}>{num(r.runSn)}</td>
                <td className={table.num}>{both(r.ourCnt, r.ourAmt)}</td><td className={table.num}>{both(r.counterpartCnt, r.counterpartAmt)}</td><td className={table.num}>{r.settlementRunStatusCd === "COMPLETED" ? both(r.differenceCnt, r.differenceAmt) : "-"}</td>
                <td className={table.nowrap}>{shortDateTime(r.startedAt)} {r.executedByAdminNm ?? "배치"}</td>
                <td className={table.nowrap}><span className={r.settlementRunStatusCd === "FAILED" ? table.badgeStrong : table.badge}>{label(SETTLEMENT_RUN_STATUS, r.settlementRunStatusCd)}</span>{r.superseded && " 다시 돌림"}</td>
              </tr>
            ))}
          </DataTable>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
        </>
      )}
      {open && <RunDialog onClose={() => setOpen(false)} onDone={() => { setOpen(false); setNotice("대사를 시작했습니다. 끝나면 이 목록의 상태가 바뀝니다."); }} />}
    </>
  );
}

function RunDialog({ onClose, onDone }: { onClose: () => void; onDone: () => void }) {
  const [kind, setKind] = useState(""), [start, setStart] = useState(""), [end, setEnd] = useState("");
  const m = useSafeAction(["settlementRuns", "settlementDifferences"], () => startRun({ reconciliationKindCd: kind, periodStartDt: start, periodEndDt: end }), onDone);
  return (
    <FormDialog id="settlement-run" title="대사 실행" okText="실행" ok={!!kind && !!start && !!end && start <= end} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p className={form.notice}>같은 기간을 다시 돌려도 앞 실행은 남습니다. 이미 찾은 차이는 새로 만들지 않고 횟수만 늘립니다.</p>
      <SelectField label="대사 종류" value={kind} onChange={setKind} empty="고르세요" list={RECONCILIATION_KIND} />
      <label className={form.field}><span>기간 시작</span><input type="date" className={form.control} value={start} onChange={(e) => setStart(e.target.value)} /></label>
      <label className={form.field}><span>기간 끝</span><input type="date" className={form.control} value={end} onChange={(e) => setEnd(e.target.value)} /></label>
    </FormDialog>
  );
}
