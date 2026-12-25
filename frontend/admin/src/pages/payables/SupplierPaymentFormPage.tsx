import { useState, type FormEvent } from "react";
import { Link, useNavigate, useParams, useSearchParams } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { Loading, LoadingRow } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { label, SUPPLIER_PAYMENT_DUE_BASE, SUPPLIER_PAYMENT_TYPE } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { date, money, num, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import {
  createPayment, currencyOf, editPayment, fetchPayable, fetchPayableSuppliers, fetchPayment, ledgerMoney, productName, quotePayment, splitLedger, usePaymentAction, type PayableRow, type PaymentDetail, type PaymentForm, type Quote,
} from "../../lib/supplierPayments";
import { Forbidden } from "../MenuPage";
import { LedgerCells } from "./PurchaseLedgerPage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 지급 작성·고치기 (4차, 30번, 태그 트리 관리자화면_4차확장/01 4-4, IM-1591 A).
// 처음에는 서버가 고른 것(preselect: 검수를 마친 확정, 승인된 차감, 정정 짝)만 골라 둔다. 금액은 [금액 확인]을 눌러 서버가 계산한 뒤에만 저장한다.
const OPEN_TYPES = SUPPLIER_PAYMENT_TYPE.filter(([c]) => ["MONTHLY", "BALANCE", "NETTING"].includes(c));

export function SupplierPaymentNewPage() {
  const { data: me } = useMe();
  const [q] = useSearchParams();
  if (!can(me, "SCM_SUPPLIER_PAYMENT", "WRITE")) return <Forbidden />;
  return <PaymentEditor firstSupplier={q.get("supplierId") ?? ""} />;
}

export function SupplierPaymentEditPage() {
  const { paymentNo = "" } = useParams();
  const { data: me } = useMe();
  const { data: p, error, isLoading } = useQuery({ queryKey: ["supplierPayment", paymentNo], queryFn: () => fetchPayment(paymentNo), refetchOnWindowFocus: false });
  if (!can(me, "SCM_SUPPLIER_PAYMENT", "WRITE")) return <Forbidden />;
  if (isLoading) return <Loading />;
  const back = <Link className={styles.back} to={`/supplier-payments/${paymentNo}`}>지급 상세</Link>;
  if (!p) return <>{back}<p className={form.alert} role="alert">{errorText(error)}</p></>;
  if (p.actions.edit !== null) return <>{back}<h1 className={styles.title}>{p.supplierPaymentNo}</h1><p className={form.notice}>{p.actions.edit ?? "작성 상태인 지급만 고칠 수 있습니다."}</p></>;
  return <PaymentEditor p={p} firstSupplier={String(p.supplierVendorId)} />;
}

function PaymentEditor({ p, firstSupplier }: { p?: PaymentDetail; firstSupplier: string }) {
  const navigate = useNavigate();
  const { data: me } = useMe();
  const [supplier, setSupplier] = useState(firstSupplier);
  const [type, setType] = useState(p?.supplierPaymentTypeCd ?? "");
  const [agreed, setAgreed] = useState(p?.agreedPaymentDt ?? "");
  const [picked, setPicked] = useState<Set<number> | null>(null);   // null이면 처음 고른 것 그대로
  const [quote, setQuote] = useState<Quote | null>(null);
  const [notice, setNotice] = useState("");
  const [split, setSplit] = useState<PayableRow | null>(null);
  const suppliers = useQuery({ queryKey: ["payableSuppliers"], queryFn: fetchPayableSuppliers });
  const payable = useQuery({ queryKey: ["payable", supplier], queryFn: () => fetchPayable(supplier), enabled: !!supplier, refetchOnWindowFocus: false });
  const list = (suppliers.data ?? []).map((s) => [String(s.supplierVendorId), s.supplierNm] as const);
  if (p && !list.some(([id]) => id === supplier)) list.unshift([supplier, p.supplierNm]);

  const mine: PayableRow[] = (p?.ledgers ?? []).map((l) => ({ ...l, payableQty: l.ledgerQty, deemedQty: 0, preselect: true }));   // 이미 이 지급에 담긴 대금
  const rows = [...mine, ...(payable.data?.ledgers ?? [])];
  const free = new Map(rows.map((l) => [l.purchaseLedgerId, l]));
  const ready = rows.filter((l) => l.preselect);
  const first = p ? mine : ready.filter((l) => currencyOf(l) === currencyOf(ready[0]));   // 한 지급에는 한 통화만
  const chosen = new Set([...(picked ?? first.map((l) => l.purchaseLedgerId))].filter((id) => free.has(id)));
  const currency = rows.filter((l) => chosen.has(l.purchaseLedgerId)).map(currencyOf)[0];
  // 보낼 돈이 0원인지 미리 알려 주기만 한다. 서로 지움이 되는지는 서버가 다시 계산해 정한다
  const zero = currency === "KRW" && rows.filter((l) => chosen.has(l.purchaseLedgerId)).reduce((s, l) => s + l.krwAmt, 0) === 0, net = type === "NETTING";
  const mixed = new Set(rows.map(currencyOf)).size > 1;
  const choose = (next: Set<number>, text = "") => { setPicked(next); setQuote(null); setNotice(text); };
  const toggle = (l: PayableRow) => {
    const next = new Set(chosen), on = !next.has(l.purchaseLedgerId);
    // 정정된 대금은 원래 줄과 되돌린 줄이 짝이다
    const pair = [l.originalPurchaseLedgerId, l.correctedByLedgerId].filter((id): id is number => id != null && free.has(id));
    [l.purchaseLedgerId, ...pair].forEach((id) => (on ? next.add(id) : next.delete(id)));
    choose(next, pair.length > 0 ? `짝이 되는 정정 줄도 함께 ${on ? "골랐습니다" : "뺐습니다"}.` : "");
  };
  const body = (): PaymentForm => ({ supplierVendorId: Number(supplier), supplierPaymentTypeCd: type, agreedPaymentDt: agreed || null, purchaseLedgerIds: [...chosen], seenSupplyAmt: quote?.supplyAmt ?? null });
  const price = useMutation({
    mutationFn: () => quotePayment(body(), p?.supplierPaymentNo),
    onSuccess: setQuote,
    onError: (e) => { setQuote(null); if (isApiError(e) && e.status === 409) void payable.refetch(); },
  });
  const save = usePaymentAction(() => (p ? editPayment(p.supplierPaymentNo, p.rowVer, body()) : createPayment(body())), (d: PaymentDetail) =>
    navigate(`/supplier-payments/${d.supplierPaymentNo}`, { replace: true, state: { notice: p ? "담을 대금을 고쳤습니다." : "지급을 작성했습니다. 아직 결재 전입니다." } }));
  const error = save.error ?? price.error;
  const stuck = isApiError(error) && Array.isArray(error.body?.ledgers) ? (error.body.ledgers as number[]) : [];   // 서버가 막은 줄
  const missing = stuck.filter((id) => free.has(id) && !chosen.has(id));
  const ok = !!quote && !!type && !!agreed && (net || !quote.legalDueDt || agreed <= quote.legalDueDt);
  const submit = (e: FormEvent) => { e.preventDefault(); if (ok && !save.isPending) save.mutate(undefined); };

  return (
    <>
      <Link className={styles.back} to={p ? `/supplier-payments/${p.supplierPaymentNo}` : "/supplier-payments"}>{p ? "지급 상세" : "지급 목록"}</Link>
      <h1 className={styles.title}>{p ? `${p.supplierPaymentNo} 고치기` : "지급 작성"}</h1>
      <form onSubmit={submit} aria-label="지급">
        <SectionCard title="협력사와 종류">
          <div className={styles.dialogForm}>
            <SelectField label="협력사" value={supplier} onChange={(v) => { setSupplier(v); setPicked(null); setQuote(null); setNotice(""); }} list={list} empty="고르세요" disabled={!!p} />
            <SelectField label="종류" value={type} onChange={(v) => { setType(v); if ((v === "NETTING") !== net) { setQuote(null); price.reset(); } }} list={OPEN_TYPES} empty="고르세요" />
            <label className={form.field}><span>약정 지급일</span><input type="date" className={form.control} max={net ? undefined : quote?.legalDueDt ?? undefined} value={agreed} onChange={(e) => setAgreed(e.target.value)} /></label>
            {net && <p className={form.small}>돌려받은 돈과 차감의 합이 0원일 때 원장을 닫는 종류입니다. 보내는 돈과 계좌가 없고, 요청한 사람이 아닌 승인자가 승인하면 끝납니다.</p>}
            {!net && quote?.legalDueDt && <p className={form.small}>법정 기한 {date(quote.legalDueDt)}보다 늦을 수 없습니다.</p>}
          </div>
        </SectionCard>
        <SectionCard title="담을 대금">
          {!supplier ? <p>협력사를 고르면 담을 수 있는 대금이 나옵니다.</p> : (
            <>
              <p className={form.small}>검수를 마친 대금과 승인된 차감만 미리 골라 두었습니다. 원장의 금액은 고칠 수 없습니다.{mixed && " 한 지급에는 한 통화만 담습니다. 다른 통화를 담으려면 고른 것을 먼저 빼세요."}</p>
              <div className={table.wrap} tabIndex={0} role="region" aria-label="담을 대금">
                <table className={table.table}>
                  <thead><tr><th scope="col">담기</th><th scope="col">발생 일시</th><th scope="col">발주 번호</th><th scope="col">상품</th><th scope="col">사건</th><th scope="col" className={table.num}>수량</th><th scope="col" className={table.num}>금액</th><th scope="col">근거</th><th scope="col">법정 기한</th><th scope="col">확인할 것</th></tr></thead>
                  <tbody>
                    {payable.isLoading ? <LoadingRow cols={10} /> : payable.error && !payable.data ? (
                      <tr><td colSpan={10} className={table.empty}><p role="alert">{errorText(payable.error)}</p><button type="button" className={styles.tool} onClick={() => void payable.refetch()}>다시 시도</button></td></tr>
                    ) : rows.length === 0 ? <tr><td colSpan={10} className={table.empty}>이 협력사에 담을 대금이 없습니다.</td></tr> : rows.map((l) => {
                      const why = `why-${l.purchaseLedgerId}`, d = l.deliveryKey ? payable.data?.deliveries[l.deliveryKey] : undefined;
                      return (
                        <tr key={l.purchaseLedgerId} aria-invalid={stuck.includes(l.purchaseLedgerId) || undefined}>
                          <td><input type="checkbox" aria-label={`${productName(l)} ${ledgerMoney(l)} 담기`} aria-describedby={why} checked={chosen.has(l.purchaseLedgerId)} disabled={!chosen.has(l.purchaseLedgerId) && (!!l.blockedReason || (!!currency && currencyOf(l) !== currency))} onChange={() => toggle(l)} /></td>
                          <LedgerCells l={l} order={can(me, "SCM_PURCHASE_ORDER")} />
                          <td className={table.nowrap}>{date(l.legalDueDt)}</td>
                          <td id={why}>
                            {stuck.includes(l.purchaseLedgerId) && <span className={table.badgeStrong}>확인 필요</span>}
                            {l.blockedReason && <p className={form.small}>{l.blockedReason}</p>}
                            {d && d.undecided > 0 && <span className={table.badge}>불량 {num(d.undecided)}장 처리 전</span>}
                            {l.deemedQty > 0 && <p className={form.small}><span className={table.badgeStrong}>합격 간주 {num(l.deemedQty)}장</span> 검사 결과를 제때 알리지 않아 대금만 열렸습니다. 실제 검수는 끝나지 않았습니다.</p>}
                            {l.blockedReason && l.payableQty > 0 && <button type="button" className={styles.toolSmall} onClick={() => setSplit(l)}>검수한 {num(l.payableQty)}장만 담기</button>}
                            {l.purchaseLedgerEventCd === "DEDUCTION" && !chosen.has(l.purchaseLedgerId) && <p className={form.small}>차감을 빼면 협력사에 더 보내게 됩니다.</p>}
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
              <p role="status">고른 대금 {num(chosen.size)}건. {notice}</p>
            </>
          )}
        </SectionCard>
        <SectionCard title="보낼 돈">
          <div aria-live="polite">
            {quote ? (
              <InfoList rows={[
                [net ? "돌려받은 돈과 되돌린 줄" : "매입", money(quote.purchasedAmt, quote.currencyCd)], ["차감", money(quote.deductedAmt, quote.currencyCd)], ["공급가액", money(quote.supplyAmt, quote.currencyCd)],
                ...(currencyOf(quote) === "KRW" ? [[net ? "협력사가 돌려준 세액" : "제안 세액 (10%)", won(quote.suggestedVatAmt)] as [string, string]] : [["매입한 날의 원화 합계", won(quote.ledgerTotalKrwAmt)] as [string, string]]), ["최종 송금 예정액", <b key="t">{money(quote.paymentAmt, quote.currencyCd)}</b>],
                ["하도급법", quote.subcontractActApplied ? "적용" : "적용 안 됨"], ["법정 기한", quote.legalDueDt ? `${date(quote.legalDueDt)} (${label(SUPPLIER_PAYMENT_DUE_BASE, quote.dueBaseTypeCd)} ${date(quote.dueBaseDt)}부터)` : "-"],
                ...(quote.deemedQty > 0 ? [["합격 간주로 담는 수량", `${num(quote.deemedQty)}장`] as [string, string]] : []),
              ]} />
            ) : <p>고른 대금의 합계와 기한은 [금액 확인]을 누르면 서버가 계산합니다.</p>}
          </div>
          {zero && !net && <p className={form.notice}>고른 줄의 합이 0원이라 보낼 돈이 없습니다. 종류를 "서로 지움"으로 바꾸면 원장을 닫을 수 있습니다. <button type="button" className={styles.toolSmall} onClick={() => { setType("NETTING"); setQuote(null); price.reset(); }}>서로 지움으로 바꾸기</button></p>}
          {net && !zero && chosen.size > 0 && <p className={form.alert}>고른 줄의 합이 0원이 아니라 서로 지울 수 없습니다. 돌려받은 돈과 짝이 되는 차감만 고르세요.</p>}
          <p className={form.small}>세금계산서나 거래명세서는 협력사가 금액을 확인한 뒤 적습니다.{net ? "" : " 받을 계좌는 지급을 요청할 때 정합니다."}</p>
          {error ? <p className={form.alert} role="alert">{errorText(error)}</p> : null}
          {missing.length > 0 && <button type="button" className={styles.tool} onClick={() => { price.reset(); choose(new Set([...chosen, ...missing]), "빠진 줄을 함께 골랐습니다."); }}>빠진 {num(missing.length)}줄 함께 고르기</button>}
          <div className={styles.buttons}>
            <button type="button" className={styles.tool} disabled={chosen.size === 0 || price.isPending} onClick={() => price.mutate()}>{price.isPending ? "계산 중…" : "금액 확인"}</button>
            <button type="submit" className={styles.search} disabled={!ok || save.isPending}>{save.isPending ? "저장 중…" : "저장"}</button>
          </div>
        </SectionCard>
      </form>
      {split && <SplitDialog l={split} onClose={() => setSplit(null)} onDone={async (ids) => {
        const s = split;
        await payable.refetch();
        choose(new Set([...chosen, ...ids]), `${num(s.payableQty)}장분과 나머지 ${num(s.ledgerQty - s.payableQty)}장분으로 나누고, 담을 줄을 골랐습니다.`);
        setSplit(null);
      }} />}
    </>
  );
}

function SplitDialog({ l, onClose, onDone }: { l: PayableRow; onClose: () => void; onDone: (ids: number[]) => void }) {
  const a = usePaymentAction(() => splitLedger(l.purchaseLedgerId, l.payableQty), (r: { purchaseLedgerIds: number[] }) => onDone(r.purchaseLedgerIds));
  return (
    <FormDialog id="ledger-split" title="검수한 수량만 담기" okText="나누고 담기" ok busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(undefined)}>
      <InfoList rows={[["상품", productName(l)], ["전체 수량", `${num(l.ledgerQty)}장`], ["이번에 담을 수량", `${num(l.payableQty)}장`]]} />
      <p className={form.small}>원래 대금은 지워지지 않고 되돌린 줄과 나눈 줄이 더해집니다. 합계는 같습니다. 나눈 것은 되돌릴 수 없습니다.</p>
    </FormDialog>
  );
}
