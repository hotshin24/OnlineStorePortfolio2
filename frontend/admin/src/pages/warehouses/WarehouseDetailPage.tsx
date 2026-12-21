import { useState } from "react";
import { Link, useParams, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { Pagination } from "../../components/ui/Pagination";
import { SelectField } from "../../components/ui/DialogParts";
import { ExcelUploadDialog } from "../../components/ui/ExcelUploadDialog";
import { can, useMe } from "../../lib/session";
import { fetchLocations, fetchWarehouse, LOCATION_EXCEL, num, txt, uploadExcel, useSetupRefresh, useWarehouseOptions, when, type R, type RowError } from "../../lib/stockSetup";
import { label } from "../../config/codes";
import { LocationActDialog, LocationAddDialog, WarehouseEditDialog, WarehouseUseDialog } from "./WarehouseDialogs";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import { Loading, LoadingRow } from "../../components/ui/Loading";

// 관리자 11 창고 상세 + 로케이션 (설계 운영 ① 2~5). 담당 창고만 (서버 403).
const USE: [string, string][] = [["Y", "사용"], ["N", "중지"]];
type LocCheck = { totalCnt: number; errors: RowError[]; rows: { rowNo: number; warehouseCd: string; locationCd: string; locationUsageCd: string }[] };
type Open = { k: "edit" | "use" | "add" | "excel" } | { k: "usage" | "stop" | "resume"; loc: R } | null;

export function WarehouseDetailPage() {
  const { id = "" } = useParams();
  const [sp, setSp] = useSearchParams();
  const { data: me } = useMe();
  const write = can(me, "SCM_WAREHOUSE_SETUP", "WRITE");
  const o = useWarehouseOptions();
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const [word, setWord] = useState(sp.get("keyword") ?? "");
  const refresh = useSetupRefresh();
  const page = Number(sp.get("page") ?? 1), size = Number(sp.get("size") ?? 50);
  const q = new URLSearchParams(Object.entries({ usage: sp.get("usage") ?? "", useYn: sp.get("useYn") ?? "", keyword: sp.get("keyword") ?? "", page: String(page), size: String(size) }).filter(([, v]) => v));
  const wq = useQuery({ queryKey: ["warehouse", id], queryFn: () => fetchWarehouse(id) });
  const locs = useQuery({ queryKey: ["locations", id, q.toString()], queryFn: () => fetchLocations(id, q) });
  const w = wq.data;
  const set = (k: string, v: string) => setSp((p) => { const x = new URLSearchParams(p); if (v) x.set(k, v); else x.delete(k); if (k !== "page") x.delete("page"); return x; });
  const done = (t: string) => { setOpen(null); setNotice(t); };
  const usageName = (c: unknown) => label(o.usages, c);
  if (!w) return (wq.isError ? <p className={styles.muted}>{"불러오지 못했습니다."}</p> : <Loading />);
  return (
    <>
      <Link className={styles.back} to="/warehouses">← 창고 목록</Link>
      <div className={styles.head}>
        <h1 className={styles.title}>
          {txt(w.warehouseCd)} {txt(w.warehouseNm)} <span className={table.badge}>{label(o.roles, w.warehouseRoleCd)}</span>
          {w.useYn === "Y" ? <span className={table.badge}>사용</span> : <span className={table.badgeStrong}>중지</span>}
        </h1>
        <p className={styles.sub}>고객 출고 {txt(w.customerShipmentYn)} · 사용 중 로케이션 {num(w.activeLocationCnt)} · 최종 수정 {when(w.updatedAt)}</p>
      </div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <div className={styles.grid}>
        <section className={styles.card}>
          <h2>송장·택배·담당 (②)</h2>
          <dl className={table.dl}>
            <dt>송장 보내는 곳</dt><dd>{txt(w.waybillDisplayNm)}</dd>
            <dt>주소</dt><dd>({txt(w.postalCodeVal)}) {txt(w.roadAddr)} {w.detailAddr ? String(w.detailAddr) : ""}</dd>
            <dt>대표 전화</dt><dd>{txt(w.representativePhoneNo)}</dd>
            <dt>택배사 고객 코드</dt><dd>{txt(w.courierCustomerCd)}</dd>
            <dt>집화 영업소</dt><dd>{txt(w.courierPickupBranchCd)}</dd>
            <dt>담당 관리자</dt><dd>{txt(w.responsibleAdminNm)}</dd>
          </dl>
          {write && <button type="button" className={styles.tool} onClick={() => setOpen({ k: "edit" })}>편집</button>}
        </section>
        <section className={styles.card}>
          <h2>사용 상태</h2>
          <dl className={table.dl}>
            <dt>사용</dt><dd>{w.useYn === "Y" ? "사용" : "중지"}</dd>
            <dt>바뀐 일시</dt><dd>{when(w.useStatusChangedAt)}</dd>
          </dl>
          <p className={form.small}>중지는 그 창고의 재고와 진행 중인 일이 모두 0일 때만 됩니다 (WC-6 A).</p>
          {write && <button type="button" className={styles.tool} onClick={() => setOpen({ k: "use" })}>{w.useYn === "Y" ? "사용 중지" : "다시 사용"}</button>}
        </section>
      </div>
      <section className={styles.block} aria-label="로케이션">
        <h2>로케이션 (③)</h2>
        <form className={styles.filters} onSubmit={(e) => { e.preventDefault(); set("keyword", word.trim().toUpperCase()); }}>
          <div className={styles.filterRow}>
            <SelectField label="용도" value={sp.get("usage") ?? ""} onChange={(v) => set("usage", v)} list={o.usages} empty="전체" />
            <SelectField label="사용" value={sp.get("useYn") ?? ""} onChange={(v) => set("useYn", v)} list={USE} empty="전체" />
            <label className={form.field}>
              <span>코드 찾기 (앞부분)</span>
              <input className={form.control} value={word} onChange={(e) => setWord(e.target.value)} placeholder="A-01" />
            </label>
            <div className={styles.buttons}>
              <button type="submit" className={styles.search}>검색</button>
              {write && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "add" })}>로케이션 등록</button>}
              {write && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "excel" })}>엑셀 일괄 등록</button>}
            </div>
          </div>
        </form>
        <div className={styles.countRow}><p className={styles.count}>로케이션 {num(locs.data?.totalCnt ?? 0)}개</p></div>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr><th>코드</th><th>구역</th><th>열</th><th>단</th><th>칸</th><th>용도</th><th>사용</th><th className={table.num}>대표로 쓰는 현재고</th>{write && <th>처리</th>}</tr>
            </thead>
            <tbody>
              {locs.isPending && <LoadingRow cols={9} />}
              {locs.data?.items.length === 0 && <tr><td colSpan={9} className={table.empty}>로케이션이 없습니다.</td></tr>}
              {(locs.data?.items ?? []).map((l) => (
                <tr key={String(l.warehouseLocationId)}>
                  <td className={table.nowrap}>{txt(l.locationCd)}</td><td>{txt(l.zoneCd)}</td><td>{txt(l.aisleCd)}</td><td>{txt(l.levelCd)}</td><td>{txt(l.binCd)}</td>
                  <td>{usageName(l.locationUsageCd)}</td>
                  <td>{l.useYn === "Y" ? "사용" : <span className={table.badge}>중지 · {label(o.stopReasons, l.locationStopReasonCd)}</span>}</td>
                  <td className={table.num}>{num(l.stockCnt)}</td>
                  {write && (
                    <td>
                      <div className={styles.rowTools}>
                        {l.useYn === "Y" && <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: "usage", loc: l })}>용도 변경</button>}
                        <button type="button" className={styles.toolSmall} onClick={() => setOpen({ k: l.useYn === "Y" ? "stop" : "resume", loc: l })}>{l.useYn === "Y" ? "사용 중지" : "다시 사용"}</button>
                      </div>
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {locs.data && <Pagination page={page} size={size} total={locs.data.totalCnt} onPage={(p) => set("page", String(p))} onSize={(n) => set("size", String(n))} />}
      </section>
      {open?.k === "edit" && <WarehouseEditDialog w={w} admins={o.admins} onClose={() => setOpen(null)} onDone={done} />}
      {open?.k === "use" && <WarehouseUseDialog w={w} onClose={() => setOpen(null)} onDone={done} />}
      {open?.k === "add" && <LocationAddDialog warehouseId={id} usages={o.usages} onClose={() => setOpen(null)} onDone={done} />}
      {open && (open.k === "usage" || open.k === "stop" || open.k === "resume") && (
        <LocationActDialog loc={open.loc} mode={open.k} usages={o.usages} reasons={o.stopReasons} onClose={() => setOpen(null)} onDone={done} />
      )}
      {open?.k === "excel" && (
        <ExcelUploadDialog<LocCheck, { savedCnt: number }>
          title="로케이션 엑셀 일괄 등록" template={LOCATION_EXCEL.template} templateName="로케이션"
          check={(f) => uploadExcel<LocCheck>(LOCATION_EXCEL.check, f)} save={(f) => uploadExcel<{ savedCnt: number }>(LOCATION_EXCEL.save, f)}
          summary={(c) => `등록할 로케이션 ${c.rows.length}개`}
          preview={(c) => (
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th className={table.num}>행</th><th>창고</th><th>코드</th><th>용도</th></tr></thead>
                <tbody>{c.rows.slice(0, 50).map((r) => <tr key={r.rowNo}><td className={table.num}>{r.rowNo}</td><td>{r.warehouseCd}</td><td>{r.locationCd}</td><td>{usageName(r.locationUsageCd)}</td></tr>)}</tbody>
              </table>
            </div>
          )}
          onClose={() => setOpen(null)}
          onSaved={(r) => { refresh("locations", "warehouse", "warehouses"); done(`로케이션 ${r.savedCnt}개를 등록했습니다.`); }}
        />
      )}
    </>
  );
}
