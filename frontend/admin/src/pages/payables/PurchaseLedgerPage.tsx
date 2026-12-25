import { useState } from "react";
import { Link } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { COMPANY_BANK_ACCOUNT, label, PURCHASE_DEDUCTION_REASON, PURCHASE_LEDGER_EVENT } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, dateTime, money, num, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { downloadRefundProof, fetchPayable, fetchPayableSuppliers, currencyOf, fetchSettlement, ledgerMoney, productName, type CurrencyAmount, type LedgerRow } from "../../lib/supplierPayments";
import { useSearchForm } from "../../lib/useSearchForm";
import { PayableTabs } from "./PayableTabs";
import { RefundDialog, ReverseRefundDialog } from "./SupplierRefundDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 대금 원장 (4차, 30번, 태그 트리 관리자화면_4차확장/01 4-2). 협력사를 고르면 아직 담지 않은 대금과 발주 줄마다의 수량·금액을 보인다. 더하기는 모두 서버가 한다.
export function PurchaseLedgerPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(["supplierId", "purchaseOrderNo"] as const, () => ({}));
  const supplierId = sf.query.get("supplierId") ?? "", orderNo = sf.query.get("purchaseOrderNo") ?? "";
  const suppliers = useQuery({ queryKey: ["payableSuppliers"], queryFn: fetchPayableSuppliers });
  const payable = useQuery({ queryKey: ["payable", supplierId], queryFn: () => fetchPayable(supplierId), enabled: !!supplierId });
  const settle = useQuery({ queryKey: ["settlement", supplierId, orderNo], queryFn: () => fetchSettlement(supplierId, orderNo), enabled: !!supplierId });
  const write = can(me, "SCM_SUPPLIER_PAYMENT", "WRITE");
  const [refund, setRefund] = useState(false), [reverse, setReverse] = useState<LedgerRow | null>(null), [notice, setNotice] = useState("");
  const proof = useMutation({ mutationFn: downloadRefundProof });
  const owed = (payable.data?.amounts ?? []).filter((a) => (a.refundableAmt ?? 0) > 0), krwOwed = owed.find((a) => a.currencyCd === "KRW")?.refundableAmt ?? 0;
  const done = (t: string) => { setRefund(false); setReverse(null); setNotice(t); };
  const reload = () => { void suppliers.refetch(); if (supplierId) { void payable.refetch(); void settle.refetch(); } };
  const ledgers = (payable.data?.ledgers ?? []).filter((l) => !orderNo || l.purchaseOrderNo === orderNo);
  const fail = (q: { error: unknown; refetch: () => unknown }, cols: number) => (
    <tr><td colSpan={cols} className={table.empty}><p role="alert">{errorText(q.error)}</p><button type="button" className={styles.tool} onClick={() => void q.refetch()}>다시 시도</button></td></tr>
  );
  return (
    <>
      <h1 className={styles.title}>협력사 대금</h1>
      <PayableTabs />
      <section>
        <h2>협력사별 갚을 돈</h2>
        <div className={table.wrap} tabIndex={0} role="region" aria-label="협력사별 갚을 돈">
          <table className={table.table}>
            <thead><tr><th scope="col">협력사</th><th scope="col" className={table.num}>담을 수 있는 금액</th><th scope="col" className={table.num}>아직 못 담는 금액</th><th scope="col">가장 가까운 법정 기한</th><th scope="col">지급</th></tr></thead>
            <tbody>
              {suppliers.isLoading ? <LoadingRow cols={5} /> : !suppliers.data ? fail(suppliers, 5) : suppliers.data.length === 0 ? <tr><td colSpan={5} className={table.empty}>지급에 담지 않은 대금이 없습니다.</td></tr> : suppliers.data.map((s) => (
                <tr key={s.supplierVendorId}>
                  <th scope="row"><Link to={`/purchase-ledger?supplierId=${s.supplierVendorId}`}>{s.supplierNm}</Link></th>
                  <td className={table.num}><Amounts list={s.amounts} krw={s.payableAmt} k="payableAmt" /></td><td className={table.num}><Amounts list={s.amounts} krw={s.uninspectedAmt} k="uninspectedAmt" /></td>
                  <td className={table.nowrap}>{date(s.nearestLegalDueDt)}{s.legalOverdue && <span className={table.badgeStrong}>지남</span>}</td>
                  <td className={table.nowrap}>{write ? <Link to={`/supplier-payments/new?supplierId=${s.supplierVendorId}`}>지급 작성</Link> : "-"}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <p className={form.small}>아직 못 담는 금액은 검수 전이거나 어떻게 할지 정하지 않은 불량입니다. 법정 기한은 검수와 상관없이 받은 날부터 셉니다.</p>
      </section>
      <form className={styles.filters} aria-label="대금 원장 검색" onSubmit={sf.submit(reload)}>
        <SelectField label="협력사" value={sf.draft.supplierId} onChange={(v) => sf.set("supplierId", v)} empty="고르세요" list={(suppliers.data ?? []).map((s) => [String(s.supplierVendorId), s.supplierNm] as const)} />
        <label className={form.field}><span>발주 번호</span><input className={form.control} maxLength={30} value={sf.draft.purchaseOrderNo} onChange={(e) => sf.set("purchaseOrderNo", e.target.value)} /></label>
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={payable.isFetching}>{payable.isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {!supplierId ? <p>협력사를 고르면 대금과 발주 줄마다의 수량이 나옵니다.</p> : (
        <>
          {notice && <p className={form.notice} role="status">{notice}</p>}
          {owed.length > 0 && (
            <div className={form.notice}>
              <p>협력사에게 돌려받을 돈이 남아 있습니다: {owed.map((a) => money(a.refundableAmt, a.currencyCd)).join(", ")} (부가세 빼고). 다음 지급에서 빼거나, 돈으로 돌려받으면 적습니다.</p>
              {krwOwed > 0 && write && <button type="button" className={styles.tool} onClick={() => { setNotice(""); setRefund(true); }}>돌려받은 돈 적기</button>}
              {owed.some((a) => a.currencyCd !== "KRW") && <p className={form.small}>외화로 돌려받은 돈은 아직 적을 수 없습니다. 다음 지급에서 빼세요.</p>}
            </div>
          )}
          <section>
            <h2>아직 지급에 담지 않은 대금</h2>
            {proof.error && <p className={form.alert} role="alert">{errorText(proof.error)}</p>}
            <div className={table.wrap} tabIndex={0} role="region" aria-label="대금 원장">
              <table className={table.table}>
                <thead><tr><th scope="col">발생 일시</th><th scope="col">발주 번호</th><th scope="col">상품</th><th scope="col">사건</th><th scope="col" className={table.num}>수량</th><th scope="col" className={table.num}>금액</th><th scope="col">근거</th><th scope="col">담을 수 있나</th></tr></thead>
                <tbody>
                  {payable.isLoading ? <LoadingRow cols={8} /> : !payable.data ? fail(payable, 8) : ledgers.length === 0 ? <tr><td colSpan={8} className={table.empty}>조건에 맞는 대금이 없습니다.</td></tr> : ledgers.map((l) => (
                    <tr key={l.purchaseLedgerId}>
                      <LedgerCells l={l} order={can(me, "SCM_PURCHASE_ORDER")} />
                      <td>{l.purchaseLedgerEventCd === "SUPPLIER_REFUND" && (
                        <span className={styles.rowTools}>
                          <button type="button" className={styles.toolSmall} disabled={proof.isPending} onClick={() => proof.mutate(l.purchaseLedgerId)}>은행 증빙 PDF</button>
                          {write && l.correctedByLedgerId == null && <button type="button" className={styles.toolSmall} onClick={() => { setNotice(""); setReverse(l); }}>잘못 적음</button>}
                        </span>
                      )}{l.blockedReason ?? "담을 수 있음"}{l.deemedQty > 0 && <span className={table.badgeStrong}>합격 간주 {num(l.deemedQty)}장</span>}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <p className={form.small}>원장의 행은 고치거나 지우지 않습니다. 틀린 것은 정정 행이 더해집니다.</p>
          </section>
          <section>
            <h2>발주 줄마다</h2>
            <div className={table.wrap} tabIndex={0} role="region" aria-label="발주 줄마다의 수량과 금액">
              <table className={table.table}>
                <thead>
                  <tr>
                    <th scope="col">발주 번호</th><th scope="col">상품</th>
                    {["발주", "받음", "검수 완료", "검수 전", "불량", "다시 받음", "매입", "차감", "치른 금액", "처리 중", "남은 금액"].map((t) => <th key={t} scope="col" className={table.num}>{t}</th>)}
                  </tr>
                </thead>
                <tbody>
                  {settle.isLoading ? <LoadingRow cols={13} /> : !settle.data ? fail(settle, 13) : settle.data.length === 0 ? <tr><td colSpan={13} className={table.empty}>대금이 생긴 발주가 없습니다.</td></tr> : settle.data.map((r) => (
                    <tr key={`${r.purchaseOrderNo}-${r.purchaseOrderLineSn}`}>
                      <td className={table.nowrap}>{r.purchaseOrderNo}</td><th scope="row">{productName(r)}</th>
                      {[r.orderedQty, r.receivedQty, r.inspectedQty, r.uninspectedQty, r.defectiveQty, r.replacementQty].map((n, i) => <td key={i} className={table.num}>{num(n)}</td>)}
                      {[r.purchasedAmt, r.deductedAmt, r.paidAmt, r.inProgressAmt, r.unpaidAmt].map((n, i) => <td key={i} className={table.num}>{money(n, r.currencyCd)}</td>)}
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <p className={form.small}>금액에는 부가세가 없습니다. 다시 받은 수량은 대체 납품이라 대금이 없습니다. 처리 중인 금액은 남은 금액에도 들어 있습니다.</p>
          </section>
        </>
      )}
      {refund && supplierId && <RefundDialog supplierId={supplierId} supplierNm={suppliers.data?.find((s) => String(s.supplierVendorId) === supplierId)?.supplierNm ?? "-"} left={krwOwed} onClose={() => setRefund(false)} onDone={done} />}
      {reverse && <ReverseRefundDialog l={reverse} onClose={() => setReverse(null)} onDone={done} />}
    </>
  );
}

/** 통화마다 한 줄. 통화별 합계가 없는 응답이면 원화만 */
function Amounts({ list, krw, k }: { list?: CurrencyAmount[]; krw: number; k: "payableAmt" | "uninspectedAmt" }) {
  const rows = (list ?? []).filter((a) => a[k] !== 0);
  return rows.length === 0 ? won(list ? 0 : krw) : rows.map((a) => <div key={a.currencyCd}>{money(a[k], a.currencyCd)}</div>);
}

/** 원장 한 줄의 앞 일곱 칸. 원장, 지급 작성, 지급 상세가 함께 쓴다 */
export function LedgerCells({ l, order }: { l: LedgerRow; order: boolean }) {
  return (
    <>
      <td className={table.nowrap}>{dateTime(l.occurredAt)}</td>
      <td className={table.nowrap}>{order ? <Link to={`/purchase-orders/${l.purchaseOrderNo}`}>{l.purchaseOrderNo}</Link> : l.purchaseOrderNo}</td>
      <td>{productName(l)}</td>
      <td className={table.nowrap}>
        {label(PURCHASE_LEDGER_EVENT, l.purchaseLedgerEventCd)}{l.deductionReasonCd && ` (${label(PURCHASE_DEDUCTION_REASON, l.deductionReasonCd)})`}
        {l.correctedByLedgerId != null && <span className={table.badge}>정정됨</span>}
        {l.originalPurchaseLedgerId != null && <span className={styles.muted}> 원래 행 #{l.originalPurchaseLedgerId}</span>}
      </td>
      <td className={table.num}>{num(l.ledgerQty)}</td>
      <td className={table.num}>{ledgerMoney(l)}{currencyOf(l) !== "KRW" && <><br /><small className={styles.muted}>{won(l.krwAmt)}, 산 날 환율 {num(l.exchangeRateVal)}</small></>}</td>
      <td className={table.nowrap}>{l.purchaseLedgerEventCd === "SUPPLIER_REFUND" ? <>통장 {won(l.bankReceivedAmt)}, {label(COMPANY_BANK_ACCOUNT, l.companyAccountCd)}<br />보낸 계좌 ****{l.counterpartLast4}</> : l.vendorReturnNo ? (order ? <Link to={`/vendor-returns/${l.vendorReturnNo}`}>{l.vendorReturnNo}</Link> : l.vendorReturnNo) : (l.billOfLadingNo ?? l.receiptNo ?? "-")}</td>
    </>
  );
}
