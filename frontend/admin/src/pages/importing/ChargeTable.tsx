import { useState } from "react";
import { Link } from "react-router";
import { label, LANDED_CHARGE_STATUS, LANDED_COST_TYPE } from "../../config/codes";
import { date, money, won } from "../../lib/format";
import { fine, type Charge } from "../../lib/importing";
import { CancelChargeDialog } from "./ImportDialogs";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

/** 부대비 청구 표: 선적 상세와 발주의 청구가 같이 씀 */
export function ChargeTable({ rows, write, where, onDone }: { rows: Charge[]; write: boolean; /** 어디에 붙은 청구인지 보인다(모아 보기) */ where?: boolean; onDone: (text: string) => void }) {
  const [open, setOpen] = useState<Charge | null>(null);
  return (
    <>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="부대비 청구">
        <table className={table.table}>
          <thead><tr><th scope="col">청구일</th>{where && <th scope="col">선적 또는 발주</th>}<th scope="col">업체</th><th scope="col">종류</th><th scope="col">청구서</th><th scope="col" className={table.num}>금액</th><th scope="col" className={table.num}>원화</th><th scope="col" className={table.num}>부가세</th><th scope="col">상태</th><th scope="col">처리</th></tr></thead>
          <tbody>
            {rows.length === 0 ? <tr><td colSpan={where ? 10 : 9} className={table.empty}>부대비 청구가 없습니다.</td></tr> : rows.map((c) => (
              <tr key={c.landedCostChargeId}>
                <td className={table.nowrap}>{date(c.billedDt)}</td>{where && <td className={table.nowrap}>{c.cargoShipmentId != null ? <Link to={`/cargo-shipments/${c.cargoShipmentId}`}>{c.billOfLadingNo}</Link> : <Link to={`/purchase-orders/${c.purchaseOrderNo}`}>{c.purchaseOrderNo}</Link>}</td>}<td>{c.billingVendorNm}</td><td className={table.nowrap}>{label(LANDED_COST_TYPE, c.landedCostTypeCd)}</td><td>{c.evidenceNo}{c.evidenceLineSn > 1 && ` (${c.evidenceLineSn}번째 줄)`}</td>
                <td className={table.num}>{money(c.chargeForeignAmt, c.currencyCd)}{c.currencyCd !== "KRW" && <><br /><span className={styles.muted}>× {fine(c.exchangeRateVal)}</span></>}</td><td className={table.num}>{won(c.chargeKrwAmt)}</td><td className={table.num}>{won(c.vatAmt)}</td>
                <td><span className={table.badge}>{label(LANDED_CHARGE_STATUS, c.chargeStatusCd)}</span>{c.lateChargeYn === "Y" && <> <span className={table.badgeStrong}>원가 확정 뒤에 옴</span></>}{c.cancelReasonCn && <><br /><span className={styles.muted}>{c.cancelReasonCn}</span></>}</td>
                <td>{!write || c.chargeStatusCd === "CANCELED" ? "-" : c.chargeStatusCd === "ALLOCATED" ? <span className={styles.muted}>원가에 나눠 취소할 수 없음</span> : <button type="button" className={styles.toolSmall} aria-label={`청구서 ${c.evidenceNo} 취소`} onClick={() => setOpen(c)}>취소</button>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {open && <CancelChargeDialog c={open} onClose={() => setOpen(null)} onDone={(t) => { setOpen(null); onDone(t); }} />}
    </>
  );
}
