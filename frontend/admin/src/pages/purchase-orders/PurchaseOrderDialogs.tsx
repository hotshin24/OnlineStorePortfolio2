import { useState } from "react";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { CHANGE_REQUEST_SIDE, DUE_DELAY_REASON, label, ORDER_TERM_MISSING, PURCHASE_ORDER_CHANGE_REASON } from "../../config/codes";
import { isApiError } from "../../lib/api";
import { date, num, won } from "../../lib/format";
import {
  agreeChange, approveChange, CHANGE_FIELDS, createChange, editChange, lineName, orderStep, rejectChange, signDocument, uploadChangeDocument, uploadOrderDocument, useOrderAction,
  type ChangeForm, type OrderChange, type OrderDetail, type OrderDocument,
} from "../../lib/purchaseOrders";
import { OrderTermsFields, termsFilled, toTermsDraft, toTermsForm } from "./OrderTermsFields";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";

// 발주 처리 창 (4차, 30번, 태그 트리 관리자화면/06 4-11)
type Base = { onClose: () => void; onDone: (text: string) => void };

/** datetime-local의 지금 값 (한국 시각) */
const nowLocal = () => new Date(Date.now() + 9 * 3_600_000).toISOString().slice(0, 16);
const toLocal = (s?: string | null) => (s ? s.slice(0, 16) : "");
const toServer = (s: string) => (s ? `${s}:00` : null);

export type OrderStep = "submit" | "withdraw" | "send-back" | "confirm" | "cancel";
const STEP: Record<OrderStep, { title: string; ok: string; lead: string; memo?: string; done: string }> = {
  submit: { title: "결재 올리기", ok: "결재 올리기", lead: "올리면 결재가 끝날 때까지 고칠 수 없습니다.", done: "결재를 올렸습니다." },
  withdraw: { title: "결재 거두기", ok: "거두기", lead: "작성 중으로 돌아가 다시 고칠 수 있습니다.", done: "결재를 거뒀습니다." },
  "send-back": { title: "돌려보내기", ok: "돌려보내기", lead: "작성자가 고쳐서 다시 올릴 수 있게 작성 중으로 돌립니다.", memo: "돌려보내는 까닭 (필수)", done: "작성자에게 돌려보냈습니다." },
  confirm: { title: "발주 확정", ok: "발주 확정", lead: "확정하면 발주서 1판이 발급되고 창고에 입고 예정이 생깁니다. 그 뒤에는 변경 요청으로만 바꿀 수 있습니다.", done: "발주를 확정하고 발주서를 발급했습니다." },
  cancel: { title: "작성한 발주 취소", ok: "발주 취소", lead: "확정하기 전의 발주를 끝냅니다. 되살릴 수 없습니다.", memo: "취소하는 까닭 (필수)", done: "발주를 취소했습니다." },
};

export function OrderStepDialog({ o, step, onClose, onDone }: Base & { o: OrderDetail; step: OrderStep }) {
  const t = STEP[step];
  const [reason, setReason] = useState("");
  const a = useOrderAction((b: { rowVer: number; reason?: string }) => orderStep(o.purchaseOrderNo, step, b), () => onDone(t.done));
  const missing = isApiError(a.error) && Array.isArray(a.error.body?.missing) ? (a.error.body.missing as string[]) : [];
  return (
    <FormDialog id="order-step" title={t.title} okText={t.ok} ok={!t.memo || !!reason.trim()} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate({ rowVer: o.rowVer, ...(t.memo ? { reason: reason.trim() } : {}) })}>
      {missing.length > 0 && <p className={form.alert} role="alert">빠진 것: {missing.map((m) => label(ORDER_TERM_MISSING, m)).join(", ")}</p>}
      <InfoList rows={[["발주", o.purchaseOrderNo], ["협력사", o.supplierNm], ["납기", date(o.dueDt)], ["예정 금액", won(o.plannedTotalAmt)]]} />
      <p className={form.small}>{t.lead}</p>
      {t.memo && <MemoField label={t.memo} value={reason} onChange={setReason} maxLength={334} />}
    </FormDialog>
  );
}

/** 발주서 PDF 올리기. change가 있으면 변경 발주서(새 판) */
export function DocumentFileDialog({ o, change, onClose, onDone }: Base & { o: OrderDetail; change?: OrderChange }) {
  const [file, setFile] = useState<File | null>(null);
  const a = useOrderAction((f: File) => (change ? uploadChangeDocument(change.purchaseOrderChangeId, f) : uploadOrderDocument(o.purchaseOrderNo, f)), () => onDone("발주서 파일을 올렸습니다."));
  return (
    <FormDialog id="order-file" title={change ? `변경 ${change.changeSn}의 발주서 올리기` : "발주서 파일 올리기"} okText="올리기" ok={!!file} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => file && a.mutate(file)}>
      <p className={form.small}>아직 발급하지 않은 판에만 올릴 수 있습니다. 다시 올리면 앞의 파일을 대신합니다.</p>
      <label className={form.field}>
        <span>발주서 PDF</span>
        <input type="file" className={form.control} accept=".pdf,application/pdf" onChange={(e) => setFile(e.target.files?.[0] ?? null)} />
      </label>
    </FormDialog>
  );
}

export function SignDialog({ o, doc, onClose, onDone }: Base & { o: OrderDetail; doc: OrderDocument }) {
  const [v, setV] = useState({ company: toLocal(doc.companySignedAt), supplier: toLocal(doc.supplierSignedAt), received: toLocal(doc.supplierReceivedAt) });
  const [reason, setReason] = useState("");
  const a = useOrderAction((b: Parameters<typeof signDocument>[2]) => signDocument(o.purchaseOrderNo, doc.documentVer, b), () => onDone(`${doc.documentVer}판의 서명과 수신을 적었습니다.`));
  const first = { company: toLocal(doc.companySignedAt), supplier: toLocal(doc.supplierSignedAt), received: toLocal(doc.supplierReceivedAt) };
  // 이미 적은 일시를 바꾸면 까닭이 필요하다
  const corrected = (Object.keys(v) as (keyof typeof v)[]).some((k) => first[k] !== "" && first[k] !== v[k]);
  const at = (k: keyof typeof v, name: string) => (
    <label className={form.field}>
      <span>{name}</span>
      <input type="datetime-local" className={form.control} max={nowLocal()} value={v[k]} onChange={(e) => setV({ ...v, [k]: e.target.value })} />
    </label>
  );
  return (
    <FormDialog id="order-sign" title={`${doc.documentVer}판 서명과 수신 적기`} okText="저장" ok={!!(v.company || v.supplier || v.received) && (!corrected || !!reason.trim())} busy={a.isPending} error={a.error} onClose={onClose}
      onSubmit={() => a.mutate({ companySignedAt: toServer(v.company), supplierSignedAt: toServer(v.supplier), supplierReceivedAt: toServer(v.received), reason: reason.trim() || null })}>
      {at("company", "본사가 서명한 일시")}
      {at("supplier", "협력사가 서명한 일시")}
      {at("received", "협력사가 받은 일시")}
      {corrected && <MemoField label="고치는 까닭 (필수)" value={reason} onChange={setReason} maxLength={334} />}
    </FormDialog>
  );
}

type LineDraft = { orderQty: string; cancelQty: string; unitPriceAmt: string };
const COLS = [["orderQty", "새 발주 수량"], ["cancelQty", "이번에 취소할 수량"], ["unitPriceAmt", "새 단가 (원)"]] as const;

/** 변경 요청 올리기와 고치기. 까닭마다 바꿀 수 있는 칸만 보인다 */
export function ChangeRequestDialog({ o, change, startReason = "", onClose, onDone }: Base & { o: OrderDetail; change?: OrderChange; startReason?: string }) {
  const after = change?.after;
  const [reasonCd, setReasonCd] = useState(change?.purchaseOrderChangeReasonCd ?? startReason);
  const [reasonCn, setReasonCn] = useState(change?.changeReasonCn ?? "");
  const [side, setSide] = useState(change?.requestedBySideCd ?? "COMPANY");
  const [at, setAt] = useState(change ? toLocal(change.requestReceivedAt) : nowLocal());
  const [dueDt, setDueDt] = useState(after?.dueDt ?? "");
  const [delay, setDelay] = useState(after?.delayReasonCd ?? "");
  const [lines, setLines] = useState<Record<number, LineDraft>>(() => Object.fromEntries((after?.lines ?? []).map((x) => {
    const now = o.lines.find((l) => l.purchaseOrderLineSn === x.lineSn);
    // 저장된 값은 취소 누계라 이번에 취소할 몫으로 되돌린다
    return [x.lineSn, { orderQty: String(x.orderQty ?? ""), cancelQty: x.canceledQty === undefined ? "" : String(x.canceledQty - (now?.canceledQty ?? 0)), unitPriceAmt: String(x.unitPriceAmt ?? "") }];
  })));
  const fields = CHANGE_FIELDS[reasonCd] ?? [];
  const cols = COLS.filter(([k]) => fields.includes(k));
  const hasDue = fields.includes("dueDt"), later = hasDue && !!dueDt && dueDt > o.dueDt;
  const picked = o.lines.map((l) => ({ l, d: lines[l.purchaseOrderLineSn] })).filter(({ d }) => d && cols.some(([k]) => d[k].trim() !== ""));
  const linesOk = picked.every(({ d }) => cols.every(([k]) => d[k].trim() === "" || /^[1-9]\d{0,11}$/.test(d[k].trim())));
  const cancelAll = reasonCd === "ORDER_CANCEL";
  const ok = !!reasonCd && !!reasonCn.trim() && !!at && linesOk && (!later || !!delay) && (cancelAll || picked.length > 0 || (hasDue && !!dueDt));
  const body = (): ChangeForm => ({
    reasonCd, reasonCn: reasonCn.trim(), requestedBySideCd: side, requestReceivedAt: `${at}:00`, dueDt: hasDue && dueDt ? dueDt : null, delayReasonCd: later ? delay : null,
    lines: picked.map(({ l, d }) => ({ lineSn: l.purchaseOrderLineSn, ...Object.fromEntries(cols.filter(([k]) => d[k].trim() !== "").map(([k]) => [k, Number(d[k])])) })),
  });
  const a = useOrderAction((b: ChangeForm) => (change ? editChange(change.purchaseOrderChangeId, { change: b }) : createChange(o.purchaseOrderNo, b)), () => onDone(change ? "변경 요청을 고쳤습니다." : "변경 요청을 올렸습니다."));
  const set = (sn: number, k: keyof LineDraft, x: string) => setLines((p) => ({ ...p, [sn]: { ...(p[sn] ?? { orderQty: "", cancelQty: "", unitPriceAmt: "" }), [k]: x } }));
  return (
    <FormDialog id="order-change" title={change ? `변경 ${change.changeSn} 고치기` : "변경 요청"} okText={change ? "저장" : "요청 올리기"} wide ok={ok} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(body())}>
      <SelectField label="까닭 (필수)" value={reasonCd} onChange={setReasonCd} list={PURCHASE_ORDER_CHANGE_REASON} empty="고르세요" />
      <MemoField label="상세 까닭 (필수)" value={reasonCn} onChange={setReasonCn} maxLength={334} />
      <SelectField label="요청한 쪽" value={side} onChange={setSide} list={CHANGE_REQUEST_SIDE} />
      <label className={form.field}>
        <span>요청을 받은 일시</span>
        <input type="datetime-local" className={form.control} max={nowLocal()} value={at} onChange={(e) => setAt(e.target.value)} />
      </label>
      {cancelAll && <p className={form.notice}>남은 수량 모두를 취소합니다. 받은 물건이 있으면 할 수 없으니 그때는 "잔량 취소"를 고릅니다.</p>}
      {hasDue && (
        <label className={form.field}>
          <span>새 납기 (지금 {date(o.dueDt)})</span>
          <input type="date" className={form.control} value={dueDt} onChange={(e) => setDueDt(e.target.value)} />
        </label>
      )}
      {later && <SelectField label="늦어지는 까닭 (필수)" value={delay} onChange={setDelay} list={DUE_DELAY_REASON} empty="고르세요" />}
      {cols.length > 0 && (
        <div className={table.wrap} tabIndex={0} role="region" aria-label="바꿀 줄">
          <table className={table.table}>
            <thead>
              <tr>
                <th scope="col">컬러 / 사이즈</th><th scope="col" className={table.num}>발주</th><th scope="col" className={table.num}>취소</th><th scope="col" className={table.num}>도착</th><th scope="col" className={table.num}>단가</th>
                {cols.map(([k, t]) => <th key={k} scope="col">{t}</th>)}
              </tr>
            </thead>
            <tbody>
              {o.lines.map((l) => (
                <tr key={l.purchaseOrderLineSn}>
                  <th scope="row" className={table.nowrap}>{lineName(l)}</th>
                  <td className={table.num}>{num(l.orderQty)}</td><td className={table.num}>{num(l.canceledQty)}</td><td className={table.num}>{num(l.receivedQty)}</td><td className={table.num}>{won(l.unitPriceAmt)}</td>
                  {cols.map(([k, t]) => (
                    <td key={k}><input className={form.control} inputMode="numeric" maxLength={12} aria-label={`${lineName(l)} ${t}`} value={lines[l.purchaseOrderLineSn]?.[k] ?? ""} onChange={(e) => set(l.purchaseOrderLineSn, k, e.target.value)} /></td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {cols.length > 0 && <p className={form.small}>바꾸지 않을 칸은 비워 둡니다. 금액 증감은 저장하면 계산합니다. 단가를 바꾸면 이미 받은 몫은 앞의 단가 그대로입니다.</p>}
    </FormDialog>
  );
}

/** 작성 중인 변경 발주서(새 판)의 조건 */
export function ChangeTermsDialog({ change, doc, onClose, onDone }: Base & { change: OrderChange; doc: OrderDocument }) {
  const [t, setT] = useState(() => toTermsDraft(doc));
  const a = useOrderAction((v: typeof t) => editChange(change.purchaseOrderChangeId, { terms: toTermsForm(v) }), () => onDone(`${doc.documentVer}판의 조건을 저장했습니다.`));
  return (
    <FormDialog id="change-terms" title={`${doc.documentVer}판 조건 고치기`} okText="저장" wide ok={termsFilled(t)} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(t)}>
      <p className={form.small}>앞의 판은 그대로 남고, 이 조건은 변경을 결재한 뒤부터 쓰입니다.</p>
      <OrderTermsFields value={t} onChange={setT} />
    </FormDialog>
  );
}

export type ChangeStep = "agree" | "approve" | "reject";
export function ChangeStepDialog({ change: c, step, onClose, onDone }: Base & { change: OrderChange; step: ChangeStep }) {
  const [at, setAt] = useState(nowLocal());
  const [reason, setReason] = useState("");
  const text = {
    agree: { title: "협력사 합의 적기", ok: "저장", lead: "협력사가 변경에 합의한 일시를 적습니다. 합의가 있어야 결재할 수 있습니다.", done: "협력사 합의를 적었습니다." },
    approve: { title: "결재하고 반영", ok: "결재하고 반영", lead: "발주의 수량, 단가, 납기와 창고의 입고 예정이 함께 바뀌고 새 발주서가 발급됩니다. 되돌리려면 변경을 다시 요청해야 합니다.", done: "변경을 반영했습니다." },
    reject: { title: "변경 반려", ok: "반려", lead: "발주는 바뀌지 않습니다.", done: "변경을 반려했습니다." },
  }[step];
  const a = useOrderAction(() => (step === "agree" ? agreeChange(c.purchaseOrderChangeId, `${at}:00`) : step === "approve" ? approveChange(c.purchaseOrderChangeId) : rejectChange(c.purchaseOrderChangeId, reason.trim())), () => onDone(text.done));
  const missing = isApiError(a.error) && Array.isArray(a.error.body?.missing) ? (a.error.body.missing as string[]) : [];
  return (
    <FormDialog id="change-step" title={text.title} okText={text.ok} ok={step === "agree" ? !!at : step === "approve" || !!reason.trim()} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(undefined)}>
      {missing.length > 0 && <p className={form.alert} role="alert">빠진 것: {missing.map((m) => label(ORDER_TERM_MISSING, m)).join(", ")}</p>}
      <InfoList rows={[["발주", c.purchaseOrderNo], ["변경", `${c.changeSn}번째, ${label(PURCHASE_ORDER_CHANGE_REASON, c.purchaseOrderChangeReasonCd)}`], ["금액 증감", won(c.amountChangeAmt ?? 0)], ["요청자", c.requestedByAdminNm]]} />
      <p className={form.small}>{text.lead}</p>
      {step === "agree" && (
        <label className={form.field}>
          <span>합의한 일시</span>
          <input type="datetime-local" className={form.control} max={nowLocal()} value={at} onChange={(e) => setAt(e.target.value)} />
        </label>
      )}
      {step === "reject" && <MemoField label="반려하는 까닭 (필수)" value={reason} onChange={setReason} maxLength={334} />}
    </FormDialog>
  );
}
