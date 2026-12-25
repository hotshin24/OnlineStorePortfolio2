import { useState } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { DIFFERENCE_STATUS, DIFFERENCE_TYPE, label, RECONCILIATION_KIND } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, num } from "../../lib/format";
import { DIFFERENCE_KEYS, fetchDifferences, side, signed } from "../../lib/settlement";
import { useSearchForm } from "../../lib/useSearchForm";
import { DifferenceDialog } from "./DifferenceDialog";
import { ReconTabs } from "./ReconTabs";
import { Again, DataTable, EmptyRow, FakeVendor, NotReady, SourceNote } from "./SettlementParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 대사 차이 건 (4차 정산, 30번, 태그 트리 관리자화면_4차확장/05 4장)
const STATUS = [["UNSOLVED", "풀리지 않은 것"], ["ALL", "전체"], ...DIFFERENCE_STATUS] as const;
const HEADS = [["종류"], ["무엇이 다른가"], ["대상"], ["우리", true], ["상대", true], ["차이", true], ["처음 찾음"], ["최근 찾음"], ["횟수", true], ["담당"], ["상태"], ["처리"]] as const;
export function DifferencePage() {
  const sf = useSearchForm(DIFFERENCE_KEYS, (p) => (p.get("status") ? {} : { status: "UNSOLVED" }));
  const { draft, query, set, go } = sf;
  const [open, setOpen] = useState<number | null>(null);
  const [notice, setNotice] = useState("");
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["settlementDifferences", query.toString()], queryFn: () => fetchDifferences(query), placeholderData: keepPreviousData });
  return (
    <>
      <h1 className={styles.title}>대사 차이</h1>
      <ReconTabs />
      {data && <SourceNote data={data} />}
      <form className={styles.filters} aria-label="차이 건 검색" onSubmit={sf.submit(refetch)}>
        <SelectField label="대사 종류" value={draft.kind} onChange={(v) => set("kind", v)} empty="전체" list={RECONCILIATION_KIND} />
        <SelectField label="무엇이 다른가" value={draft.type} onChange={(v) => set("type", v)} empty="전체" list={DIFFERENCE_TYPE} />
        <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={STATUS} />
        <label className={form.field}><span>대사 기간 시작</span><input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} /></label>
        <label className={form.field}><span>대사 기간 끝</span><input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} /></label>
        <div className={styles.checks}>
          <label className={form.check}><input type="checkbox" checked={draft.mine === "true"} onChange={(e) => set("mine", String(e.target.checked))} />내가 맡은 것만</label>
          <label className={form.check}><input type="checkbox" checked={draft.recurring === "true"} onChange={(e) => set("recurring", String(e.target.checked))} />해결한 뒤 다시 나온 것만</label>
        </div>
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {!data ? <NotReady loading={isLoading} error={error} retry={() => void refetch()} /> : (
        <>
          {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
          <p className={styles.count}>목록 <span>{num(data.totalCnt)}</span>건, 전체에서 풀리지 않은 것 {num(data.openCnt)}건</p>
          <DataTable label="차이 건 목록" heads={HEADS}>
            {data.items.length === 0 ? <EmptyRow cols={HEADS.length}>조건에 맞는 차이 건이 없습니다.</EmptyRow> : data.items.map((d) => (
              <tr key={d.reconciliationDifferenceId}>
                <td>{label(RECONCILIATION_KIND, d.reconciliationKindCd)}<br /><span className={styles.muted}>{d.counterpartNm}</span> <FakeVendor d={d} /></td><td>{label(DIFFERENCE_TYPE, d.differenceTypeCd)} <Again d={d} /></td><td className={table.nowrap}>{d.targetText}</td>
                <td className={table.num}>{side(d.ourAmt, d.ourVal)}</td><td className={table.num}>{side(d.counterpartAmt, d.counterpartVal)}</td><td className={table.num}>{signed(d.differenceAmt)}</td>
                <td className={table.nowrap}>{date(d.firstDetectedAt)}</td><td className={table.nowrap}>{date(d.lastDetectedAt)}</td><td className={table.num}>{num(d.detectedCnt)}번</td><td className={table.nowrap}>{d.responsibleAdminNm ?? "-"}</td>
                <td className={table.nowrap}><span className={table.badge}>{label(DIFFERENCE_STATUS, d.differenceStatusCd)}</span></td>
                <td><button type="button" className={styles.toolSmall} aria-label={`${d.targetText} 차이 보기`} onClick={() => { setNotice(""); setOpen(d.reconciliationDifferenceId); }}>보기</button></td>
              </tr>
            ))}
          </DataTable>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
        </>
      )}
      {open !== null && <DifferenceDialog key={open} id={open} onOpen={setOpen} onClose={() => setOpen(null)} onDone={(t) => { setOpen(null); setNotice(t); }} />}
    </>
  );
}
