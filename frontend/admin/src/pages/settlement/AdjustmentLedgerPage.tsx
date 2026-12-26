import { useState } from "react";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { ADJUSTMENT_TYPE, label } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, num, won } from "../../lib/format";
import { signed, ymText } from "../../lib/settlement";
import { fetchAdjustmentLedger, LEDGER_KEYS } from "../../lib/settlementAdjust";
import { useSearchForm } from "../../lib/useSearchForm";
import { AdjustmentDialog } from "./AdjustmentDialogs";
import { AdjustmentTabs } from "./AdjustmentTabs";
import { DataTable, EmptyRow, NotReady } from "./SettlementParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 손실·조정 원장 (4차 정산, 30번, IM-1603 A). 승인된 요청과, 요청 없이 다른 업무(재고 폐기 등)가 넣은 줄이 함께 있다. 읽기만 한다
const HEADS = [["번호"], ["반영한 달"], ["유형"], ["금액", true], ["계정"], ["원래 달"], ["까닭"], ["요청"], ["승인"], ["일어난 때"], ["보기"]] as const;

export function AdjustmentLedgerPage() {
  const sf = useSearchForm(LEDGER_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const [open, setOpen] = useState<number | null>(null);
  const [notice, setNotice] = useState("");
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["settlementAdjustmentLedger", query.toString()], queryFn: () => fetchAdjustmentLedger(query), placeholderData: keepPreviousData });
  return (
    <>
      <h1 className={styles.title}>손실·조정 원장</h1>
      <AdjustmentTabs />
      <p className={form.small}>더하기는 이익이 줄어든 금액, 빼기는 돌려받아 늘어난 금액입니다. 줄은 고치거나 지우지 않고 반대 금액의 줄로 정정합니다.</p>
      <form className={styles.filters} aria-label="손실·조정 원장 검색" onSubmit={sf.submit(refetch)}>
        <label className={form.field}><span>반영한 달</span><input type="month" className={form.control} value={draft.ym} onChange={(e) => set("ym", e.target.value)} /></label>
        <SelectField label="유형" value={draft.type} onChange={(v) => set("type", v)} empty="전체" list={ADJUSTMENT_TYPE} />
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {!data ? <NotReady loading={isLoading} error={error} retry={() => void refetch()} /> : (
        <>
          {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
          <p className={styles.count} role="status">목록 <span>{num(data.totalCnt)}</span>줄, 모두 더하면 <span>{signed(data.totalAmt)}</span></p>
          <DataTable label="손실·조정 원장 목록" heads={HEADS}>
            {data.items.length === 0 ? <EmptyRow cols={HEADS.length}>조건에 맞는 줄이 없습니다.</EmptyRow> : data.items.map((l) => (
              <tr key={l.adjustmentLedgerId}>
                <th scope="row" className={table.nowrap}>{l.adjustmentLedgerId}{l.correctionYn === "Y" && <> <span className={table.badge}>{l.originalAdjustmentLedgerId}번의 정정</span></>}{l.correctedYn === "Y" && <> <span className={table.badge}>정정됨</span></>}</th>
                <td className={table.nowrap}>{ymText(l.adjustmentYm)}</td><td className={table.nowrap}>{l.adjustmentTypeNm ?? label(ADJUSTMENT_TYPE, l.adjustmentTypeCd)}</td>
                <td className={table.num}>{signed(l.adjustmentAmt)}{l.bookValueAmt != null && <><br /><span className={styles.muted}>장부 금액 {won(l.bookValueAmt)}</span></>}</td>
                <td>{l.accountNm}</td><td className={table.nowrap}>{ymText(l.originalYm)}</td><td>{l.reasonCn ?? "-"}</td>
                <td className={table.nowrap}>{l.adjustmentRequestId == null ? "다른 업무가 넣음" : (l.requestedByAdminNm ?? "-")}</td>
                <td className={table.nowrap}>{l.approvedAt ? <>{l.approvedByAdminNm ?? "-"}<br /><span className={styles.muted}>{dateTime(l.approvedAt)}</span></> : "-"}</td>
                <td className={table.nowrap}>{dateTime(l.occurredAt)}</td>
                <td>{l.adjustmentRequestId == null ? "-" : <button type="button" className={styles.toolSmall} aria-label={`원장 ${l.adjustmentLedgerId}의 요청 보기`} onClick={() => { setNotice(""); setOpen(l.adjustmentRequestId!); }}>요청 보기</button>}</td>
              </tr>
            ))}
          </DataTable>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
        </>
      )}
      {open !== null && <AdjustmentDialog key={open} id={open} onClose={() => setOpen(null)} onDone={(t) => { setOpen(null); setNotice(t); }} />}
    </>
  );
}
