import { useRef, useState, type FormEvent } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DateTimeField, DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { ADJUSTMENT_STATUS, ADJUSTMENT_TYPE, DIFFERENCE_TYPE, label } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, isAmount, num } from "../../lib/format";
import { fetchDifference, signed, ymText } from "../../lib/settlement";
import { correctAdjustment, decideAdjustment, downloadAdjustmentEvidence, fetchAdjustment, fetchAdjustmentOptions, requestAdjustment, uploadAdjustmentEvidence, useAdjustmentAction, type Adjustment, type AdjustmentInput } from "../../lib/settlementAdjust";
import { NotReady } from "./SettlementParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 손실·조정 요청과 판단 (4차 정산, 30번, IM-1603 A). 요청 키는 창마다 하나라, 응답이 끊겨 다시 눌러도 같은 요청이다.
const MAX = 10 * 1024 * 1024, FILES = 5;

export function AdjustmentRequestDialog({ differenceId, onClose, onDone }: { differenceId: number | null; onClose: () => void; onDone: (t: string) => void }) {
  const opt = useQuery({ queryKey: ["settlementAdjustmentOptions"], queryFn: fetchAdjustmentOptions });
  const diff = useQuery({ queryKey: ["settlementDifference", differenceId], queryFn: () => fetchDifference(differenceId!), enabled: differenceId !== null });
  const [requestKey] = useState(() => crypto.randomUUID());
  const [v, setV] = useState({ type: "", sign: "", amt: "", ym: "", account: "", at: "", why: "" });
  const [files, setFiles] = useState<File[]>([]);
  const uploaded = useRef(new Map<File, string>());
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x }));
  const open = opt.data?.openYm ?? null, late = v.type === "CLOSED_MONTH_ADJUSTMENT";
  const ymBad = !!v.ym && !!open && (late ? v.ym >= open : v.ym > open);
  const fileBad = files.length > FILES ? `증빙은 ${FILES}개까지 붙일 수 있습니다.` : files.some((f) => f.size > MAX) ? "10MB를 넘는 파일은 올릴 수 없습니다." : null;
  const amount = isAmount(v.amt) && Number(v.amt) > 0 && v.sign ? Number(v.amt) * (v.sign === "COST" ? 1 : -1) : null;
  const ok = !!open && !!v.type && amount !== null && !!v.ym && !ymBad && !!v.account && !!v.at && !!v.why.trim() && !fileBad && (differenceId !== null || files.length > 0) && (differenceId === null || !!diff.data);
  // 올린 파일은 이름을 기억해, 요청이 막혀 다시 눌러도 또 올리지 않는다
  const m = useAdjustmentAction(async (b: Omit<AdjustmentInput, "evidenceFiles">) => {
    const names: string[] = [];
    for (const f of files) {
      const name = uploaded.current.get(f) ?? (await uploadAdjustmentEvidence(f));
      uploaded.current.set(f, name);
      names.push(name);
    }
    return requestAdjustment({ ...b, evidenceFiles: names });
  }, (r: Adjustment) => onDone(`${r.adjustmentRequestNo}를 요청했습니다. 재무 승인자가 승인하면 원장에 적힙니다.`));
  const d = diff.data;
  return (
    <FormDialog id="adjustment-request" title="조정 요청" okText="요청" wide ok={ok} busy={m.isPending} error={m.error} onClose={onClose}
      onSubmit={() => amount !== null && m.mutate({ requestKey, adjustmentTypeCd: v.type, adjustmentAmt: amount, originalYm: v.ym, accountCd: v.account, reconciliationDifferenceId: differenceId, occurredAt: `${v.at}:00`, reasonCn: v.why.trim() })}>
      {opt.error && <p className={form.alert} role="alert">고를 목록을 읽지 못했습니다. {errorText(opt.error)}</p>}
      {opt.data && !open && <p className={form.alert} role="alert">지금 열린 달이 없어 요청할 수 없습니다. 월 마감 화면에서 달의 상태를 확인하세요.</p>}
      {diff.error && <p className={form.alert} role="alert">차이 건을 읽지 못했습니다. {errorText(diff.error)}</p>}
      {d && <InfoList rows={[["차이 건", d.targetText], ["무엇이 다른가", label(DIFFERENCE_TYPE, d.differenceTypeCd)], ["차이", signed(d.differenceAmt)]]} />}
      {open && <p className={form.small}>승인되면 {ymText(open)}에 반영됩니다.</p>}
      <SelectField label="유형" value={v.type} onChange={set("type")} empty="고르세요" list={ADJUSTMENT_TYPE.filter(([c]) => opt.data?.adjustmentTypeCds.includes(c))} />
      <SelectField label="비용인가 돌려받은 돈인가" value={v.sign} onChange={set("sign")} empty="고르세요" list={[["COST", "비용 (이익이 줄어듦)"], ["RECOVERY", "돌려받은 돈 (이익이 늘어남)"]]} />
      <label className={form.field}><span>금액 (원)</span><input className={form.control} inputMode="numeric" maxLength={14} value={v.amt} onChange={(e) => set("amt")(e.target.value)} /></label>
      {amount !== null && <p role="status" className={form.small}>원장에 {signed(amount)}으로 적힙니다.</p>}
      <SelectField label="계정" value={v.account} onChange={set("account")} empty="고르세요" list={(opt.data?.accounts ?? []).map((a) => [a.accountCd, a.accountNm] as const)} />
      <label className={form.field}><span>원래 달 (일이 생긴 달)</span><input type="month" className={form.control} value={v.ym} onChange={(e) => set("ym")(e.target.value)} aria-invalid={ymBad || undefined} /></label>
      {ymBad && open && <p className={form.alert} role="alert">원래 달은 {ymText(open)}{late ? "보다 앞이어야" : "보다 늦지 않아야"} 합니다.</p>}
      <DateTimeField label="일이 생긴 일시" value={v.at} onChange={set("at")} />
      <MemoField label="까닭 (필수)" value={v.why} onChange={set("why")} maxLength={334} />
      <label className={form.field}><span>증빙 PDF, PNG, JPG ({differenceId === null ? "필수" : "있으면"}, 5개까지)</span>
        <input type="file" multiple className={form.control} accept=".pdf,.png,.jpg,.jpeg" onChange={(e) => setFiles([...(e.target.files ?? [])])} /></label>
      {fileBad && <p className={form.alert} role="alert">{fileBad}</p>}
    </FormDialog>
  );
}

type Step = "approve" | "reject" | "withdraw" | "correct";
const STEP: Record<Step, { name: string; ok: string; lead: string; done: string }> = {
  approve: { name: "승인", ok: "승인", lead: "승인하면 원장에 바로 적히고 고치거나 지울 수 없습니다. 틀렸으면 반대 금액으로 정정합니다.", done: "승인했습니다. 원장에 적혔습니다." },
  reject: { name: "반려", ok: "반려", lead: "원장에는 아무것도 적히지 않습니다. 다시 하려면 새로 요청합니다.", done: "반려했습니다." },
  withdraw: { name: "요청 거두기", ok: "거두기", lead: "원장에는 아무것도 적히지 않습니다.", done: "요청을 거뒀습니다." },
  correct: { name: "정정 요청", ok: "정정 요청", lead: "이 줄과 금액이 반대인 줄을 넣는 요청을 만듭니다. 이것도 다른 사람이 승인해야 합니다. 바르게 다시 넣을 금액은 따로 요청하세요.", done: "정정을 요청했습니다. 승인을 받아야 원장이 바뀝니다." },
};

export function AdjustmentDialog({ id, onClose, onDone }: { id: number; onClose: () => void; onDone: (t: string) => void }) {
  const { data: a, error, isLoading, refetch } = useQuery({ queryKey: ["settlementAdjustment", id], queryFn: () => fetchAdjustment(id) });
  const [step, setStep] = useState<Step | null>(null);
  const [why, setWhy] = useState("");
  const file = useMutation({ mutationFn: (no: number) => downloadAdjustmentEvidence(id, no) });
  const m = useAdjustmentAction((s: Step) => (s === "correct" ? correctAdjustment(id, why.trim()) : decideAdjustment(id, s, { rowVer: a!.rowVer, reasonCn: why.trim() || null })), () => onDone(STEP[step!].done));
  const close = <button type="button" className={styles.cancel} onClick={onClose}>닫기</button>;
  if (!a) return <Dialog title="손실·조정 요청" open onClose={onClose} actions={close}><NotReady loading={isLoading} error={error} retry={() => void refetch()} /></Dialog>;
  const can = (s: Step) => s in a.actions && a.actions[s] === null, blocked = [...new Set(Object.values(a.actions).filter((x): x is string => !!x))];
  const need = step !== null && step !== "approve", ok = step !== null && can(step) && (!need || !!why.trim());
  const submit = (e: FormEvent) => { e.preventDefault(); if (ok && step && !m.isPending) m.mutate(step); };
  return (
    <Dialog title={`손실·조정 요청 ${a.adjustmentRequestNo}`} open wide onClose={onClose} actions={step ? <DialogActions busy={m.isPending} ok={ok} okText={STEP[step].ok} onCancel={() => setStep(null)} formId="adjustment-step" /> : close}>
      <form id="adjustment-step" className={styles.dialogForm} onSubmit={submit}>
        {m.error ? <p className={form.alert} role="alert">{errorText(m.error)}</p> : null}
        <InfoList rows={[
          ["상태", label(ADJUSTMENT_STATUS, a.adjustmentRequestStatusCd)], ["유형", `${label(ADJUSTMENT_TYPE, a.adjustmentTypeCd)}${a.correctionYn === "Y" ? ` (원장 #${a.originalAdjustmentLedgerId}의 정정)` : ""}`],
          ["금액", `${signed(a.adjustmentAmt)} (${a.adjustmentAmt > 0 ? "비용" : "돌려받은 돈"})`], ["계정", a.accountNm], ["원래 달", ymText(a.originalYm)], ["반영할 달", ymText(a.adjustmentYm)], ["일이 생긴 일시", dateTime(a.occurredAt)], ["까닭", a.reasonCn],
          ["차이 건", a.reconciliationDifferenceId == null ? "없음" : `#${a.reconciliationDifferenceId}`], ["요청", `${a.requestedByAdminNm ?? "-"}, ${dateTime(a.requestedAt)}`],
          ["판단", a.decidedAt ? `${a.decidedByAdminNm ?? "-"}, ${dateTime(a.decidedAt)}${a.decisionReasonCn ? ` (${a.decisionReasonCn})` : ""}` : "아직"], ["원장", a.adjustmentLedgerId == null ? "아직 적히지 않음" : `#${a.adjustmentLedgerId}에 적힘`],
        ]} />
        {file.error && <p className={form.alert} role="alert">{errorText(file.error)}</p>}
        <div className={styles.buttons}>
          {a.evidenceCnt === 0 ? <p className={form.small}>붙인 증빙이 없습니다.</p> : Array.from({ length: a.evidenceCnt }, (_, i) => <button key={i} type="button" className={styles.toolSmall} disabled={file.isPending} onClick={() => file.mutate(i + 1)}>증빙 {num(i + 1)} 받기</button>)}
        </div>
        {!step && <div className={styles.buttons}>{(Object.keys(STEP) as Step[]).filter(can).map((s) => <button key={s} type="button" className={styles.tool} onClick={() => { setWhy(""); setStep(s); }}>{STEP[s].name}</button>)}</div>}
        {!step && blocked.map((b) => <p key={b} className={form.small}>{b}</p>)}
        {step && <><p className={form.notice}>{STEP[step].lead}</p><MemoField label={need ? "까닭 (필수)" : "판단한 까닭"} value={why} onChange={setWhy} maxLength={334} /></>}
      </form>
    </Dialog>
  );
}
