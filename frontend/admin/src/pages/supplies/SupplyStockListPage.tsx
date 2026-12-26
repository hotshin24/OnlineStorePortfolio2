import { useState } from "react";
import { Link, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { label, SUPPLY_TYPE, SUPPLY_UNIT, WAREHOUSE } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { fetchSupplyStocks } from "../../lib/supplies";
import { StockTabs } from "../stocks/StockTabs";
import { OpenStockDialog } from "./SupplyDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 운영자재 재고 (4차, 30번, IM-1597 A, 태그 트리 관리자화면_4차확장/03 4-7). 담당 창고 것만 온다. 창고와 이름은 받은 목록에서 거른다
const COLS = 9;

export function SupplyStockListPage() {
  const { data: me } = useMe();
  const [q, setQ] = useSearchParams();
  const type = q.get("type") ?? "", low = q.get("low") === "Y", wh = q.get("wh") ?? "", word = q.get("q") ?? "";
  const [open, setOpen] = useState(false);
  const [notice, setNotice] = useState("");
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["supplyStocks", type, low], queryFn: () => fetchSupplyStocks(type, low) });
  const set = (k: string, v: string) => setQ((p) => { const x = new URLSearchParams(p); if (v) x.set(k, v); else x.delete(k); return x; }, { replace: true });
  const w = word.trim().toLowerCase(), rows = (data ?? []).filter((s) => (!wh || String(s.warehouseId) === wh) && (!w || s.supplyItemCd.toLowerCase().includes(w) || s.supplyItemNm.toLowerCase().includes(w)));
  return (
    <>
      <h1 className={styles.title}>운영자재</h1>
      <StockTabs />
      <p className={form.small}>박스, 테이프, 수선 부자재처럼 팔지 않는 물건입니다. <Link to="/supply-items">품목 관리</Link>, <Link to="/supply-purchases">구매 입고</Link>, <Link to="/supply-transfers">창고 이동</Link></p>
      <div className={styles.filters}>
        <SelectField label="창고" value={wh} onChange={(v) => set("wh", v)} empty="전체" list={WAREHOUSE} />
        <SelectField label="종류" value={type} onChange={(v) => set("type", v)} empty="전체" list={SUPPLY_TYPE} />
        <label className={form.field}><span>이름 또는 코드</span><input className={form.control} maxLength={34} value={word} onChange={(e) => set("q", e.target.value)} /></label>
        <label className={form.check}><input type="checkbox" checked={low} onChange={(e) => set("low", e.target.checked ? "Y" : "")} />사야 하는 것만</label>
      </div>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={styles.buttons}>
        <p className={styles.count} role="status">{data && <>목록 <span>{num(rows.length)}</span>건</>}</p>
        {can(me, "INV_STOCK", "WRITE") && <button type="button" className={styles.tool} onClick={() => { setNotice(""); setOpen(true); }}>창고에 품목 놓기</button>}
      </div>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="운영자재 재고 목록">
        <table className={table.table}>
          <thead><tr><th scope="col">품목</th><th scope="col">종류</th><th scope="col">창고</th><th scope="col" className={table.num}>수량</th><th scope="col" className={table.num}>오는 중</th><th scope="col" className={table.num}>구매 기준</th><th scope="col">마지막 사용</th><th scope="col">마지막 실사</th><th scope="col">로케이션</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? <tr><td colSpan={COLS} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
              : rows.length === 0 ? <tr><td colSpan={COLS} className={table.empty}>조건에 맞는 운영자재가 없습니다.</td></tr> : rows.map((s) => (
                <tr key={s.supplyStockId}>
                  <th scope="row"><Link to={`/supply-stocks/${s.supplyStockId}`}>{s.supplyItemCd} {s.supplyItemNm}</Link>{s.useYn !== "Y" && <> <span className={table.badge}>사용 중지</span></>}</th>
                  <td className={table.nowrap}>{label(SUPPLY_TYPE, s.supplyItemTypeCd)}</td><td className={table.nowrap}>{s.warehouseNm}</td>
                  <td className={table.num}>{num(s.normalQty)}{label(SUPPLY_UNIT, s.stockUnitCd)}{s.lowYn === "Y" && <> <span className={table.badgeStrong}>부족</span></>}</td>
                  <td className={table.num}>{num(s.incomingQty)}</td><td className={table.num}>{s.reorderPointQty == null ? "없음" : num(s.reorderPointQty)}</td><td className={table.nowrap}>{date(s.lastUsedAt)}</td><td className={table.nowrap}>{date(s.lastCountedAt)}</td><td className={table.nowrap}>{s.locationCd ?? "-"}</td>
                </tr>
              ))}
          </tbody>
        </table>
      </div>
      <p className={form.small}>"부족"은 지금 수량과 오는 중인 수량을 더해도 구매 기준 이하라는 뜻입니다. 박스와 테이프는 출고에 쓴 만큼 하루 한 번 줄어듭니다.</p>
      {open && <OpenStockDialog taken={data ?? []} onClose={() => setOpen(false)} onDone={(t) => { setOpen(false); setNotice(t); }} />}
    </>
  );
}
