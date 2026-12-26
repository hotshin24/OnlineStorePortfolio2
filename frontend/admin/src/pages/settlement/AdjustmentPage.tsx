import { useState } from "react";
import { useSearchParams } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { Pagination } from "../../components/ui/Pagination";
import { ADJUSTMENT_STATUS, ADJUSTMENT_TYPE, label } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { signed, ymText } from "../../lib/settlement";
import { ADJUSTMENT_KEYS, fetchAdjustments } from "../../lib/settlementAdjust";
import { useSearchForm } from "../../lib/useSearchForm";
import { AdjustmentTabs } from "./AdjustmentTabs";
import { AdjustmentDialog, AdjustmentRequestDialog } from "./AdjustmentDialogs";
import { DataTable, EmptyRow, NotReady, SourceNote } from "./SettlementParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 손실·조정 (4차 정산, 30번, IM-1603 A, 태그 트리 관리자화면_4차확장/05 5장)
const HEADS = [["요청 번호"], ["유형"], ["금액", true], ["계정"], ["원래 달"], ["반영할 달"], ["까닭"], ["요청"], ["판단"], ["상태"], ["보기"]] as const;

export function AdjustmentPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(ADJUSTMENT_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const [params, setParams] = useSearchParams();
  // 차이 건에서 왔으면 그 번호로 요청 창을 바로 연다. 번호는 닫을 때 주소에서 지운다
  const from = /^\d+$/.test(params.get("differenceId") ?? "") ? Number(params.get("differenceId")) : null;
  const write = can(me, "SCM_SETTLEMENT_ADJUSTMENT", "WRITE");
  const [asking, setAsking] = useState(from !== null);
  const [open, setOpen] = useState<number | null>(null);
  const [notice, setNotice] = useState("");
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["settlementAdjustments", query.toString()], queryFn: () => fetchAdjustments(query), placeholderData: keepPreviousData });
  const closeAsk = () => { setAsking(false); if (from !== null) setParams((p) => { p.delete("differenceId"); return p; }, { replace: true }); };
  return (
    <>
      <h1 className={styles.title}>손실·조정</h1>
      <AdjustmentTabs />
      {data && <SourceNote data={data} />}
      <p className={form.small}>요청은 원장에 바로 들어가지 않습니다. 요청하지 않은 재무 승인자가 승인해야 그 달의 손실이나 회수로 적힙니다. 적힌 줄은 고치거나 지우지 않고 반대 금액으로 정정합니다.</p>
      <form className={styles.filters} aria-label="손실·조정 검색" onSubmit={sf.submit(refetch)}>
        <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} empty="전체" list={ADJUSTMENT_STATUS} />
        <label className={form.field}><span>반영할 달</span><input type="month" className={form.control} value={draft.ym} onChange={(e) => set("ym", e.target.value)} /></label>
        <label className={form.check}><input type="checkbox" checked={draft.mine === "true"} onChange={(e) => set("mine", e.target.checked ? "true" : "")} />내가 올린 것만</label>
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {!data ? <NotReady loading={isLoading} error={error} retry={() => void refetch()} /> : (
        <>
          {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
          <div className={styles.buttons}>
            <p className={styles.count} role="status">목록 <span>{num(data.totalCnt)}</span>건, 승인을 기다리는 요청 모두 <span>{num(data.waitingCnt)}</span>건</p>
            {write && <button type="button" className={styles.tool} onClick={() => { setNotice(""); setAsking(true); }}>조정 요청</button>}
          </div>
          <DataTable label="손실·조정 요청 목록" heads={HEADS}>
            {data.items.length === 0 ? <EmptyRow cols={HEADS.length}>조건에 맞는 요청이 없습니다.</EmptyRow> : data.items.map((a) => (
              <tr key={a.adjustmentRequestId}>
                <th scope="row" className={table.nowrap}>{a.adjustmentRequestNo}{a.correctionYn === "Y" && <> <span className={table.badge}>정정</span></>}</th>
                <td className={table.nowrap}>{label(ADJUSTMENT_TYPE, a.adjustmentTypeCd)}</td><td className={table.num}>{signed(a.adjustmentAmt)}</td><td>{a.accountNm}</td>
                <td className={table.nowrap}>{ymText(a.originalYm)}</td><td className={table.nowrap}>{ymText(a.adjustmentYm)}</td><td>{a.reasonCn}</td>
                <td className={table.nowrap}>{a.requestedByAdminNm ?? "-"}<br /><span className={styles.muted}>{dateTime(a.requestedAt)}</span></td>
                <td className={table.nowrap}>{a.decidedAt ? <>{a.decidedByAdminNm ?? "-"}<br /><span className={styles.muted}>{dateTime(a.decidedAt)}</span></> : "-"}</td>
                <td className={table.nowrap}><span className={table.badge}>{label(ADJUSTMENT_STATUS, a.adjustmentRequestStatusCd)}</span></td>
                <td><button type="button" className={styles.toolSmall} aria-label={`${a.adjustmentRequestNo} 보기`} onClick={() => { setNotice(""); setOpen(a.adjustmentRequestId); }}>보기</button></td>
              </tr>
            ))}
          </DataTable>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
        </>
      )}
      {asking && write && <AdjustmentRequestDialog differenceId={from} onClose={closeAsk} onDone={(t) => { closeAsk(); setNotice(t); }} />}
      {open !== null && <AdjustmentDialog key={open} id={open} onClose={() => setOpen(null)} onDone={(t) => { setOpen(null); setNotice(t); }} />}
    </>
  );
}
