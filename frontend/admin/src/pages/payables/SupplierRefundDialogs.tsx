import { useState } from "react";
import { DateTimeField, MemoField, PdfField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { COMPANY_BANK_ACCOUNT, label } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { dateTime, won } from "../../lib/format";
import { recordRefund, reverseRefund, usePaymentAction, type LedgerRow, type RefundForm } from "../../lib/supplierPayments";
import form from "../../components/ui/Form.module.css";

// 협력사가 돌려준 돈 (4차, 30번, WC-446 A·WC-452 A·IM-1600 A). 이미 통장에 들어온 돈을 은행 증빙과 함께 적기만 한다.
// 앞의 지급 기록은 고치지 않고, 입금 한 번에 한 줄이다. 같은 입금과 남은 돈보다 큰 금액은 서버가 막는다.
const WON = /^[1-9]\d{0,13}$/;
type Base = { onClose: () => void; onDone: (text: string) => void };

export function RefundDialog({ supplierId, supplierNm, left, onClose, onDone }: Base & { supplierId: string; supplierNm: string; left: number }) {
  const [v, setV] = useState({ amt: "", received: "", at: "", account: "", tx: "", last4: "" });
  const [file, setFile] = useState<File | null>(null);
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x }));
  const amt = WON.test(v.amt) ? Number(v.amt) : 0, received = WON.test(v.received) ? Number(v.received) : 0;
  const a = usePaymentAction((f: RefundForm) => recordRefund(f), () => { const rest = left - amt; onDone(`돌려받은 돈 ${won(Number(v.amt))}을 적었습니다.${rest > 0 ? ` ${won(rest)}이 더 남아 있습니다.` : " 남은 돈이 없습니다. 지급 작성에서 서로 지움으로 닫을 수 있습니다."}`); });
  const now = isApiError(a.error) && typeof a.error.body?.refundableAmt === "number" ? a.error.body.refundableAmt : left;   // 그사이 바뀌었으면 서버가 알려 준 값
  const rest = now - amt;
  const problem = amt > now ? `돌려받을 돈 ${won(now)}보다 많습니다.` : amt > 0 && received > 0 && received < amt ? "통장에 들어온 돈이 부가세를 뺀 금액보다 적습니다." : "";
  const ok = amt > 0 && received > 0 && !problem && !!v.at && !!v.account && /^[0-9A-Za-z-]{1,40}$/.test(v.tx.trim()) && /^\d{4}$/.test(v.last4) && !!file;
  const text = (k: "amt" | "received" | "tx" | "last4", name: string, max: number, digits = true) => (
    <label className={form.field}><span>{name}</span><input className={form.control} autoComplete="off" inputMode={digits ? "numeric" : undefined} maxLength={max} value={v[k]} onChange={(e) => set(k)(e.target.value)} /></label>
  );
  return (
    <FormDialog id="supplier-refund" title="돌려받은 돈 적기" okText="적기" ok={ok} busy={a.isPending} error={a.error} onClose={onClose}
      onSubmit={() => file && a.mutate({ supplierVendorId: supplierId, amt, receivedAmt: received, receivedAt: v.at, companyAccountCd: v.account, bankTransactionNo: v.tx.trim(), counterpartLast4: v.last4, bankProof: file })}>
      <InfoList rows={[["협력사", supplierNm], ["아직 받지 않은 돈 (부가세 빼고)", <b key="l">{won(now)}</b>]]} />
      {text("received", "통장에 들어온 돈 (원)", 14)}
      {text("amt", "그 가운데 부가세를 뺀 금액 (원)", 14)}
      <div aria-live="polite">
        {problem ? <p className={form.alert}>{problem}</p> : amt > 0 && received > 0 && <p className={form.small}>부가세 {won(received - amt)}. {rest > 0 ? `적고 나면 ${won(rest)}이 더 남습니다.` : "적고 나면 남은 돈이 없습니다."}</p>}
      </div>
      <DateTimeField label="입금된 일시" value={v.at} onChange={set("at")} />
      <SelectField label="받은 회사 계좌" value={v.account} onChange={set("account")} empty="고르세요" list={COMPANY_BANK_ACCOUNT} />
      {text("tx", "은행 거래번호 (영문, 숫자, -)", 40, false)}
      {text("last4", "보낸 계좌의 뒤 네 자리", 4)}
      <PdfField label="은행 입금 내역 PDF (필수)" onChange={setFile} />
      <p className={form.small}>앞의 지급 기록은 고치지 않습니다. 입금 한 번에 한 줄이고, 적은 줄과 PDF는 바꿀 수 없습니다. PDF에 다른 거래나 계좌번호 전체가 보이면 가리고 올리세요.</p>
    </FormDialog>
  );
}

export function ReverseRefundDialog({ l, onClose, onDone }: Base & { l: LedgerRow }) {
  const [reason, setReason] = useState("");
  const a = usePaymentAction((r: string) => reverseRefund(l.purchaseLedgerId, r), () => onDone("잘못 적은 입금을 되돌렸습니다. 바른 값으로 다시 적으세요."));
  return (
    <FormDialog id="supplier-refund-reverse" title="잘못 적은 입금 되돌리기" okText="되돌리기" ok={!!reason.trim()} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(reason.trim())}>
      <InfoList rows={[["입금된 일시", dateTime(l.occurredAt)], ["부가세를 뺀 금액", won(l.krwAmt)], ["통장에 들어온 돈", won(l.bankReceivedAmt)], ["받은 계좌", label(COMPANY_BANK_ACCOUNT, l.companyAccountCd)]]} />
      <p className={form.small}>원래 줄과 은행 증빙은 그대로 남고 되돌린 줄이 더해집니다. 같은 거래번호로 바르게 다시 적을 수 있습니다.</p>
      <MemoField label="되돌리는 까닭 (필수)" value={reason} onChange={setReason} maxLength={167} />
    </FormDialog>
  );
}
