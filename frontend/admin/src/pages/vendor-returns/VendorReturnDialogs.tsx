import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { DateTimeField, MemoField, PdfField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { label, VENDOR_RETURN_FAULT, VENDOR_RETURN_TYPE } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, isAmount, money, nowLocal, num } from "../../lib/format";
import { fetchPurchaseOrder } from "../../lib/purchaseOrders";
import { agreeReturn, approveReturn, cancelReturn, itemName, receivedBySupplier, settleReturn, useReturnAction, type Notice, type VendorReturnDetail } from "../../lib/vendorReturns";
import form from "../../components/ui/Form.module.css";

// 업체 반품 처리 창 (4차, 30번, 태그 트리 관리자화면_4차확장/01 4-10)
type Base = { r: VendorReturnDetail; onClose: () => void; onDone: (text: string) => void };

export function AgreeDialog({ r, onClose, onDone }: Base) {
  const [at, setAt] = useState(nowLocal());
  const a = useReturnAction((x: string) => agreeReturn(r.vendorReturnNo, r.rowVer, `${x}:00`), () => onDone("합의한 일시를 적었습니다."));
  return (
    <FormDialog id="return-agree" title="협력사 합의 적기" okText="저장" ok={!!at} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(at)}>
      <p className={form.small}>협력사가 수량과 금액에 동의한 일시입니다. 이것이 있어야 승인할 수 있습니다.</p>
      <DateTimeField label="합의한 일시" value={at} onChange={setAt} />
    </FormDialog>
  );
}

export function CancelReturnDialog({ r, onClose, onDone }: Base) {
  const [why, setWhy] = useState("");
  const a = useReturnAction((x: string) => cancelReturn(r.vendorReturnNo, r.rowVer, x), () => onDone("업체 반품을 취소했습니다."));
  return (
    <FormDialog id="return-cancel" title="업체 반품 취소" okText="반품 취소" ok={!!why.trim()} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(why.trim())}>
      <p className={form.small}>창고에서 내보내기 전까지만 됩니다. 재고와 대금은 그대로입니다.</p>
      <MemoField label="취소하는 까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />
    </FormDialog>
  );
}

type NoticeDraft = { at: string; key: string; file: File | null };
const toNotice = (n: NoticeDraft): Notice | null => (n.at && n.key && n.file ? { issuedAt: `${n.at}:00`, conditionKey: n.key, file: n.file } : null);

/** 하도급 발주의 대금을 깎을 때 협력사에 미리 준 감액 서면. 조건은 발주서 1판에 적은 것만 고른다 */
function NoticeFields({ orderNo, value, onChange }: { orderNo: string; value: NoticeDraft; onChange: (v: NoticeDraft) => void }) {
  const o = useQuery({ queryKey: ["purchaseOrder", orderNo], queryFn: () => fetchPurchaseOrder(orderNo) });
  const list = o.data?.documents.find((x) => x.documentVer === 1)?.deductionCondition ?? [];
  return (
    <fieldset className={form.fieldset}>
      <legend className={form.legend}>감액 서면 (하도급법)</legend>
      {o.error && <p className={form.alert} role="alert">발주서의 감액 조건을 읽지 못했습니다. {errorText(o.error)}</p>}
      {o.data && list.length === 0 && <p className={form.alert}>발주서에 감액 조건이 없어 이 발주의 대금은 깎을 수 없습니다.</p>}
      <SelectField label="발주서에 적은 감액 조건" value={value.key} onChange={(key) => onChange({ ...value, key })} empty="고르세요" list={list.map((c) => [c.key, `${c.key}: ${c.content}`] as const)} />
      <DateTimeField label="협력사에 서면을 준 일시" value={value.at} onChange={(at) => onChange({ ...value, at })} />
      <PdfField label="감액 서면 PDF" onChange={(file) => onChange({ ...value, file })} />
    </fieldset>
  );
}

export function ApproveReturnDialog({ r, onClose, onDone }: Base) {
  const need = r.subcontractActAppliedYn === "Y" && r.deductionAmt > 0, only = r.vendorReturnTypeCd === "DEDUCT_ONLY";
  const [n, setN] = useState<NoticeDraft>({ at: "", key: "", file: null });
  const a = useReturnAction((x: Notice | null) => approveReturn(r.vendorReturnNo, r.rowVer, x), () => onDone(only ? "승인하고 대금을 깎았습니다." : "승인했습니다. 물류가 내보내면 재고와 대금이 줄어듭니다."));
  return (
    <FormDialog id="return-approve" title="업체 반품 승인" okText="승인" ok={!need || !!toNotice(n)} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(need ? toNotice(n) : null)}>
      <InfoList rows={[
        ["협력사", r.supplierNm], ["상품", itemName(r)], ["종류", label(VENDOR_RETURN_TYPE, r.vendorReturnTypeCd)], ["돌려보낼 수량", `${num(r.returnQty)}장`], ["깎을 금액", money(r.deductionAmt, r.currencyCd)], ["책임", label(VENDOR_RETURN_FAULT, r.faultCd)],
        ["까닭", r.returnReasonCn], ["합의", dateTime(r.supplierAgreedAt)], ["작성", r.processedByAdminNm],
      ]} />
      <p className={form.notice}>{only ? "승인하면 바로 대금이 깎이고 되돌릴 수 없습니다." : "승인해도 재고와 대금은 아직 그대로입니다. 창고에서 내보낼 때 함께 줄어듭니다."}</p>
      {need && <NoticeFields orderNo={r.purchaseOrderNo} value={n} onChange={setN} />}
    </FormDialog>
  );
}

export function ReceivedDialog({ r, onClose, onDone }: Base) {
  const [qty, setQty] = useState(String(r.supplierReceivedQty ?? r.returnQty));
  const [at, setAt] = useState(nowLocal(19));
  const [why, setWhy] = useState(r.qtyDifferenceResolutionCn ?? "");
  const n = /^\d{1,9}$/.test(qty) ? Number(qty) : null, differs = n !== null && n !== r.returnQty, over = n !== null && n > r.returnQty;
  // 내보낸 때와 지금 사이여야 해서 초까지 보낸다
  const a = useReturnAction((q: number) => receivedBySupplier(r.vendorReturnNo, { rowVer: r.rowVer, receivedQty: q, receivedAt: at.length === 16 ? `${at}:00` : at, resolution: differs ? why.trim() : null }),
    () => onDone(differs ? "받은 수량이 달라 다른 사람의 승인을 기다립니다." : "협력사가 모두 받았습니다. 반품을 마쳤습니다."));
  return (
    <FormDialog id="return-received" title="협력사가 받은 수량 적기" okText="저장" ok={n !== null && !over && !!at && (!differs || !!why.trim())} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => n !== null && a.mutate(n)}>
      <p>창고에서 {num(r.returnQty)}장을 내보냈습니다.</p>
      <label className={form.field}><span>협력사가 받은 수량</span><input className={form.control} inputMode="numeric" maxLength={9} value={qty} onChange={(e) => setQty(e.target.value)} aria-invalid={over || undefined} /></label>
      {over && <p className={form.alert} role="alert">보낸 수량보다 많을 수 없습니다.</p>}
      <DateTimeField label="협력사가 받은 일시" value={at} onChange={setAt} seconds />
      {differs && !over && <MemoField label="수량이 다른 까닭과 정리한 방법 (필수)" value={why} onChange={setWhy} maxLength={334} />}
    </FormDialog>
  );
}

/** 수량 차이를 정리하고 승인. 금액을 비우면 처음 금액 그대로 */
export function SettleDialog({ r, onClose, onDone }: Base) {
  const [amt, setAmt] = useState("");
  const [n, setN] = useState<NoticeDraft>({ at: "", key: "", file: null });
  const deduct = r.vendorReturnTypeCd !== "RETURN_REPLACE", next = amt.trim() === "" ? null : Number(amt), valid = amt.trim() === "" || isAmount(amt, r.currencyCd);
  const need = valid && next !== null && next > r.deductionAmt && r.subcontractActAppliedYn === "Y";
  const a = useReturnAction((x: Notice | null) => settleReturn(r.vendorReturnNo, r.rowVer, next, x), () => onDone("차이를 정리하고 반품을 마쳤습니다."));
  return (
    <FormDialog id="return-settle" title="차이 정리하고 승인" okText="승인하고 마치기" ok={valid && (!need || !!toNotice(n))} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(need ? toNotice(n) : null)}>
      <InfoList rows={[["창고에서 내보낸 수량", `${num(r.returnQty)}장`], ["협력사가 받은 수량", `${num(r.supplierReceivedQty)}장`], ["정리한 방법", r.qtyDifferenceResolutionCn ?? "-"], ["깎을 금액", next !== null && valid ? `${money(r.deductionAmt, r.currencyCd)} → ${money(next, r.currencyCd)}` : money(r.deductionAmt, r.currencyCd)]]} />
      {deduct && <label className={form.field}><span>합의한 최종 금액 (바뀌지 않으면 비움)</span><input className={form.control} inputMode="numeric" maxLength={14} value={amt} onChange={(e) => setAmt(e.target.value)} aria-invalid={!valid || undefined} /></label>}
      <p className={form.small}>금액이 바뀌면 처음 차감 행을 되돌리고 새 행을 더합니다. 재고는 바뀌지 않습니다.</p>
      {need && <NoticeFields orderNo={r.purchaseOrderNo} value={n} onChange={setN} />}
    </FormDialog>
  );
}
