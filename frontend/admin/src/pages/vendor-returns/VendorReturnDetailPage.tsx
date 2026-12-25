import { useState } from "react";
import { Link, useLocation, useParams } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { label, PURCHASE_LEDGER_EVENT, VENDOR_RETURN_FAULT, VENDOR_RETURN_STATUS, VENDOR_RETURN_TYPE } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { dateTime, money, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { downloadDeductionNotice, fetchVendorReturn, itemName } from "../../lib/vendorReturns";
import { ActionButtons } from "../purchase-orders/PurchaseOrderDetailPage";
import { AgreeDialog, ApproveReturnDialog, CancelReturnDialog, ReceivedDialog, SettleDialog } from "./VendorReturnDialogs";
import { qtyDiffers } from "./VendorReturnListPage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 업체 반품 상세 (4차, 30번, 태그 트리 관리자화면_4차확장/01 4-7). 재고와 대금이 지금 줄었는지를 글로 보인다.
type Open = "agree" | "approve" | "cancel" | "received" | "settle";

export function VendorReturnDetailPage() {
  const { returnNo = "" } = useParams();
  const { data: me } = useMe();
  const from = useLocation().state as { notice?: string; failed?: string } | null;
  const { data: r, error, isLoading, refetch } = useQuery({ queryKey: ["vendorReturn", returnNo], queryFn: () => fetchVendorReturn(returnNo) });
  const [open, setOpen] = useState<Open | null>(null);
  const [notice, setNotice] = useState(from?.notice ?? "");
  const [failed, setFailed] = useState(from?.failed ?? "");
  const file = useMutation({ mutationFn: () => downloadDeductionNotice(returnNo) });
  const back = <Link className={styles.back} to="/vendor-returns">업체 반품 목록</Link>;
  if (isLoading) return <Loading />;
  if (!r)
    return (
      <>
        {back}
        <p className={form.alert} role="alert">{isApiError(error) && error.status === 404 ? "업체 반품이 없습니다." : errorText(error)}</p>
        <button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button>
      </>
    );
  const st = r.vendorReturnStatusCd, goods = r.vendorReturnTypeCd !== "DEDUCT_ONLY", diff = qtyDiffers(r);
  const steps = (goods ? [["DRAFT", "작성"], ["APPROVED", "승인"], ["CARRIED_OUT", "창고에서 내보냄"], ["COMPLETED", "완료"]] : [["DRAFT", "작성"], ["COMPLETED", "승인과 차감"]]) as [string, string][];
  const at = steps.findIndex(([c]) => c === st), out = r.disposal.reduce((n, x) => n + x.disposedQty, 0);
  const show = (o: Open) => () => { setNotice(""); setFailed(""); setOpen(o); };
  const close = { r, onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  const pay = can(me, "SCM_SUPPLIER_PAYMENT");
  return (
    <>
      {back}
      <h1 className={styles.title}>{r.vendorReturnNo} <span className={table.badge}>{label(VENDOR_RETURN_STATUS, st)}</span>{diff && <span className={table.badgeStrong}>수량 다름</span>}</h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {failed && <p className={form.alert} role="alert">{failed}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 내용입니다.</p>}
      {st === "CANCELED" && <p className={form.notice}>취소한 반품입니다. {r.cancelReasonCn}</p>}
      <SectionCard title="진행">
        {st !== "CANCELED" && <ol className={styles.steps}>{steps.map(([c, t], i) => <li key={c} className={i < at || (i === at && c === "COMPLETED") ? styles.stepDone : i === at ? styles.stepOn : undefined} aria-current={i === at ? "step" : undefined}><span>{i + 1} {t}{i < at && " ✓"}</span></li>)}</ol>}
        <div className={styles.gapTop}>
          {st === "APPROVED" && <p>물류에서 내보내기를 기다립니다.</p>}
          {diff && st === "CARRIED_OUT" && <p className={form.alert}>{num(r.returnQty)}장을 보냈는데 {num(r.supplierReceivedQty)}장을 받았다고 합니다. 작성자가 아닌 사람이 정리하고 승인해야 합니다.</p>}
          <ActionButtons actions={r.actions} list={[["agree", r.supplierAgreedAt ? "합의 일시 고치기" : "협력사 합의 적기", show("agree")], ["approve", "승인", show("approve")], ["received", "협력사가 받은 수량 적기", show("received")], ["settle", "차이 정리하고 승인", show("settle")], ["cancel", "반품 취소", show("cancel")]]} />
        </div>
      </SectionCard>
      {goods && (
        <SectionCard title="수량">
          <InfoList rows={[["돌려보내기로 한 수량", `${num(r.returnQty)}장`], ["창고에서 내보낸 수량", r.disposal.length ? `${num(out)}장` : "아직 내보내지 않음"], ["협력사가 받은 수량", r.supplierReceivedQty == null ? "아직 적지 않음" : <>{num(r.supplierReceivedQty)}장, {dateTime(r.supplierReceivedAt)}{diff && <span className={table.badgeStrong}>{num(r.returnQty - r.supplierReceivedQty)}장 모자람</span>}</>]]} />
        </SectionCard>
      )}
      <SectionCard title="재고와 대금">
        <div className={table.wrap} tabIndex={0} role="region" aria-label="재고와 대금의 지금 상태">
          <table className={table.table}>
            <thead><tr><th scope="col">무엇</th><th scope="col">지금</th><th scope="col">근거</th></tr></thead>
            <tbody>
              {goods && r.disposal.length === 0 && <tr><th scope="row">불량 재고</th><td>아직 줄지 않음</td><td>-</td></tr>}
              {r.disposal.map((x, i) => <tr key={i}><th scope="row">불량 재고</th><td>{num(x.disposedQty)}장 줄어듦</td><td>처분 {x.disposalNo}, 로트 {x.stockLotNo ?? "-"}, {dateTime(x.carriedOutAt)} {x.carriedOutByAdminNm}</td></tr>)}
              {r.ledgers.length === 0 && <tr><th scope="row">협력사 대금</th><td>{r.vendorReturnTypeCd === "RETURN_REPLACE" ? "깎지 않음 (다시 받음)" : "아직 깎지 않음"}</td><td>-</td></tr>}
              {r.ledgers.map((l) => (
                <tr key={l.purchaseLedgerId}><th scope="row">협력사 대금</th><td>{label(PURCHASE_LEDGER_EVENT, l.purchaseLedgerEventCd)} {money(l.foreignAmt ?? l.krwAmt, l.currencyCd)}</td>
                  <td>원장 #{l.purchaseLedgerId}, {dateTime(l.occurredAt)}{l.supplierPaymentNo && <>, 지급 {pay ? <Link to={`/supplier-payments/${l.supplierPaymentNo}`}>{l.supplierPaymentNo}</Link> : l.supplierPaymentNo}</>}</td></tr>
              ))}
            </tbody>
          </table>
        </div>
      </SectionCard>
      <SectionCard title="내용" tools={r.deductionNoticeFileYn === "Y" && <button type="button" className={styles.toolSmall} disabled={file.isPending} onClick={() => file.mutate()}>감액 서면 PDF 받기</button>}>
        {file.error && <p className={form.alert} role="alert">{errorText(file.error)}</p>}
        <InfoList rows={[
          ["협력사", can(me, "SCM_SUPPLIER") ? <Link to={`/suppliers/${r.supplierVendorId}`}>{r.supplierNm}</Link> : r.supplierNm], ["발주", <Link key="o" to={`/purchase-orders/${r.purchaseOrderNo}`}>{r.purchaseOrderNo}</Link>], ["입고", r.receiptNo ?? "-"], ["상품", `${itemName(r)} (${r.skuNo})`],
          ["종류", label(VENDOR_RETURN_TYPE, r.vendorReturnTypeCd)], ["책임", label(VENDOR_RETURN_FAULT, r.faultCd)], ["까닭", r.returnReasonCn], ["깎을 금액", money(r.deductionAmt, r.currencyCd)], ...(r.agreedDeductionAmt != null ? [["합의한 최종 금액", money(r.agreedDeductionAmt, r.currencyCd)] as [string, string]] : []),
          ...(r.purchaseRateVal != null ? [["산 날의 환율 (원장에 쓰는 것)", num(r.purchaseRateVal)], ["합의한 날의 환율", r.agreedRateVal == null ? "합의 전이거나 고시가 없음" : num(r.agreedRateVal)]] as [string, string][] : []),
          ["하도급법", r.subcontractActAppliedYn === "Y" ? "적용" : "적용 안 됨"], ["협력사 합의", r.supplierAgreedAt ? dateTime(r.supplierAgreedAt) : "합의 전"], ...(r.qtyDifferenceResolutionCn ? [["수량 차이를 정리한 방법", r.qtyDifferenceResolutionCn] as [string, string]] : []),
          ...(r.deductionNoticeIssuedAt ? [["감액 서면", `${dateTime(r.deductionNoticeIssuedAt)}에 줌, 조건 ${r.deductionConditionKeyVal}`] as [string, string]] : []),
        ]} />
      </SectionCard>
      <SectionCard title="결재">
        <InfoList rows={[["작성", `${r.processedByAdminNm}, ${dateTime(r.createdAt)}`], ["승인", r.approvedByAdminNm ? `${r.approvedByAdminNm}, ${dateTime(r.approvedAt)}` : "-"], ["수량 차이 승인", r.differenceApprovedByAdminNm ?? "-"]]} />
      </SectionCard>
      <SectionCard title="이력">
        <div className={table.wrap} tabIndex={0} role="region" aria-label="업체 반품 상태 이력">
          <table className={table.table}>
            <thead><tr><th scope="col">일시</th><th scope="col">바뀐 상태</th><th scope="col">까닭</th><th scope="col">처리한 사람</th></tr></thead>
            <tbody>{r.statusHistory.map((h, i) => <tr key={i}><td className={table.nowrap}>{dateTime(h.changedAt)}</td><td className={table.nowrap}>{h.beforeStatusCd ? `${label(VENDOR_RETURN_STATUS, h.beforeStatusCd)} → ` : ""}{label(VENDOR_RETURN_STATUS, h.afterStatusCd)}</td><td>{h.reasonCn ?? "-"}</td><td className={table.nowrap}>{h.adminNm ?? "-"}</td></tr>)}</tbody>
          </table>
        </div>
      </SectionCard>
      {open === "agree" && <AgreeDialog {...close} />}
      {open === "approve" && <ApproveReturnDialog {...close} />}
      {open === "cancel" && <CancelReturnDialog {...close} />}
      {open === "received" && <ReceivedDialog {...close} />}
      {open === "settle" && <SettleDialog {...close} />}
    </>
  );
}
