import { DUE_DELAY_REASON, label } from "../../config/codes";
import { date, num, unitPrice } from "../../lib/format";
import { lineName, type ChangeValues, type OrderChange, type OrderLine } from "../../lib/purchaseOrders";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

/** 변경의 앞 → 뒤 표. 목록에는 발주 줄이 없어 줄 순번으로 적는다 */
export function ChangeDiff({ c, lines = [], currency }: { c: OrderChange; lines?: OrderLine[]; currency?: string | null }) {
  const b: ChangeValues = c.before ?? {}, a: ChangeValues = c.after ?? {};
  const rows: [string, string, string, string][] = [];
  if (a.dueDt) rows.push(["납기", "", date(b.dueDt), `${date(a.dueDt)}${a.delayReasonCd ? ` (${label(DUE_DELAY_REASON, a.delayReasonCd)})` : ""}`]);
  for (const x of a.lines ?? []) {
    const y = b.lines?.find((l) => l.lineSn === x.lineSn), l = lines.find((n) => n.purchaseOrderLineSn === x.lineSn);
    const name = l ? lineName(l) : `${x.lineSn}번 줄`;
    if (x.orderQty !== undefined) rows.push([name, "발주 수량", num(y?.orderQty), num(x.orderQty)]);
    if (x.canceledQty !== undefined) rows.push([name, "취소 수량", num(y?.canceledQty), num(x.canceledQty)]);
    if (x.unitPriceAmt !== undefined) rows.push([name, "단가", unitPrice(y?.unitPriceAmt, currency), unitPrice(x.unitPriceAmt, currency)]);
  }
  return (
    <div className={table.wrap} tabIndex={0} role="region" aria-label={`${c.purchaseOrderNo} 변경 ${c.changeSn}의 앞뒤`}>
      <table className={table.table}>
        <thead><tr><th scope="col">바뀌는 것</th><th scope="col" className={table.num}>앞</th><th scope="col" className={table.num}>뒤</th></tr></thead>
        <tbody>
          {rows.length === 0 && <tr><td colSpan={3} className={table.empty}>바뀐 값이 없습니다.</td></tr>}
          {rows.map(([n, k, p, q]) => <tr key={n + k}><th scope="row">{n} {k && <span className={styles.muted}>{k}</span>}</th><td className={table.num}>{p}</td><td className={table.num}>{q}</td></tr>)}
        </tbody>
      </table>
    </div>
  );
}
