import { useState } from "react";
import { Link } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { MemoField, PdfField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { FOREIGN_EVIDENCE_TYPE, SUPPLIER_EVIDENCE_TYPE } from "../../config/codes";
import { date, daysAgo, money, num, won } from "../../lib/format";
import { bankName, fetchAccounts } from "../../lib/supplierAccounts";
import { completeTransfer, confirmBySupplier, currencyOf, failTransfer, isNetting, paymentMoney, paymentStep, usePaymentAction, type Evidence, type PaymentDetail, type PaymentStep } from "../../lib/supplierPayments";
import { accountText } from "./PayableTabs";
import form from "../../components/ui/Form.module.css";

// 지급 처리 창 (4차, 30번, 태그 트리 관리자화면_4차확장/01 4-10). 자동으로 다시 보내지 않고, 409나 끊김이면 창을 둔 채 최신 값을 다시 읽는다.
type Base = { p: PaymentDetail; onClose: () => void; onDone: (text: string) => void };
const REASON_MAX = 167;

function Summary({ p }: { p: PaymentDetail }) {
  return (
    <InfoList rows={[
      ["지급 번호", p.supplierPaymentNo], ["협력사", p.supplierNm], ...(isNetting(p) ? [] : [["수취 계좌", accountText(p)] as [string, string]]), ["담은 대금", `${num(p.ledgers.length)}건`],
      ...(currencyOf(p) === "KRW" ? [["공급가액", won(p.supplyAmt ?? p.ledgerTotalKrwAmt)], ["세액", won(p.vatAmt)]] as [string, string][] : [["매입한 날의 원화 합계", won(p.ledgerTotalKrwAmt)]] as [string, string][]),
      ["보낼 돈", <b key="a">{paymentMoney(p)}</b>], ["약정 지급일", date(p.agreedPaymentDt)], ...(p.legalDueDt ? [["법정 기한", date(p.legalDueDt)] as [string, string]] : []),
      ...(p.vatBasisCn ? [["세액이 10%와 다른 까닭", p.vatBasisCn] as [string, string]] : []), ...(p.deemedQty > 0 ? [["합격 간주로 담은 수량", `${num(p.deemedQty)}장`] as [string, string]] : []),
    ]} />
  );
}

const STEP: Record<PaymentStep, { title: string; ok: string; lead: string; memo?: string; done: string; summary?: boolean }> = {
  request: { title: "지급 요청", ok: "지급 요청", summary: true, lead: "요청한 사람은 승인, 송금 시작, 결과 적기를 할 수 없습니다.", done: "지급을 요청했습니다. 다른 재무 승인자가 승인해야 합니다." },
  approve: { title: "지급 승인", ok: "승인", summary: true, lead: "승인해도 돈이 나가지는 않습니다. 송금은 다음 단계입니다.", done: "승인했습니다." },
  "send-back": { title: "돌려보내기", ok: "돌려보내기", lead: "협력사 확인 단계로 돌아갑니다. 요청자와 승인자는 이력에만 남고 처음부터 다시 받습니다.", memo: "돌려보내는 까닭 (필수)", done: "돌려보냈습니다." },
  reopen: { title: "작성으로 되돌리기", ok: "되돌리기", lead: "담은 대금을 다시 고를 수 있습니다. 적어 둔 세금계산서는 비워집니다.", memo: "되돌리는 까닭 (필수)", done: "작성으로 되돌렸습니다." },
  cancel: { title: "지급 취소", ok: "지급 취소", lead: "담았던 대금이 풀려 다음 지급에 담을 수 있습니다. 취소한 지급은 되살릴 수 없습니다.", memo: "취소하는 까닭 (필수)", done: "지급을 취소했습니다." },
  retry: { title: "협력사 확인으로 되돌리기", ok: "되돌리기", lead: "요청과 승인을 처음부터 다시 받습니다. 다음 송금은 새 이체 번호를 씁니다.", done: "협력사 확인으로 되돌렸습니다." },
  transfer: { title: "송금 시작", ok: "송금 시작", summary: true, lead: "이체 번호를 받습니다. 그 뒤 은행에서 한 번만 보내세요. 시스템이 돈을 보내지는 않습니다.", done: "이체 번호를 받았습니다. 은행 이체 메모에 적고 한 번만 보내세요." },
  "transfer/unknown": { title: "결과를 모르겠습니다", ok: "결과 불명으로 적기", lead: "은행에서 확인할 때까지 다시 보낼 수 없습니다.", memo: "모르는 까닭 (필수)", done: "결과 불명으로 적었습니다. 은행에서 먼저 확인하세요." },
};

const NET_STEP: Partial<typeof STEP> = {
  request: { title: "서로 지움 닫기 요청", ok: "닫기 요청", summary: true, lead: "합이 0원이라 보내는 돈이 없습니다. 요청한 사람은 승인할 수 없습니다.", done: "닫기를 요청했습니다. 다른 재무 승인자가 승인하면 끝납니다." },
  approve: { title: "서로 지움 승인", ok: "승인하고 닫기", summary: true, lead: "승인하면 바로 끝나고 되돌릴 수 없습니다. 은행으로 나가는 돈은 없습니다.", done: "서로 지움을 닫았습니다. 보낸 돈은 없습니다." },
};

export function PaymentStepDialog({ p, step, onClose, onDone }: Base & { step: PaymentStep }) {
  const net = isNetting(p), t = (net ? NET_STEP[step] : undefined) ?? STEP[step];
  const [reason, setReason] = useState("");
  const [account, setAccount] = useState("");
  const asks = step === "request" && !net;
  const accounts = useQuery({ queryKey: ["supplierAccounts", String(p.supplierVendorId), "APPROVED"], queryFn: () => fetchAccounts(String(p.supplierVendorId), "APPROVED"), enabled: asks });
  const usable = (accounts.data ?? []).filter((x) => x.currencyCd === currencyOf(p));
  const to = account || (usable.length === 1 ? String(usable[0].supplierBankAccountId) : "");   // 하나면 골라 둔다
  const a = usePaymentAction((b: { rowVer: number; reason?: string; supplierBankAccountId?: number }) => paymentStep(p.supplierPaymentNo, step, b), () => onDone(t.done));
  return (
    <FormDialog id="payment-step" title={t.title} okText={t.ok} ok={(!t.memo || !!reason.trim()) && (!asks || !!to)} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate({ rowVer: p.rowVer, ...(asks ? { supplierBankAccountId: Number(to) } : {}), ...(t.memo ? { reason: reason.trim() } : {}) })}>
      {t.summary && <Summary p={p} />}
      {asks && (usable.length > 0
        ? <SelectField label="받을 계좌" value={to} onChange={setAccount} empty="고르세요" list={usable.map((x) => [String(x.supplierBankAccountId), `${bankName(x)} ${x.maskedAccountNo ?? ""}, ${x.accountHolderNm ?? ""}, 계좌 ${x.accountSn} 버전 ${x.accountVer}`] as const)} />
        : <p className={form.alert}>{accounts.error ? errorText(accounts.error) : accounts.isLoading ? "계좌를 불러오는 중입니다." : <>사용 중인 {currencyOf(p)} 계좌가 없어 요청할 수 없습니다. <Link to={`/supplier-bank-accounts?supplierId=${p.supplierVendorId}`}>지급 계좌로</Link></>}</p>)}
      <p className={form.small}>{t.lead}</p>
      {t.memo && <MemoField label={t.memo} value={reason} onChange={setReason} maxLength={REASON_MAX} />}
    </FormDialog>
  );
}

/** 협력사가 금액에 동의하고 준 세금계산서. 확인 상태에서 다시 열면 세금계산서만 고친다 */
export function EvidenceDialog({ p, onClose, onDone }: Base) {
  const [v, setV] = useState({ type: p.evidenceTypeCd ?? (currencyOf(p) === "KRW" ? "TAX_INVOICE" : "FOREIGN_INVOICE"), no: p.evidenceNo ?? "", dt: p.evidenceIssuedDt ?? "", vat: p.vatAmt == null ? "" : String(p.vatAmt), why: p.vatBasisCn ?? "" });
  const set = (k: keyof typeof v, x: string) => setV((o) => ({ ...o, [k]: x }));
  const a = usePaymentAction((e: Evidence) => confirmBySupplier(p.supplierPaymentNo, p.rowVer, e), () => onDone(p.supplierPaymentStatusCd === "DRAFT" ? "협력사 확인과 세금계산서를 적었습니다." : "세금계산서를 고쳤습니다."));
  const foreign = currencyOf(p) !== "KRW", exempt = foreign || v.type === "INVOICE_EXEMPT", vat = exempt ? "0" : v.vat.trim();
  const ok = !!v.no.trim() && !!v.dt && /^\d{1,15}$/.test(vat);
  return (
    <FormDialog id="payment-evidence" title={p.supplierPaymentStatusCd === "DRAFT" ? "협력사 확인 적기" : "세금계산서 고치기"} okText="저장" ok={ok} busy={a.isPending} error={a.error} onClose={onClose}
      onSubmit={() => a.mutate({ evidenceTypeCd: v.type, evidenceNo: v.no.trim(), evidenceIssuedDt: v.dt, vatAmt: foreign ? null : Number(vat), vatBasisCn: v.why.trim() || null })}>
      <p className={form.small}>협력사가 {foreign ? `금액 ${money(p.paymentForeignAmt, p.currencyCd)}` : `공급가액 ${won(p.ledgerTotalKrwAmt)}`}에 동의했고 {foreign ? "거래명세서" : "세금계산서"}를 받았을 때 적습니다. 금액은 고칠 수 없습니다.</p>
      <SelectField label="증빙" value={v.type} onChange={(x) => set("type", x)} list={foreign ? FOREIGN_EVIDENCE_TYPE : SUPPLIER_EVIDENCE_TYPE} />
      <label className={form.field}><span>증빙 번호{exempt ? "" : " (승인번호 24자리)"}</span><input className={form.control} maxLength={40} value={v.no} onChange={(e) => set("no", e.target.value)} /></label>
      <label className={form.field}><span>작성 일자</span><input type="date" className={form.control} max={daysAgo(0)} value={v.dt} onChange={(e) => set("dt", e.target.value)} /></label>
      {!exempt && <label className={form.field}><span>세액 (원, 세금계산서에 적힌 그대로)</span><input className={form.control} inputMode="numeric" maxLength={15} value={v.vat} onChange={(e) => set("vat", e.target.value)} /></label>}
      {!exempt && <MemoField label="세액이 공급가액의 10%와 다르면 까닭" value={v.why} onChange={(x) => set("why", x)} maxLength={334} />}
    </FormDialog>
  );
}

const Checked = ({ value, onChange }: { value: boolean; onChange: (v: boolean) => void }) => (
  <label className={form.check}><input type="checkbox" checked={value} onChange={(e) => onChange(e.target.checked)} />은행 거래 내역에서 직접 봤습니다</label>
);

/** 나간 것을 확인. 은행 증거(PDF)가 없으면 완료로 적을 수 없다 */
export function CompleteDialog({ p, onClose, onDone, started }: Base & { started?: string }) {
  const [file, setFile] = useState<File | null>(null);
  const [checked, setChecked] = useState(false);
  const foreign = currencyOf(p) !== "KRW", [krw, setKrw] = useState(""), okKrw = !foreign || /^[1-9]\d{0,12}$/.test(krw);
  const a = usePaymentAction((f: File) => completeTransfer(p.supplierPaymentNo, p.rowVer, f, foreign ? Number(krw) : undefined), () => onDone("은행에서 나간 것을 확인했다고 적었습니다."));
  return (
    <FormDialog id="payment-paid" title="은행에서 나갔음" okText="지급 완료로 적기" ok={!!file && checked && okKrw} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => file && a.mutate(file)}>
      {started && <p className={form.notice}>{started}</p>}
      <InfoList rows={[["협력사", p.supplierNm], ["수취 계좌", accountText(p)], ["보낼 돈", paymentMoney(p)]]} />
      <p className={form.small}>받는 곳과 금액이 은행 내역과 같은지 보고 올리세요. 상태는 "사람이 확인함"으로 남습니다.</p>
      {foreign && <><label className={form.field}><span>은행에서 실제로 나간 원화 (필수)</span><input className={form.control} inputMode="numeric" maxLength={13} value={krw} onChange={(e) => setKrw(e.target.value)} /></label><p className={form.small}>물건을 산 날의 원화 {won(p.ledgerTotalKrwAmt)}과의 차이는 환율 차이로 적힙니다.</p></>}
      <PdfField label="은행 이체 확인 PDF (필수)" onChange={setFile} />
      <Checked value={checked} onChange={setChecked} />
    </FormDialog>
  );
}

export function FailDialog({ p, onClose, onDone, started }: Base & { started?: string }) {
  const returned = p.supplierPaymentStatusCd === "PAID";
  const [reason, setReason] = useState("");
  const [checked, setChecked] = useState(false);
  const a = usePaymentAction((r: string) => failTransfer(p.supplierPaymentNo, p.rowVer, r), () => onDone("송금 실패로 적었습니다. 다시 보내려면 요청과 승인을 새로 받아야 합니다."));
  return (
    <FormDialog id="payment-fail" title={returned ? "은행이 돌려보냈습니다" : "은행에서 나가지 않았음"} okText="송금 실패로 적기" ok={!!reason.trim() && checked} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(reason.trim())}>
      {started && <p className={form.notice}>{started}</p>}
      <p className={form.small}>이번 시도는 기록으로 남습니다. 확인하지 않고 적으면 돈을 두 번 보낼 수 있습니다.</p>
      <MemoField label="까닭 (필수)" value={reason} onChange={setReason} maxLength={REASON_MAX} />
      <Checked value={checked} onChange={setChecked} />
    </FormDialog>
  );
}
