import { useState } from "react";
import { Link, useLocation, useSearchParams } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Pagination } from "../../components/ui/Pagination";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { ExcelUploadDialog } from "../../components/ui/ExcelUploadDialog";
import { adminDownload } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { correctOpening, fetchOpenings, fetchWarehouses, num, OPENING_EXCEL, txt, uploadExcel, useSetupRefresh, when, type OpeningSaved, type R, type RowError } from "../../lib/stockSetup";
import { StockTabs } from "./StockTabs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import { LoadingRow } from "../../components/ui/Loading";

// 관리자 11 기초 재고 (재고 메뉴 탭, IM-659 A, API IM-619~IM-623 A). 등록한 날 기준 기본 최근 30일·최대 366일. 정정은 원래 행만 (반대 행 + 다시 넣은 행).
type OpeningCheck = { totalCnt: number; ledgerCnt: number; normalSum: number; defectiveSum: number; errors: RowError[];
  rows: { rowNo: number; warehouseNm: string; skuNo: string; styleNm: string; colorNm: string; sizeCd: string; normalQty: number; defectiveQty: number; businessDt: string }[] };

const day = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;

export function OpeningStockListPage() {
  const [sp, setSp] = useSearchParams();
  const location = useLocation();
  const { data: me } = useMe();
  const write = can(me, "INV_STOCK", "WRITE");
  const refresh = useSetupRefresh();
  const [notice, setNotice] = useState<string>((location.state as { notice?: string } | null)?.notice ?? "");
  const [open, setOpen] = useState<{ k: "excel" } | { k: "correct"; row: R } | null>(null);
  const [defaults] = useState(() => { const t = new Date(); return { from: day(new Date(t.getTime() - 30 * 864e5)), to: day(t) }; });
  const from = sp.get("from") ?? defaults.from, to = sp.get("to") ?? defaults.to;
  const [f, setF] = useState({ warehouseId: sp.get("warehouseId") ?? "", from, to, keyword: sp.get("keyword") ?? "" });
  const page = Number(sp.get("page") ?? 1), size = Number(sp.get("size") ?? 50);
  const q = new URLSearchParams(Object.entries({ warehouseId: sp.get("warehouseId") ?? "", from, to, keyword: sp.get("keyword") ?? "", page: String(page), size: String(size) }).filter(([, v]) => v));
  const whs = useQuery({ queryKey: ["warehouses"], queryFn: fetchWarehouses });
  const list = useQuery({ queryKey: ["openings", q.toString()], queryFn: () => fetchOpenings(q) });
  const whList = (whs.data ?? []).map((w) => [String(w.warehouseId), `${String(w.warehouseCd)} ${String(w.warehouseNm)}`] as const);
  const set = (k: string, v: string) => setSp((p) => { const x = new URLSearchParams(p); if (v) x.set(k, v); else x.delete(k); if (k !== "page") x.delete("page"); return x; });
  return (
    <>
      <h1 className={styles.title}>재고</h1>
      <StockTabs />
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <form className={styles.filters} onSubmit={(e) => { e.preventDefault(); setSp(new URLSearchParams(Object.entries({ ...f, keyword: f.keyword.trim().toUpperCase() }).filter(([, v]) => v))); }}>
        <div className={styles.filterRow}>
          <SelectField label="창고" value={f.warehouseId} onChange={(v) => setF({ ...f, warehouseId: v })} list={whList} empty="담당 창고 전체" />
          <label className={form.field}>
            <span>등록 기간 (최대 366일)</span>
            <span className={styles.range}>
              <input type="date" className={form.control} aria-label="시작일" value={f.from} onChange={(e) => setF({ ...f, from: e.target.value })} />~
              <input type="date" className={form.control} aria-label="종료일" value={f.to} onChange={(e) => setF({ ...f, to: e.target.value })} />
            </span>
          </label>
          <label className={form.field}>
            <span>품번·SKU 번호·바코드</span>
            <input className={form.control} value={f.keyword} onChange={(e) => setF({ ...f, keyword: e.target.value })} />
          </label>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search}>검색</button>
          </div>
        </div>
      </form>
      <div className={styles.countRow}>
        <p className={styles.count}>기초 재고 원장 {num(list.data?.totalCnt ?? 0)}행</p>
        {write && <Link className={styles.toolSmall} to="/opening-stocks/new">기초 재고 입력</Link>}
        {write && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "excel" })}>엑셀로 입력</button>}
        <button type="button" className={form.textLink} onClick={() => void adminDownload(OPENING_EXCEL.template)}>엑셀 양식 받기</button>
      </div>
      {list.isError && <p className={form.alert} role="alert">{errorText(list.error)}</p>}
      <div className={table.wrap}>
        <table className={table.table}>
          <thead>
            <tr><th className={table.num}>원장</th><th>창고</th><th>SKU</th><th>상품 · 컬러 · 사이즈</th><th>업무 일자</th><th className={table.num}>정상</th>
              <th className={table.num}>불량</th><th>사유</th><th>등록</th><th>정정</th></tr>
          </thead>
          <tbody>
            {list.isPending && <LoadingRow cols={10} />}
            {list.data?.items.length === 0 && <tr><td colSpan={10} className={table.empty}>기간 안에 등록한 기초 재고가 없습니다.</td></tr>}
            {(list.data?.items ?? []).map((r) => (
              <tr key={String(r.stockLedgerId)}>
                <td className={table.num}>{txt(r.stockLedgerId)}</td>
                <td>{txt(r.warehouseNm)}</td>
                <td className={table.nowrap}><Link to={`/stocks/${String(r.stockId)}`}>{txt(r.skuNo)}</Link></td>
                <td>{txt(r.styleNm)} · {txt(r.colorNm)} · {txt(r.sizeCd)}</td>
                <td className={table.nowrap}>{txt(r.businessDt)}</td>
                <td className={table.num}>{num(r.normalQty)}</td>
                <td className={table.num}>{num(r.defectiveQty)}</td>
                <td className={table.nowrap}>{txt(r.reasonNoteCn)}</td>
                <td className={table.nowrap}>{txt(r.createdByNm)} · {when(r.createdAt)}</td>
                <td className={table.nowrap}>
                  {r.repostedFromId ? `#${String(r.repostedFromId)} 정정분` : r.correctableYn === "Y"
                    ? (write && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "correct", row: r })}>정정</button>) : "정정됨"}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {list.data && <Pagination page={page} size={size} total={list.data.totalCnt} onPage={(p) => set("page", String(p))} onSize={(n) => set("size", String(n))} />}
      {open?.k === "excel" && (
        <ExcelUploadDialog<OpeningCheck, OpeningSaved>
          title="기초 재고 엑셀 입력" template={OPENING_EXCEL.template} templateName="기초 재고"
          check={(fl) => uploadExcel<OpeningCheck>(OPENING_EXCEL.check, fl)} save={(fl) => uploadExcel<OpeningSaved>(OPENING_EXCEL.save, fl)}
          summary={(c) => `원장 ${c.ledgerCnt}행 · 정상 ${c.normalSum.toLocaleString()} · 불량 ${c.defectiveSum.toLocaleString()}`}
          preview={(c) => (
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th className={table.num}>행</th><th>창고</th><th>SKU</th><th>상품</th><th className={table.num}>정상</th><th className={table.num}>불량</th><th>업무 일자</th></tr></thead>
                <tbody>{c.rows.slice(0, 50).map((r) => (
                  <tr key={r.rowNo}><td className={table.num}>{r.rowNo}</td><td>{r.warehouseNm}</td><td>{r.skuNo}</td><td>{r.styleNm} · {r.colorNm} · {r.sizeCd}</td>
                    <td className={table.num}>{r.normalQty}</td><td className={table.num}>{r.defectiveQty}</td><td>{r.businessDt}</td></tr>))}</tbody>
              </table>
            </div>
          )}
          onClose={() => setOpen(null)}
          onSaved={(s) => { refresh("openings", "stocks", "stock"); setOpen(null); setNotice(`원장 ${s.savedCnt}행을 저장했습니다${s.zeroCnt ? ` (수량 0 줄 ${s.zeroCnt})` : ""}.`); }}
        />
      )}
      {open?.k === "correct" && <CorrectDialog row={open.row} onClose={() => setOpen(null)} onDone={(t) => { setOpen(null); setNotice(t); }} />}
    </>
  );
}

/** 기초 재고 정정 (IM-622 A): 원장 반대 행 + 다시 넣은 행 2행, 현재고는 순차이 */
function CorrectDialog({ row, onClose, onDone }: { row: R; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useSetupRefresh();
  const [normal, setNormal] = useState(String(row.normalQty ?? 0));
  const [defective, setDefective] = useState(String(row.defectiveQty ?? 0));
  const [reason, setReason] = useState("");
  const changed = Number(normal) !== row.normalQty || Number(defective) !== row.defectiveQty;
  const m = useMutation({
    mutationFn: () => correctOpening(row.stockLedgerId, Number(normal), Number(defective), reason.trim()),
    onSettled: () => refresh("openings", "stocks", "stock"),
    onSuccess: () => onDone(`원장 #${String(row.stockLedgerId)}을(를) 정정했습니다.`),
  });
  const qty = (v: string) => v.replace(/[^0-9]/g, "");
  return (
    <Dialog title={`기초 재고 정정: ${txt(row.skuNo)}`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={changed && reason.trim() !== ""} okText="정정" onCancel={onClose} formId="opening-correct" />}>
      <form id="opening-correct" className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>지금 정상 {num(row.normalQty)} · 불량 {num(row.defectiveQty)}. 저장하면 원래 행의 반대 행과 새 값으로 다시 넣은 행 2행이 남고, 다시 넣은 행은 다시 정정하지 않습니다.</p>
        <label className={form.field}><span>새 정상 수량</span><input className={form.control} inputMode="numeric" value={normal} onChange={(e) => setNormal(qty(e.target.value))} /></label>
        <label className={form.field}><span>새 불량 수량</span><input className={form.control} inputMode="numeric" value={defective} onChange={(e) => setDefective(qty(e.target.value))} /></label>
        <MemoField label="정정 이유 (필수)" value={reason} onChange={setReason} maxLength={334} />
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
