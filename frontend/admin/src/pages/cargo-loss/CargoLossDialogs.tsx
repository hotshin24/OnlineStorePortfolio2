import { useState } from "react";
import { MemoField, PdfField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { label, LOSS_CLAIM_TYPE, LOSS_EVIDENCE_KIND } from "../../config/codes";
import { addClaimEvidence, allReceived, claimStep, useClaimAction, type ClaimDetail } from "../../lib/cargoLoss";
import { date, daysAgo, isAmount, money, num, won } from "../../lib/format";
import { ReceivedNote } from "./CargoLossParts";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";

// 운송 손실 청구 처리 창 (4차, 30번, IM-1607 A, 태그 트리 관리자화면_4차확장/06)
type Base = { c: ClaimDetail; onClose: () => void; onDone: (text: string) => void };
export type Simple = "request" | "withdraw" | "reject" | "approve" | "cancel";

const TEXT: Record<Simple, { title: string; ok: string; lead: string; why?: string; done: string }> = {
  request: { title: "승인 요청", ok: "승인 요청", lead: "요청하면 내용을 고칠 수 없습니다. 고치려면 요청을 거두세요. 승인은 다른 사람이 합니다.", done: "승인을 요청했습니다." },
  withdraw: { title: "요청 거두기", ok: "거두기", lead: "작성 중으로 돌아가 다시 고칠 수 있습니다.", why: "거두는 까닭 (필수)", done: "요청을 거뒀습니다." },
  reject: { title: "돌려보내기", ok: "돌려보내기", lead: "작성 중으로 돌아갑니다. 요청한 사람이 고쳐 다시 요청합니다.", why: "돌려보내는 까닭 (필수)", done: "돌려보냈습니다." },
  approve: { title: "청구 승인", ok: "승인", lead: "승인해도 상대에게 아무것도 보내지 않습니다. 담당자가 직접 청구한 뒤 청구한 날을 적습니다.", done: "승인했습니다." },
  cancel: { title: "청구 취소", ok: "청구 취소", lead: "아직 청구하기 전이라 취소할 수 있습니다. 되돌릴 수 없고, 다시 청구하려면 새로 작성합니다.", why: "취소하는 까닭 (필수)", done: "청구를 취소했습니다." },
};

export function StepDialog({ c, step, name, onClose, onDone }: Base & { step: Simple; name: (cargoShipmentItemId: number) => string }) {
  const t = TEXT[step];
  const [why, setWhy] = useState("");
  const a = useClaimAction(() => claimStep(c.cargoLossClaimNo, step, { rowVer: c.rowVer, ...(t.why ? { reason: why.trim() } : {}) }), () => onDone(t.done));
  return (
    <FormDialog id="claim-step" title={t.title} okText={t.ok} ok={!t.why || !!why.trim()} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(undefined)}>
      {step === "approve" && (<>
        <InfoList rows={[
          ["유형", label(LOSS_CLAIM_TYPE, c.lossClaimTypeCd)], ["상대", c.counterpartyVendorNm], ["청구액", `${money(c.claimForeignAmt, c.currencyCd)}${c.currencyCd === "KRW" ? "" : ` (약 ${won(c.claimKrwAmt)})`}`],
          ["잃은 수량", `${num(c.items.reduce((n, i) => n + i.lostQty, 0))}개`], ["청구 기한", `${date(c.claimDueDt)}, ${c.claimDueBasisCn}`], ["증빙", `${c.evidences.length}건`], ["요청한 사람", c.requestedByAdminNm ?? "-"],
        ]} />
        <ReceivedNote items={c.items} />
        <div className={table.wrap} tabIndex={0} role="region" aria-label="청구할 상품">
          <table className={table.table}>
            <thead><tr><th scope="col">상품</th><th scope="col" className={table.num}>실음</th><th scope="col" className={table.num}>받음</th><th scope="col" className={table.num}>잃음</th></tr></thead>
            <tbody>{c.items.map((i) => <tr key={i.cargoShipmentItemId}><th scope="row">{name(i.cargoShipmentItemId)}{allReceived(i) && <> <span className={table.badgeStrong}>모두 받음</span></>}</th><td className={table.num}>{num(i.shippedQty)}</td><td className={table.num}>{num(i.planReceivedQty)}</td><td className={table.num}>{num(i.lostQty)}</td></tr>)}</tbody>
          </table>
        </div>
      </>)}
      <p className={form.small}>{t.lead}</p>
      {t.why && <MemoField label={t.why} value={why} onChange={setWhy} maxLength={167} />}
    </FormDialog>
  );
}

const DateField = ({ label: name, value, min, onChange }: { label: string; value: string; min?: string; onChange: (v: string) => void }) => (
  <label className={form.field}><span>{name}</span><input type="date" className={form.control} min={min} max={daysAgo(0)} value={value} onChange={(e) => onChange(e.target.value)} /></label>
);
const NoField = ({ value, onChange }: { value: string; onChange: (v: string) => void }) => (
  <label className={form.field}><span>상대가 준 접수 번호 (있으면)</span><input className={form.control} maxLength={50} value={value} onChange={(e) => onChange(e.target.value)} /></label>
);

export function SubmitDialog({ c, onClose, onDone }: Base) {
  const [dt, setDt] = useState(daysAgo(0)), [no, setNo] = useState(c.counterpartyClaimNo ?? "");
  const a = useClaimAction(() => claimStep(c.cargoLossClaimNo, "submit", { rowVer: c.rowVer, submittedDt: dt, counterpartyClaimNo: no.trim() || null }), () => onDone("청구한 날을 적었습니다."));
  return (
    <FormDialog id="claim-submit" title="청구한 것으로 적기" okText="저장" ok={!!dt} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(undefined)}>
      <p className={form.small}>{c.counterpartyVendorNm}에 이미 청구한 뒤에 적습니다. 이 화면이 청구서를 보내지 않습니다. 적은 뒤에는 상품과 금액을 고칠 수 없습니다.</p>
      <DateField label="청구한 날" value={dt} min={date(c.lossConfirmedDt)} onChange={setDt} />
      {dt > date(c.claimDueDt) && <p className={form.alert} role="alert">청구 기한 {date(c.claimDueDt)}이 지난 날입니다. 그대로 적을 수 있지만 상대가 받아들이지 않을 수 있습니다.</p>}
      <NoField value={no} onChange={setNo} />
      {c.currencyCd !== "KRW" && <p className={form.small}>원화 금액은 청구한 날의 확인된 환율로 다시 셉니다.</p>}
    </FormDialog>
  );
}

export function DecisionDialog({ c, onClose, onDone }: Base) {
  const [amt, setAmt] = useState(c.acceptedForeignAmt == null ? "" : String(c.acceptedForeignAmt)), [dt, setDt] = useState(daysAgo(0)), [why, setWhy] = useState(c.decisionReasonCn ?? ""), [no, setNo] = useState(c.counterpartyClaimNo ?? "");
  const valid = isAmount(amt, c.currencyCd), less = valid && Number(amt) < c.claimForeignAmt, over = valid && Number(amt) > c.claimForeignAmt, answered = c.evidences.some((e) => e.kind === "DECISION");
  const a = useClaimAction(() => claimStep(c.cargoLossClaimNo, "decision", { rowVer: c.rowVer, acceptedForeignAmt: Number(amt), decidedDt: dt, reason: why.trim() || null, counterpartyClaimNo: no.trim() || null }), () => onDone("상대의 답을 적었습니다."));
  return (
    <FormDialog id="claim-decision" title="답 적기" okText="저장" ok={valid && !!dt && (!(less || over) || !!why.trim()) && (!over || answered)} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => a.mutate(undefined)}>
      <p className={form.small}>청구액은 {money(c.claimForeignAmt, c.currencyCd)}입니다. 거절했으면 0을 적습니다. 돈을 받기 전까지 다시 적을 수 있고, 앞의 답은 이력에 남습니다.</p>
      <label className={form.field}><span>인정한 금액 ({c.currencyCd})</span><input className={form.control} inputMode="decimal" maxLength={15} value={amt} onChange={(e) => setAmt(e.target.value)} aria-invalid={(over && !answered) || undefined} /></label>
      {over && <p className={form.alert} role="alert">청구한 금액보다 많습니다. 금액의 자릿수를 확인하세요. {answered ? "맞다면 까닭을 적어야 저장할 수 있습니다." : "맞다면 이 창을 닫고 상대의 답을 증빙(종류: 상대의 답)으로 먼저 올리세요. 그다음 까닭과 함께 저장할 수 있습니다."}</p>}
      <DateField label="답을 받은 날" value={dt} min={date(c.submittedDt)} onChange={setDt} />
      <NoField value={no} onChange={setNo} />
      <MemoField label={less ? "덜 인정한 까닭 (필수)" : over ? "더 인정한 까닭 (필수)" : "까닭"} value={why} onChange={setWhy} maxLength={334} />
    </FormDialog>
  );
}

export function EvidenceDialog({ c, onClose, onDone }: Base) {
  const [kind, setKind] = useState(""), [file, setFile] = useState<File | null>(null);
  const big = !!file && file.size > 10 * 1024 * 1024;
  const a = useClaimAction((f: File) => addClaimEvidence(c.cargoLossClaimNo, c.rowVer, kind, f), () => onDone("증빙을 올렸습니다."));
  return (
    <FormDialog id="claim-evidence" title="증빙 올리기" okText="올리기" ok={!!kind && !!file && !big} busy={a.isPending} error={a.error} onClose={onClose} onSubmit={() => file && a.mutate(file)}>
      <SelectField label="종류" value={kind} onChange={setKind} list={LOSS_EVIDENCE_KIND} empty="고르세요" />
      <PdfField label="PDF (10MB까지)" onChange={setFile} />
      {big && <p className={form.alert} role="alert">10MB를 넘는 파일은 올릴 수 없습니다.</p>}
      <p className={form.small}>올린 증빙은 지우거나 바꿀 수 없습니다.</p>
    </FormDialog>
  );
}
