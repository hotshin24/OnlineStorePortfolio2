import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { DateTimeField, MemoField, PdfField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { DUE_DELAY_REASON, label, SUPPLY_UNIT, WAREHOUSE } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, daysAgo, nowLocal, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { fetchStockOptions } from "../../lib/stocks";
import {
  cancelSupplyTransfer, changeSupplyPurchase, correctSupplyArrival, correctSupplyReceipt, disposeSupply, planSupplyPurchase, receiveSupply, receiveSupplyPurchase, sendSupply, settleSupplyLoss, stopSupplyPurchase, useSupplyAction,
  type SupplyPurchaseDetail, type SupplyReceipt, type SupplyStock, type SupplyTransferDetail, type SupplyTransferLine,
} from "../../lib/supplies";
import { RequesterField } from "../stocks/RequesterField";
import form from "../../components/ui/Form.module.css";

// 운영자재 구매 입고, 창고 이동, 폐기 창 (4차, 30번, IM-1597 A, IC-603 A)
const INT = /^\d{1,9}$/, POS = /^[1-9]\d{0,8}$/;
type Close = { onClose: () => void; onDone: (text: string) => void };
const Num = ({ label: name, value, onChange }: { label: string; value: string; onChange: (v: string) => void }) => (
  <label className={form.field}><span>{name}</span><input className={form.control} inputMode="numeric" maxLength={9} value={value} onChange={(e) => onChange(e.target.value)} /></label>
);
const Day = ({ label: name, value, onChange, min }: { label: string; value: string; onChange: (v: string) => void; min?: string }) => (
  <label className={form.field}><span>{name}</span><input type="date" className={form.control} min={min} value={value} onChange={(e) => onChange(e.target.value)} /></label>
);
const Bad = ({ text }: { text: string | null | false }) => (text ? <p className={form.alert} role="alert">{text}</p> : null);

export function PlanDialog({ s, onClose, onDone }: Close & { s: SupplyStock }) {
  const [qty, setQty] = useState(s.orderLotQty == null ? "" : String(s.orderLotQty)), [dt, setDt] = useState("");
  const m = useSupplyAction(() => planSupplyPurchase(s.supplyStockId, { qty: Number(qty), plannedDt: dt }), () => onDone("구매 예정을 적었습니다. 물건이 오면 구매 입고 화면에서 받습니다."));
  return (
    <FormDialog id="supply-plan" title="구매 예정 적기" okText="저장" ok={POS.test(qty) && !!dt && dt >= daysAgo(0)} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>{s.supplyItemNm}, {s.warehouseNm}에 {num(s.normalQty)}{label(SUPPLY_UNIT, s.stockUnitCd)}, 오는 중 {num(s.incomingQty)}</p>
      <Num label="사는 수량" value={qty} onChange={setQty} />
      <Day label="들어올 날" value={dt} onChange={setDt} min={daysAgo(0)} />
      <p className={form.small}>주문을 대신 넣지는 않습니다. 업체에 주문한 내용을 적어 두는 것입니다.</p>
    </FormDialog>
  );
}

export function ChangePlanDialog({ p, onClose, onDone }: Close & { p: SupplyPurchaseDetail }) {
  const [qty, setQty] = useState(String(p.plannedQty)), [dt, setDt] = useState(p.plannedDt.slice(0, 10)), [why, setWhy] = useState(p.delayReasonCd ?? "");
  const late = dt > p.initialPlannedDt.slice(0, 10), low = POS.test(qty) && Number(qty) <= p.receivedQty;
  const m = useSupplyAction(() => changeSupplyPurchase(p.inboundPlanId, { rowVer: p.rowVer, plannedQty: Number(qty), plannedDt: dt, delayReasonCd: late ? why : null }), () => onDone("구매 예정을 고쳤습니다."));
  return (
    <FormDialog id="supply-plan-change" title="구매 예정 고치기" okText="저장" ok={POS.test(qty) && !low && !!dt && (!late || !!why)} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <Num label="사는 수량" value={qty} onChange={setQty} />
      <Bad text={low && `이미 ${num(p.receivedQty)}개를 받았습니다. 더 받지 않으려면 "더 받지 않기"를 쓰세요.`} />
      <Day label="들어올 날" value={dt} onChange={setDt} />
      {late && <SelectField label={`처음 날짜(${date(p.initialPlannedDt)})보다 늦어진 까닭`} value={why} onChange={setWhy} empty="고르세요" list={DUE_DELAY_REASON} />}
    </FormDialog>
  );
}

export function ReceiveDialog({ p, onClose, onDone }: Close & { p: SupplyPurchaseDetail }) {
  const [seen] = useState(p.receivedQty);   // 창을 연 때 받은 수량. 뒤에서 바뀌면 서버가 막아 두 번 적히지 않는다
  const left = p.plannedQty - seen;
  const [qty, setQty] = useState(""), [at, setAt] = useState(nowLocal()), [bill, setBill] = useState("");
  const over = POS.test(qty) && Number(qty) > left;
  const m = useSupplyAction(() => receiveSupplyPurchase(p.inboundPlanId, { seenReceivedQty: seen, qty: Number(qty), arrivedAt: at, incomingWaybillNo: bill.trim() || null }), () => onDone(`${num(Number(qty))}개를 받아 재고에 더했습니다.`));
  return (
    <FormDialog id="supply-receive" title="받은 수량 적기" okText="받기" ok={POS.test(qty) && !over && !!at} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>예정 {num(p.plannedQty)}, 이미 받음 {num(seen)}, 남음 {num(left)}</p>
      <Num label="이번에 받은 수량" value={qty} onChange={setQty} />
      <Bad text={over && "남은 수량보다 많습니다. 더 왔으면 구매 예정의 수량을 먼저 늘려 주세요."} />
      <DateTimeField label="도착 일시" value={at} onChange={setAt} />
      <label className={form.field}><span>송장번호 (있으면)</span><input className={form.control} maxLength={30} value={bill} onChange={(e) => setBill(e.target.value)} /></label>
    </FormDialog>
  );
}

export function StopPlanDialog({ p, onClose, onDone }: Close & { p: SupplyPurchaseDetail }) {
  const [why, setWhy] = useState("");
  const m = useSupplyAction(() => stopSupplyPurchase(p.inboundPlanId, { rowVer: p.rowVer, reason: why.trim() }), () => onDone(p.receivedQty ? "남은 수량은 받지 않기로 하고 끝냈습니다." : "구매 예정을 취소했습니다."));
  return (
    <FormDialog id="supply-plan-stop" title="더 받지 않기" okText={p.receivedQty ? "남은 수량 받지 않고 끝내기" : "예정 취소"} ok={!!why.trim()} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>남은 {num(p.plannedQty - p.receivedQty)}개는 오지 않는 것으로 적습니다. 다시 열 수 없습니다.</p>
      <MemoField label="까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />
    </FormDialog>
  );
}

/** 받은 줄 하나의 수량을 고친다: 구매 입고와 창고 이동 도착이 같이 씀 */
function FixQty({ title, was, max, onClose, run, busy, error }: { title: string; was: number; max: number; onClose: () => void; run: (qty: number, why: string) => void; busy: boolean; error: unknown }) {
  const [qty, setQty] = useState(""), [why, setWhy] = useState("");
  const n = INT.test(qty) ? Number(qty) : null;
  const bad = n === null ? null : n === was ? "바뀐 수량이 없습니다." : n > max ? `${num(max)}개까지 적을 수 있습니다.` : null;
  return (
    <FormDialog id="supply-fix" title={title} okText="정정" ok={n !== null && !bad && !!why.trim()} busy={busy} error={error} onClose={onClose} onSubmit={() => run(n!, why.trim())}>
      <p>지금 적힌 수량 {num(was)}</p>
      <Num label="바른 수량 (받지 않았으면 0)" value={qty} onChange={setQty} />
      <Bad text={bad} />
      <MemoField label="고치는 까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />
      <p className={form.small}>앞의 줄은 지우지 않고, 되돌리는 줄과 바른 줄을 더합니다.</p>
    </FormDialog>
  );
}
export function FixReceiptDialog({ p, r, onClose, onDone }: Close & { p: SupplyPurchaseDetail; r: SupplyReceipt }) {
  const m = useSupplyAction((v: { qty: number; why: string }) => correctSupplyReceipt(p.inboundPlanId, r.receiptId, v.qty, v.why), () => onDone("받은 수량을 정정했습니다."));
  return <FixQty title={`입고 ${r.receiptNo} 정정`} was={r.receivedQty} max={p.plannedQty - p.receivedQty + r.receivedQty} onClose={onClose} run={(qty, why) => m.mutate({ qty, why })} busy={m.isPending} error={m.error} />;
}
export function FixArrivalDialog({ t, l, onClose, onDone }: Close & { t: SupplyTransferDetail; l: SupplyTransferLine }) {
  const m = useSupplyAction((v: { qty: number; why: string }) => correctSupplyArrival(t.stockTransferNo, l.supplyLedgerId, v.qty, v.why), () => onDone("도착 수량을 정정했습니다."));
  return <FixQty title="도착 수량 정정" was={l.normalDeltaQty} max={t.inTransitQty + l.normalDeltaQty} onClose={onClose} run={(qty, why) => m.mutate({ qty, why })} busy={m.isPending} error={m.error} />;
}

export function SendDialog({ s, onClose, onDone }: Close & { s: SupplyStock }) {
  const [seen] = useState(s.normalQty);
  const [to, setTo] = useState(""), [qty, setQty] = useState(""), [note, setNote] = useState("");
  const over = POS.test(qty) && Number(qty) > seen;
  const m = useSupplyAction(() => sendSupply({ fromSupplyStockId: s.supplyStockId, toWarehouseId: Number(to), qty: Number(qty), seenQty: seen, note: note.trim() || null }), (r: SupplyTransferDetail) => onDone(`${r.stockTransferNo}로 보냈습니다. 받는 창고가 받아야 그쪽 재고가 됩니다.`));
  return (
    <FormDialog id="supply-send" title="다른 창고로 보내기" okText="보내기" ok={!!to && POS.test(qty) && !over} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>{s.supplyItemNm}, {s.warehouseNm}에 {num(seen)}{label(SUPPLY_UNIT, s.stockUnitCd)}</p>
      <SelectField label="받는 창고" value={to} onChange={setTo} empty="고르세요" list={WAREHOUSE.filter(([c]) => Number(c) !== s.warehouseId)} />
      <Num label="보내는 수량" value={qty} onChange={setQty} />
      <Bad text={over && "지금 있는 수량보다 많습니다."} />
      <MemoField label="메모" value={note} onChange={setNote} maxLength={167} />
    </FormDialog>
  );
}

export function ArriveDialog({ t, onClose, onDone }: Close & { t: SupplyTransferDetail }) {
  const [key] = useState(() => crypto.randomUUID());   // 끊겨서 다시 눌러도 한 번만 받는다
  const [qty, setQty] = useState(""), [note, setNote] = useState("");
  const over = POS.test(qty) && Number(qty) > t.inTransitQty;
  const m = useSupplyAction(() => receiveSupply(t.stockTransferNo, { qty: Number(qty), note: note.trim() || null }, key), () => onDone(`${num(Number(qty))}개를 받았습니다.`));
  return (
    <FormDialog id="supply-arrive" title="도착 받기" okText="받기" ok={POS.test(qty) && !over} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>이동 중 {num(t.inTransitQty)}{label(SUPPLY_UNIT, t.stockUnitCd)}</p>
      <Num label="받은 수량" value={qty} onChange={setQty} />
      <Bad text={over && "이동 중인 수량보다 많습니다."} />
      <MemoField label="메모" value={note} onChange={setNote} maxLength={167} />
      <p className={form.small}>일부만 왔으면 온 만큼 적습니다. 나머지는 이동 중으로 남습니다.</p>
    </FormDialog>
  );
}

export function LossDialog({ t, onClose, onDone }: Close & { t: SupplyTransferDetail }) {
  const { data: me } = useMe();
  const opt = useQuery({ queryKey: ["stockOptions"], queryFn: fetchStockOptions, staleTime: 300_000 });
  const [key] = useState(() => crypto.randomUUID()), [lost] = useState(t.inTransitQty);
  const [why, setWhy] = useState(""), [who, setWho] = useState("");
  const limit = opt.data?.stocktakeApprovalQty, over = limit !== undefined && lost > limit, approver = can(me, "INV_STOCK", "APPROVE");
  const m = useSupplyAction(() => settleSupplyLoss(t.stockTransferNo, { inTransitQty: lost, reason: why.trim(), requestedByAdminUserId: who ? Number(who) : null }, key), () => onDone(`${num(lost)}개를 분실로 정리했습니다.`));
  return (
    <FormDialog id="supply-loss" title="나머지를 분실로 정리" okText={who ? "승인하고 정리" : "분실로 정리"} ok={limit !== undefined && !!why.trim() && (!over || (approver && !!who))} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>끝내 오지 않은 {num(lost)}{label(SUPPLY_UNIT, t.stockUnitCd)}를 모두 잃어버린 것으로 적습니다. 되돌릴 수 없습니다.</p>
      <Bad text={opt.error ? `승인 기준을 읽지 못해 저장할 수 없습니다. ${errorText(opt.error)}` : over && !approver && `승인 기준 ${limit}개를 넘습니다. 재고 승인 권한이 있는 사람이 이 화면에서 나를 요청 관리자로 골라 넣어야 합니다.`} />
      <MemoField label="까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />
      {approver && <RequesterField value={who} onChange={setWho} required={over} />}
    </FormDialog>
  );
}

export function CancelTransferDialog({ t, onClose, onDone }: Close & { t: SupplyTransferDetail }) {
  const [why, setWhy] = useState("");
  const m = useSupplyAction(() => cancelSupplyTransfer(t.stockTransferNo, why.trim()), () => onDone("이동을 취소하고 보낸 창고의 재고로 돌렸습니다."));
  return (
    <FormDialog id="supply-cancel" title="이동 취소" okText="이동 취소" ok={!!why.trim()} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>{num(t.sentQty)}{label(SUPPLY_UNIT, t.stockUnitCd)}를 {t.fromWarehouseNm} 재고로 돌립니다. 물건이 떠나지 않았을 때만 하세요.</p>
      <MemoField label="까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />
    </FormDialog>
  );
}

export function DisposeDialog({ s, onClose, onDone }: Close & { s: SupplyStock }) {
  const [seen] = useState(s.normalQty);
  const [qty, setQty] = useState(""), [why, setWhy] = useState(""), [who, setWho] = useState(""), [file, setFile] = useState<File | null>(null);
  const over = POS.test(qty) && Number(qty) > seen;
  const m = useSupplyAction(() => disposeSupply(s.supplyStockId, { seenQty: seen, qty: Number(qty), reason: why.trim(), requestedByAdminUserId: Number(who) }, file!), (r: { disposalNo: string; leftQty: number }) => onDone(`${r.disposalNo}로 폐기했습니다. 남은 수량 ${num(r.leftQty)}`));
  return (
    <FormDialog id="supply-dispose" title="폐기" okText="승인하고 폐기" ok={POS.test(qty) && !over && !!why.trim() && !!who && !!file} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
      <p>{s.supplyItemNm}, 장부 {num(seen)}{label(SUPPLY_UNIT, s.stockUnitCd)}. 되돌릴 수 없습니다.</p>
      <Num label="폐기한 수량" value={qty} onChange={setQty} />
      <Bad text={over && "지금 있는 수량보다 많습니다."} />
      <MemoField label="까닭 (필수)" value={why} onChange={setWhy} maxLength={167} />
      <PdfField label="폐기 확인서 PDF (필수)" onChange={setFile} />
      <RequesterField value={who} onChange={setWho} required />
    </FormDialog>
  );
}
