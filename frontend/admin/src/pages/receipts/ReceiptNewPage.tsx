import { useState, type FormEvent } from "react";
import { Link, useNavigate } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { Loading } from "../../components/ui/Loading";
import { label, WAREHOUSE } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, num } from "../../lib/format";
import { createReceipt, fetchExpected, useReceiptAction } from "../../lib/receipts";
import { can, useMe } from "../../lib/session";
import { Forbidden } from "../MenuPage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 입고 시작 (4차, 30번, 태그 트리 관리자화면/06 4-9). 한 입고에는 한 창고, 한 협력사의 물건만 담는다.
export function ReceiptNewPage() {
  const { data: me } = useMe();
  const navigate = useNavigate();
  const writable = can(me, "SCM_WAREHOUSE_WORK", "WRITE");
  const { data, error, isLoading } = useQuery({ queryKey: ["receiptsExpected", ""], queryFn: () => fetchExpected(), enabled: writable });
  const [picked, setPicked] = useState<number[]>([]);
  const [dt, setDt] = useState("");
  const save = useReceiptAction(createReceipt, (r) => navigate(`/receipts/${r.receiptNo}`, { replace: true }));
  if (!writable) return <Forbidden />;
  const chosen = (data ?? []).filter((p) => picked.includes(p.inboundPlanId));
  const first = chosen[0];
  const same = (p: { warehouseId: number; supplierVendorId: number }) => !first || (p.warehouseId === first.warehouseId && p.supplierVendorId === first.supplierVendorId);
  const opened = isApiError(save.error) && typeof save.error.body?.receiptNo === "string" ? save.error.body.receiptNo : null;
  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (first && !save.isPending) save.mutate({ warehouseId: first.warehouseId, inboundPlanIds: chosen.map((p) => p.inboundPlanId), expectedArrivalDt: dt || null, targetAt: null, responsibleAdminUserId: null });
  };
  return (
    <>
      <Link className={styles.back} to="/receipts">입고·검수</Link>
      <h1 className={styles.title}>입고 시작</h1>
      <form onSubmit={submit} aria-label="입고 시작">
        <p className={form.small}>함께 받을 물건을 고릅니다. 한 입고에는 같은 창고로 오는 한 협력사의 물건만 담을 수 있어, 하나를 고르면 다른 창고와 협력사는 고를 수 없습니다.</p>
        {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
        {isLoading ? <Loading /> : (
          <div className={table.wrap} tabIndex={0} role="region" aria-label="받을 물건 고르기">
            <table className={table.table}>
              <thead><tr><th scope="col">고르기</th><th scope="col">도착 예정일</th><th scope="col">창고</th><th scope="col">발주 번호</th><th scope="col">협력사</th><th scope="col">상품</th><th scope="col" className={table.num}>남은 예정</th></tr></thead>
              <tbody>
                {data?.length === 0 && <tr><td colSpan={7} className={table.empty}>도착할 물건이 없습니다.</td></tr>}
                {data?.map((p) => (
                  <tr key={p.inboundPlanId}>
                    <td><label className={form.check}><input type="checkbox" aria-label={`${p.purchaseOrderNo} ${p.skuNo}`} checked={picked.includes(p.inboundPlanId)} disabled={!same(p)} onChange={(e) => setPicked((l) => (e.target.checked ? [...l, p.inboundPlanId] : l.filter((x) => x !== p.inboundPlanId)))} /></label></td>
                    <td className={table.nowrap}>{date(p.plannedDt)}{p.overdue && <span className={table.badgeStrong}>지남</span>}</td><td className={table.nowrap}>{label(WAREHOUSE, String(p.warehouseId))}</td><td className={table.nowrap}>{p.purchaseOrderNo}</td><td>{p.supplierNm}</td>
                    <td>{p.styleNm} <span className={styles.muted}>{p.colorNm} / {p.sizeCd}, {p.skuNo}</span></td><td className={table.num}>{num(p.remainingQty)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        <div className={styles.dialogForm}>
          <label className={form.field}>
            <span>도착 예정일 (선택)</span>
            <input type="date" className={form.control} value={dt} onChange={(e) => setDt(e.target.value)} />
          </label>
        </div>
        {save.error ? <p className={form.alert} role="alert">{errorText(save.error)} {opened && <Link to={`/receipts/${opened}`}>{opened} 열기</Link>}</p> : null}
        <button type="submit" className={styles.search} disabled={!first || save.isPending}>{save.isPending ? "처리 중…" : `${chosen.length}건으로 입고 시작`}</button>
      </form>
    </>
  );
}
