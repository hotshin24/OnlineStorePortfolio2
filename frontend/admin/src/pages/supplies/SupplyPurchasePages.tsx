import { useState } from "react";
import { Link, useParams, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { DUE_DELAY_REASON, label, SUPPLY_PURCHASE_STATUS, SUPPLY_UNIT } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, dateTime, daysAgo, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { fetchSupplyPurchase, fetchSupplyPurchases, type SupplyReceipt } from "../../lib/supplies";
import { ChangePlanDialog, FixReceiptDialog, ReceiveDialog, StopPlanDialog } from "./SupplyMoveDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 운영자재 구매 입고 (4차, 30번, IM-1597 A). 주문 자체는 밖에서 하고, 여기서는 올 것과 온 것만 적는다
const live = (s: string) => s === "PLANNED" || s === "PARTIALLY_RECEIVED";

export function SupplyPurchaseListPage() {
  const [q, setQ] = useSearchParams();
  const all = q.get("all") === "Y";
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["supplyPurchases", all], queryFn: () => fetchSupplyPurchases(!all) });
  return (
    <>
      <Link className={styles.back} to="/supply-stocks">운영자재 재고</Link>
      <h1 className={styles.title}>운영자재 구매 입고</h1>
      <p className={form.small}>구매 예정은 운영자재 재고의 상세에서 적습니다.</p>
      <label className={form.check}><input type="checkbox" checked={all} onChange={(e) => setQ(e.target.checked ? { all: "Y" } : {}, { replace: true })} />끝난 것도 보기</label>
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={table.wrap} tabIndex={0} role="region" aria-label="운영자재 구매 목록">
        <table className={table.table}>
          <thead><tr><th scope="col">품목</th><th scope="col">창고</th><th scope="col">상태</th><th scope="col">들어올 날</th><th scope="col" className={table.num}>예정</th><th scope="col" className={table.num}>받음</th><th scope="col">마지막 도착</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={7} /> : !data ? <tr><td colSpan={7} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
              : data.length === 0 ? <tr><td colSpan={7} className={table.empty}>{all ? "구매 예정이 없습니다." : "오는 중인 것이 없습니다."}</td></tr> : data.map((p) => (
                <tr key={p.inboundPlanId}>
                  <th scope="row"><Link to={`/supply-purchases/${p.inboundPlanId}`}>{p.supplyItemCd} {p.supplyItemNm}</Link></th><td className={table.nowrap}>{p.warehouseNm}</td><td className={table.nowrap}>{label(SUPPLY_PURCHASE_STATUS, p.statusCd)}</td>
                  <td className={table.nowrap}>{date(p.plannedDt)}{live(p.statusCd) && p.plannedDt.slice(0, 10) < daysAgo(0) && <> <span className={table.badgeStrong}>늦음</span></>}</td><td className={table.num}>{num(p.plannedQty)}{label(SUPPLY_UNIT, p.stockUnitCd)}</td><td className={table.num}>{num(p.receivedQty)}</td><td className={table.nowrap}>{dateTime(p.lastReceivedAt)}</td>
                </tr>
              ))}
          </tbody>
        </table>
      </div>
    </>
  );
}

export function SupplyPurchaseDetailPage() {
  const id = Number(useParams().planId);
  const { data: me } = useMe();
  const [open, setOpen] = useState<"receive" | "change" | "stop" | SupplyReceipt | null>(null);
  const [notice, setNotice] = useState("");
  const { data: p, error, isLoading, refetch } = useQuery({ queryKey: ["supplyPurchase", id], queryFn: () => fetchSupplyPurchase(id) });
  const back = <Link className={styles.back} to="/supply-purchases">구매 입고 목록</Link>;
  if (isLoading) return <Loading />;
  if (!p) return <>{back}<p className={form.alert} role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></>;
  const write = can(me, "INV_STOCK", "WRITE"), going = live(p.statusCd), unit = label(SUPPLY_UNIT, p.stockUnitCd);
  const show = (o: typeof open) => () => { setNotice(""); setOpen(o); };
  const close = { onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  return (
    <>
      {back}
      <h1 className={styles.title}>{p.supplyItemNm} 구매 <span className={table.badge}>{label(SUPPLY_PURCHASE_STATUS, p.statusCd)}</span></h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 내용입니다.</p>}
      <SectionCard title="예정" tools={write && going && <><button type="button" className={styles.toolSmall} onClick={show("receive")}>받은 수량 적기</button><button type="button" className={styles.toolSmall} onClick={show("change")}>예정 고치기</button><button type="button" className={styles.toolSmall} onClick={show("stop")}>더 받지 않기</button></>}>
        <InfoList rows={[
          ["품목", <Link key="s" to={`/supply-stocks/${p.supplyStockId}`}>{p.supplyItemCd} {p.supplyItemNm}</Link>], ["창고", p.warehouseNm], ["예정 수량", `${num(p.plannedQty)}${unit}`], ["받은 수량", `${num(p.receivedQty)}${unit}`],
          [going ? "남은 수량" : "받지 않은 수량", `${num(going ? p.plannedQty - p.receivedQty : p.unreceivedCanceledQty ?? 0)}${unit}`], ["들어올 날", p.plannedDt.slice(0, 10) === p.initialPlannedDt.slice(0, 10) ? date(p.plannedDt) : `${date(p.plannedDt)} (처음 ${date(p.initialPlannedDt)}${p.delayReasonCd ? `, ${label(DUE_DELAY_REASON, p.delayReasonCd)}` : ""})`],
          ["적은 사람", `관리자 ${p.plannedBy}번, ${dateTime(p.plannedAt)}`], ["끝난 일시", dateTime(p.closedAt)],
        ]} />
      </SectionCard>
      <SectionCard title="받은 기록">
        <div className={table.wrap} tabIndex={0} role="region" aria-label="받은 기록">
          <table className={table.table}>
            <thead><tr><th scope="col">입고 번호</th><th scope="col">도착</th><th scope="col" className={table.num}>수량</th><th scope="col">송장번호</th><th scope="col">적은 사람</th><th scope="col">처리</th></tr></thead>
            <tbody>
              {p.receipts.length === 0 ? <tr><td colSpan={6} className={table.empty}>아직 받은 것이 없습니다.</td></tr> : p.receipts.map((r, i) => (
                <tr key={`${r.receiptId}-${i}`}>
                  <th scope="row" className={table.nowrap}>{r.receiptNo}{r.originalReceiptId != null && <> <span className={table.badge}>정정</span></>}</th><td className={table.nowrap}>{dateTime(r.arrivedAt)}</td><td className={table.num}>{num(r.receivedQty)}</td><td>{r.incomingWaybillNo ?? "-"}</td><td className={table.nowrap}>관리자 {r.receivedBy}번</td>
                  <td>{write && r.correctable ? <button type="button" className={styles.toolSmall} aria-label={`입고 ${r.receiptNo} 정정`} onClick={show(r)}>정정</button> : "-"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
      {open === "receive" ? <ReceiveDialog p={p} {...close} /> : open === "change" ? <ChangePlanDialog p={p} {...close} /> : open === "stop" ? <StopPlanDialog p={p} {...close} /> : open && <FixReceiptDialog p={p} r={open} {...close} />}
    </>
  );
}
