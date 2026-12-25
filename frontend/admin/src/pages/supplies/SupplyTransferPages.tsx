import { useState } from "react";
import { Link, useParams, useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { label, SUPPLY_LEDGER_REASON, SUPPLY_TRANSFER_STATUS, SUPPLY_UNIT } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, dateTime, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { fetchSupplyTransfer, fetchSupplyTransfers, type SupplyTransferLine } from "../../lib/supplies";
import { ArriveDialog, CancelTransferDialog, FixArrivalDialog, LossDialog } from "./SupplyMoveDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 운영자재 창고 이동 (4차, 30번, IM-1597 A, IC-603 A). 받은 수량에는 분실로 정리한 것도 들어 있어 화면에서는 빼고 보인다
export function SupplyTransferListPage() {
  const [q, setQ] = useSearchParams();
  const all = q.get("all") === "Y";
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["supplyTransfers", all], queryFn: () => fetchSupplyTransfers(!all) });
  return (
    <>
      <Link className={styles.back} to="/supply-stocks">운영자재 재고</Link>
      <h1 className={styles.title}>운영자재 창고 이동</h1>
      <p className={form.small}>보내기는 운영자재 재고의 상세에서 합니다. 최근 200건까지 보입니다.</p>
      <label className={form.check}><input type="checkbox" checked={all} onChange={(e) => setQ(e.target.checked ? { all: "Y" } : {}, { replace: true })} />끝난 것도 보기</label>
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={table.wrap} tabIndex={0} role="region" aria-label="운영자재 이동 목록">
        <table className={table.table}>
          <thead><tr><th scope="col">이동 번호</th><th scope="col">품목</th><th scope="col">보낸 곳 → 받는 곳</th><th scope="col">상태</th><th scope="col" className={table.num}>보냄</th><th scope="col" className={table.num}>받음</th><th scope="col" className={table.num}>이동 중</th><th scope="col">보낸 일시</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={8} /> : !data ? <tr><td colSpan={8} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
              : data.length === 0 ? <tr><td colSpan={8} className={table.empty}>{all ? "이동이 없습니다." : "이동 중인 것이 없습니다."}</td></tr> : data.map((t) => (
                <tr key={t.stockTransferNo}>
                  <th scope="row" className={table.nowrap}><Link to={`/supply-transfers/${t.stockTransferNo}`}>{t.stockTransferNo}</Link></th><td>{t.supplyItemNm}</td><td>{t.fromWarehouseNm} → {t.toWarehouseNm}</td><td className={table.nowrap}>{label(SUPPLY_TRANSFER_STATUS, t.statusCd)}</td>
                  <td className={table.num}>{num(t.sentQty)}{label(SUPPLY_UNIT, t.stockUnitCd)}</td><td className={table.num}>{num(t.receivedQty - t.lostQty)}{t.lostQty > 0 && ` (분실 ${num(t.lostQty)})`}</td><td className={table.num}>{num(t.inTransitQty)}</td><td className={table.nowrap}>{dateTime(t.sentAt)}</td>
                </tr>
              ))}
          </tbody>
        </table>
      </div>
    </>
  );
}

export function SupplyTransferDetailPage() {
  const no = useParams().transferNo!;
  const { data: me } = useMe();
  const [open, setOpen] = useState<"arrive" | "loss" | "cancel" | SupplyTransferLine | null>(null);
  const [notice, setNotice] = useState("");
  const { data: t, error, isLoading, refetch } = useQuery({ queryKey: ["supplyTransfer", no], queryFn: () => fetchSupplyTransfer(no) });
  const back = <Link className={styles.back} to="/supply-transfers">창고 이동 목록</Link>;
  if (isLoading) return <Loading />;
  if (!t) return <>{back}<p className={form.alert} role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></>;
  const write = can(me, "INV_STOCK", "WRITE"), scopes = me?.warehouseScopes ?? [], mine = (w: number) => write && (scopes.includes(-1) || scopes.includes(w));
  const going = t.inTransitQty > 0, to = mine(t.toWarehouseId), from = mine(t.fromWarehouseId), unit = label(SUPPLY_UNIT, t.stockUnitCd);
  const show = (o: typeof open) => () => { setNotice(""); setOpen(o); };
  const close = { onClose: () => setOpen(null), onDone: (x: string) => { setOpen(null); setNotice(x); } };
  return (
    <>
      {back}
      <h1 className={styles.title}>{t.stockTransferNo} <span className={table.badge}>{label(SUPPLY_TRANSFER_STATUS, t.statusCd)}</span></h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 내용입니다.</p>}
      <SectionCard title="이동" tools={going && <>
        {to && <><button type="button" className={styles.toolSmall} onClick={show("arrive")}>도착 받기</button><button type="button" className={styles.toolSmall} onClick={show("loss")}>나머지를 분실로 정리</button></>}
        {from && t.receivedQty === 0 && <button type="button" className={styles.toolSmall} onClick={show("cancel")}>이동 취소</button>}
      </>}>
        <InfoList rows={[
          ["품목", `${t.supplyItemCd} ${t.supplyItemNm}`], ["보낸 곳", t.fromWarehouseNm], ["받는 곳", t.toWarehouseNm], ["보낸 수량", `${num(t.sentQty)}${unit}`], ["받은 수량", `${num(t.receivedQty - t.lostQty)}${unit}`], ["분실로 정리", `${num(t.lostQty)}${unit}`], ["이동 중", `${num(t.inTransitQty)}${unit}`],
          ["보낸 사람", `관리자 ${t.sentBy}번, ${dateTime(t.sentAt)}`], ["메모", t.reasonNoteCn ?? "-"],
        ]} />
        {going && !to && write && <p className={form.small}>받기와 분실 정리는 {t.toWarehouseNm} 담당이 합니다.</p>}
        {going && from && t.receivedQty > 0 && <p className={form.small}>받은 수량이 있어 취소할 수 없습니다. 잘못 적은 도착이면 {t.toWarehouseNm} 담당이 먼저 0으로 정정합니다.</p>}
      </SectionCard>
      <SectionCard title="원장">
        <div className={table.wrap} tabIndex={0} role="region" aria-label="이동 원장">
          <table className={table.table}>
            <thead><tr><th scope="col">일자</th><th scope="col">창고</th><th scope="col">내용</th><th scope="col" className={table.num}>증감</th><th scope="col">메모</th><th scope="col">적은 사람</th><th scope="col">처리</th></tr></thead>
            <tbody>
              {t.lines.map((l) => (
                <tr key={l.supplyLedgerId}>
                  <td className={table.nowrap}>{date(l.businessDt)}</td><td className={table.nowrap}>{l.warehouseId === t.fromWarehouseId ? t.fromWarehouseNm : t.toWarehouseNm}</td>
                  <td>{l.adjustmentDetailReasonCd === "TRANSFER_LOSS" ? "이동 중 분실" : label(SUPPLY_LEDGER_REASON, l.supplyLedgerReasonCd)}{l.reversedSupplyLedgerId != null && <> <span className={table.badge}>#{l.reversedSupplyLedgerId} 되돌림</span></>}</td>
                  <td className={table.num}>{l.normalDeltaQty > 0 ? "+" : ""}{num(l.normalDeltaQty)}</td><td>{l.reasonNoteCn ?? "-"}</td><td className={table.nowrap}>관리자 {l.createdBy}번{l.approvedByAdminUserId != null && <><br /><span className={styles.muted}>요청 {l.requestedByAdminUserId}번, 승인 {l.approvedByAdminUserId}번</span></>}</td>
                  <td>{to && t.canceledYn !== "Y" && l.correctableYn === "Y" ? <button type="button" className={styles.toolSmall} aria-label={`원장 ${l.supplyLedgerId} 정정`} onClick={show(l)}>정정</button> : "-"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
      {open === "arrive" ? <ArriveDialog t={t} {...close} /> : open === "loss" ? <LossDialog t={t} {...close} /> : open === "cancel" ? <CancelTransferDialog t={t} {...close} /> : open && <FixArrivalDialog t={t} l={open} {...close} />}
    </>
  );
}
