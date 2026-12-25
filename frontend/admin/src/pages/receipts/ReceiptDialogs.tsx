import { useState } from "react";
import { MemoField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { dateTime, num } from "../../lib/format";
import { arriveReceipt, cancelInspection, cancelReceipt, completeReceipt, correctReceipt, decideLine, notifyInspection, useReceiptAction, type InspectionDetail, type ReceiptDetail, type ReceiptLine } from "../../lib/receipts";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";

// 입고 처리 창 (4차, 30번, 태그 트리 관리자화면/06 4-11)
type Base = { r: ReceiptDetail; onClose: () => void; onDone: (text: string) => void };
const nowLocal = (length = 16) => new Date(Date.now() + 9 * 3_600_000).toISOString().slice(0, length);
const REASON_MAX = 167;
const DateTime = ({ label, value, onChange, seconds }: { label: string; value: string; onChange: (v: string) => void; seconds?: boolean }) => (
  <label className={form.field}>
    <span>{label}</span>
    <input type="datetime-local" className={form.control} step={seconds ? 1 : undefined} max={nowLocal(seconds ? 19 : 16)} value={value} onChange={(e) => onChange(e.target.value)} />
  </label>
);
const Pdf = ({ label, onChange }: { label: string; onChange: (f: File | null) => void }) => (
  <label className={form.field}>
    <span>{label}</span>
    <input type="file" className={form.control} accept=".pdf,application/pdf" onChange={(e) => onChange(e.target.files?.[0] ?? null)} />
  </label>
);

export function ArriveDialog({ r, onClose, onDone }: Base) {
  const [at, setAt] = useState(nowLocal());
  const [box, setBox] = useState("");
  const [waybill, setWaybill] = useState("");
  const a = useReceiptAction((b: Parameters<typeof arriveReceipt>[1]) => arriveReceipt(r.receiptNo, b), () => onDone("도착을 적었습니다. 이제 수량을 셀 수 있습니다."));
  return (
    <FormDialog id="receipt-arrive" title="도착 적기" okText="저장" ok={!!at && /^\d{0,5}$/.test(box.trim()) && /^[0-9A-Za-z-]{0,30}$/.test(waybill.trim())} busy={a.isPending} error={a.error} onClose={onClose}
      onSubmit={() => a.mutate({ rowVer: r.rowVer, arrivedAt: `${at}:00`, arrivedBoxCnt: box.trim() ? Number(box) : null, incomingWaybillNo: waybill.trim() || null })}>
      <p className={form.small}>도착 일시부터 검사 결과를 알려야 하는 기한을 셉니다. 저장한 뒤에는 고칠 수 없습니다.</p>
      <DateTime label="도착 일시 (필수)" value={at} onChange={setAt} />
      <label className={form.field}><span>상자 수</span><input className={form.control} inputMode="numeric" maxLength={5} value={box} onChange={(e) => setBox(e.target.value)} /></label>
      <label className={form.field}><span>송장번호</span><input className={form.control} maxLength={30} value={waybill} onChange={(e) => setWaybill(e.target.value)} /></label>
    </FormDialog>
  );
}

export function CompleteReceiptDialog({ r, onClose, onDone }: Base) {
  const [at, setAt] = useState("");
  const [file, setFile] = useState<File | null>(null);
  const take = r.lines.filter((l) => l.receiptLineHandlingCd === "RECEIVE"), wait = r.lines.filter((l) => l.receiptLineHandlingCd === "PENDING");
  const sum = (l: ReceiptLine[], k: "receivedQty" | "countedQty") => l.reduce((n, x) => n + x[k], 0);
  const less = take.filter((l) => l.receivedQty < (l.plannedQty ?? 0));
  const a = useReceiptAction(() => completeReceipt(r.receiptNo, r.rowVer, at ? `${at}:00` : null, file), (d) => onDone(d.applied === false ? "이미 완료한 입고입니다." : "입고를 완료했습니다. 검수를 마쳐야 팔 수 있습니다."));
  return (
    <FormDialog id="receipt-complete" title="입고 완료" okText="입고 완료" ok={r.certificateRequired ? !!at && !!file : !at === !file} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(undefined)}>
      <InfoList rows={[["받을 수량", `${num(sum(take, "receivedQty"))}개`], ["처리 대기", `${num(sum(wait, "countedQty"))}개`]]} />
      {less.length > 0 && <p className={form.notice}>예정보다 적게 받는 줄이 {less.length}개 있습니다. 나머지는 다음 입고로 받을 수 있습니다.</p>}
      <p className={form.small}>완료하면 되돌릴 수 없고 틀린 수량은 정정으로만 고칩니다. 받은 물건은 검수 대기 재고가 됩니다.</p>
      <p>수령증명서 {r.certificateRequired ? "(필수: 하도급법이 적용되는 발주입니다)" : "(선택)"}</p>
      <DateTime label="수령증명서 발급 일시" value={at} onChange={setAt} />
      <Pdf label="수령증명서 PDF" onChange={setFile} />
    </FormDialog>
  );
}

export function CancelWorkDialog({ r, inspection, onClose, onDone }: Omit<Base, "r"> & { r?: ReceiptDetail; inspection?: InspectionDetail }) {
  const [reason, setReason] = useState("");
  const what = r ? "입고" : "검수";
  const a = useReceiptAction<string>((x) => (r ? cancelReceipt(r.receiptNo, { rowVer: r.rowVer, reason: x }) : cancelInspection(inspection!.inspectionNo, { rowVer: inspection!.rowVer, reason: x })), () => onDone(`${what}를 취소했습니다.`));
  return (
    <FormDialog id="work-cancel" title={`${what} 취소`} okText={`${what} 취소`} ok={!!reason.trim()} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(reason.trim())}>
      <p className={form.small}>아직 재고에 들어가지 않은 작업만 취소합니다. 적은 수량은 쓰이지 않습니다.</p>
      <MemoField label="까닭 (필수)" value={reason} onChange={setReason} maxLength={REASON_MAX} />
    </FormDialog>
  );
}

export function DecideDialog({ line: l, accept, onClose, onDone }: { line: ReceiptLine; accept: boolean; onClose: () => void; onDone: (text: string, created?: string) => void }) {
  const a = useReceiptAction(() => decideLine(l.receiptLineId, accept), (d) => onDone(accept ? "받기로 했습니다. 새로 생긴 입고를 완료해야 재고가 늘어납니다." : "돌려보내기로 했습니다.", d.createdReceiptNo ?? undefined));
  return (
    <FormDialog id="line-decide" title={accept ? "처리 대기 물건 받기" : "처리 대기 물건 돌려보내기"} okText={accept ? "받기" : "돌려보내기"} ok busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(undefined)}>
      <InfoList rows={[["상품", `${l.styleNm} ${l.colorNm} / ${l.sizeCd}`], ["SKU", l.skuNo], ["수량", `${num(l.countedQty)}개`]]} />
      <p className={form.small}>{accept ? "이 물건만 담은 새 입고가 생깁니다." : "재고에 넣지 않고 협력사에 돌려보냅니다."} 정한 뒤에는 바꿀 수 없습니다.</p>
    </FormDialog>
  );
}

export function CorrectReceiptDialog({ r, onClose, onDone }: Base) {
  const lines = r.lines.filter((l) => l.receiptLineHandlingCd === "RECEIVE" && l.inboundPlanId != null);
  const [reason, setReason] = useState("");
  const [qty, setQty] = useState<Record<number, string>>({});
  const changed = lines.filter((l) => (qty[l.inboundPlanId!] ?? "").trim() !== "" && Number(qty[l.inboundPlanId!]) !== l.currentReceivedQty);
  const a = useReceiptAction((b: Parameters<typeof correctReceipt>[1]) => correctReceipt(r.receiptNo, b), () => onDone("입고 수량을 정정했습니다."));
  return (
    <FormDialog id="receipt-correct" title="입고 정정" okText="정정" wide ok={changed.length > 0 && changed.every((l) => /^\d{1,7}$/.test(qty[l.inboundPlanId!].trim())) && !!reason.trim()} busy={a.isPending} error={a.error} onClose={onClose}
      onSubmit={() => a.mutate({ reason: reason.trim(), lines: changed.map((l) => ({ inboundPlanId: l.inboundPlanId!, receivedQty: Number(qty[l.inboundPlanId!]) })) })}>
      <p className={form.small}>더하거나 뺄 수량이 아니라 맞는 수량을 적습니다. 처음 기록은 그대로 남고 정정 작업이 새로 생깁니다. 바꾸지 않을 줄은 비워 둡니다.</p>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="정정할 수량">
        <table className={table.table}>
          <thead><tr><th scope="col">상품</th><th scope="col" className={table.num}>지금 받은 수량</th><th scope="col" className={table.num}>검수한 수량</th><th scope="col">맞는 수량</th></tr></thead>
          <tbody>
            {lines.map((l) => (
              <tr key={l.receiptLineId}>
                <th scope="row">{l.colorNm} / {l.sizeCd} <span className={form.small}>{l.skuNo}</span></th><td className={table.num}>{num(l.currentReceivedQty)}</td><td className={table.num}>{num((l.normalQty ?? 0) + (l.defectiveQty ?? 0))}</td>
                <td><input className={form.control} inputMode="numeric" maxLength={7} aria-label={`${l.colorNm} ${l.sizeCd} 맞는 수량`} value={qty[l.inboundPlanId!] ?? ""} onChange={(e) => setQty({ ...qty, [l.inboundPlanId!]: e.target.value })} /></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <MemoField label="까닭 (필수)" value={reason} onChange={setReason} maxLength={REASON_MAX} />
    </FormDialog>
  );
}

export function NotifyDialog({ r, onClose, onDone }: Base) {
  // 서버가 검수를 마친 일시와 초까지 견준다. 분까지만 보내면 마친 그 분에는 적을 수 없다
  const [at, setAt] = useState(nowLocal(19));
  const [file, setFile] = useState<File | null>(null);
  const a = useReceiptAction((f: File) => notifyInspection(r.receiptNo, at.length === 16 ? `${at}:00` : at, f), () => onDone("검사 결과를 알린 것을 적었습니다."));
  return (
    <FormDialog id="receipt-notify" title="검사 결과 통지 적기" okText="저장" ok={!!at && !!file} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => file && a.mutate(file)}>
      <p className={form.notice}>이미 협력사에 알린 것을 적는 창입니다. 이 화면이 통지를 보내지는 않습니다. 적은 뒤에는 입고와 검수를 정정할 수 없습니다.</p>
      {r.noticeDueAt && <InfoList rows={[["통지 기한", dateTime(r.noticeDueAt)]]} />}
      <DateTime label="알린 일시 (필수)" value={at} onChange={setAt} seconds />
      <Pdf label="보낸 통지서 PDF (필수)" onChange={setFile} />
    </FormDialog>
  );
}
