import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { CARGO_STAGE, label, TRANSPORT_MODE } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, num } from "../../lib/format";
import { fetchCargoShipments, SHIPMENT_KEYS } from "../../lib/importing";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { ImportCostTabs } from "../cargo-loss/ImportCostTabs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 해외 선적 목록 (4차, 30번, 태그 트리 관리자화면_4차확장/02 4-8)
const COLS = 8;

export function CargoShipmentListPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(SHIPMENT_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["cargoShipments", query.toString()], queryFn: () => fetchCargoShipments(query), placeholderData: keepPreviousData });
  return (
    <>
      <h1 className={styles.title}>선적·통관</h1>
      <ImportCostTabs />
      <form className={styles.filters} aria-label="선적 검색" onSubmit={sf.submit(refetch)}>
        <label className={form.field}><span>B/L 번호 (앞부분)</span><input className={form.control} maxLength={30} value={draft.billOfLadingNo} onChange={(e) => set("billOfLadingNo", e.target.value.toUpperCase())} /></label>
        <label className={form.field}><span>발주 번호</span><input className={form.control} maxLength={20} value={draft.orderNo} onChange={(e) => set("orderNo", e.target.value)} /></label>
        <SelectField label="단계" value={draft.stage} onChange={(v) => set("stage", v)} empty="전체" list={CARGO_STAGE} />
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={styles.buttons}>
        <p className={styles.count} role="status">{data && <>목록 <span>{num(data.totalCnt)}</span>건</>}</p>
        {can(me, "SCM_IMPORT_COST", "WRITE") && <Link className={styles.tool} to="/cargo-shipments/new">선적 등록</Link>}
      </div>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="선적 목록">
        <table className={table.table}>
          <thead><tr><th scope="col">B/L 번호</th><th scope="col">단계</th><th scope="col">운송</th><th scope="col">선적항 → 도착항</th><th scope="col">출항</th><th scope="col">도착</th><th scope="col" className={table.num}>수량</th><th scope="col">수입신고번호</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? <tr><td colSpan={COLS} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
              : data.items.length === 0 ? <tr><td colSpan={COLS} className={table.empty}>조건에 맞는 선적이 없습니다. 담당 브랜드의 것만 보입니다.</td></tr> : data.items.map((s) => (
                <tr key={s.cargoShipmentId}>
                  <th scope="row" className={table.nowrap}><Link to={`/cargo-shipments/${s.cargoShipmentId}`}>{s.billOfLadingNo}</Link></th><td className={table.nowrap}><span className={table.badge}>{label(CARGO_STAGE, s.stageCd)}</span></td><td>{label(TRANSPORT_MODE, s.transportModeCd)}<br /><span className={styles.muted}>{s.forwarderNm}</span></td><td>{s.loadingPortNm} → {s.dischargePortNm}</td>
                  <td className={table.nowrap}>{dateTime(s.departedAt)}</td><td className={table.nowrap}>{s.arrivedAt ? dateTime(s.arrivedAt) : s.expectedArrivalAt ? `예정 ${dateTime(s.expectedArrivalAt)}` : "-"}</td><td className={table.num}>{num(s.shippedQty)}</td><td className={table.nowrap}>{s.importDeclarationNo ?? "-"}</td>
                </tr>
              ))}
          </tbody>
        </table>
      </div>
      {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(n) => go({ size: String(n), page: "" })} />}
    </>
  );
}
