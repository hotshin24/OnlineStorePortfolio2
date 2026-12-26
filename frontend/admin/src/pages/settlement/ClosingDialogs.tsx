import { useState } from "react";
import { FormDialog } from "../../components/ui/FormDialog";
import { InfoList } from "../../components/ui/InfoList";
import { MemoField } from "../../components/ui/DialogParts";
import { num, won } from "../../lib/format";
import { closingStep, ymText, type ClosingDetail, type ClosingStep } from "../../lib/settlement";
import { useSafeAction } from "../../lib/useSafeAction";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 월 마감 처리 창 (4차 정산, 30번). 누가 할 수 있는지는 서버가 정하고, 가마감한 사람의 마감은 서버와 DB가 함께 막는다.
const STEP: Record<ClosingStep, { title: string; warn: string; done: string }> = {
  "pre-close": { title: "가마감 계산", warn: "이 달의 매출, 원가, 잔액, 부가세, 회계 자료를 장부에서 다시 계산합니다. 앞서 계산한 값은 새 값으로 바뀝니다.", done: "가마감을 계산했습니다. 마감은 다른 사람이 합니다." },
  close: { title: "마감", warn: "마감하면 이 달의 숫자는 더 바뀌지 않습니다.", done: "마감했습니다." },
  "hand-over": { title: "회계에 넘김", warn: "넘긴 뒤에는 마감을 취소할 수 없습니다. 틀린 것은 다음 달의 조정으로 고칩니다.", done: "회계에 넘긴 것으로 적었습니다." },
  "cancel-close": { title: "마감 취소", warn: "가마감 상태로 돌아갑니다. 월을 OPEN으로 바꾸려면 다시 열기 요청과 다른 관리자의 승인이 필요합니다. 취소한 횟수와 까닭이 남습니다.", done: "마감을 취소했습니다." },
  finalize: { title: "결산 확정", warn: "되돌릴 수 없습니다. 이 달은 더 고칠 수 없습니다.", done: "결산을 확정했습니다." },
};

export function ClosingStepDialog({ c, step, onClose, onDone }: { c: ClosingDetail; step: ClosingStep; onClose: () => void; onDone: (t: string) => void }) {
  const [reason, setReason] = useState("");
  const [typed, setTyped] = useState("");
  const s = STEP[step];
  const m = useSafeAction(["settlementClosing", "settlementClosings", "settlementItemCosts", "settlementReopening", "settlementAdjustmentOptions"], (v: { rowVer: number; noteCn?: string }) => closingStep(c.closingYm, step, v), () => onDone(s.done));
  const memo = step === "cancel-close" ? "취소하는 까닭 (필수)" : step === "close" && c.checks.some((k) => k.levelCd === "MEMO") ? "남은 것이 있는 채 마감하는 까닭 (필수)" : null;
  const ok = (!memo || reason.trim() !== "") && (step !== "finalize" || typed.trim() === c.closingYm);
  return (
    <FormDialog id="closing-form" title={`${ymText(c.closingYm)} ${s.title}`} okText={s.title} ok={ok} busy={m.isPending} error={m.error} onClose={onClose}
      onSubmit={() => m.mutate({ rowVer: c.rowVer, ...(memo ? { noteCn: reason.trim() } : {}) })}>
      {step !== "pre-close" && <InfoList rows={[["풀리지 않은 차이", `${num(c.openDifferenceCnt)}건, ${won(c.openDifferenceAmt)}`], ["차변 합계", won(c.debitTotalAmt)], ["대변 합계", won(c.creditTotalAmt)]]} />}
      <p className={form.alert}>{s.warn}</p>
      {memo && <MemoField label={memo} value={reason} onChange={setReason} maxLength={300} />}
      {step === "finalize" && <label className={form.field}><span>확인을 위해 {c.closingYm}을 적으세요</span><input className={form.control} autoComplete="off" value={typed} onChange={(e) => setTyped(e.target.value)} /></label>}
      {step === "close" && c.estimatedCostItemCnt > 0 && <p className={styles.muted}>추정 원가로 계산한 품목 {num(c.estimatedCostItemCnt)}개가 들어 있습니다.</p>}
    </FormDialog>
  );
}
