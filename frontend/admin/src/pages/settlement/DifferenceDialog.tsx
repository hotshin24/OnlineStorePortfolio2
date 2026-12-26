import { useState, type FormEvent } from "react";
import { Link } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { InfoList } from "../../components/ui/InfoList";
import { DIFFERENCE_RESOLUTION, DIFFERENCE_STATUS, DIFFERENCE_TYPE, label, RECONCILIATION_KIND } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, dateTime, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { assignDifference, fetchDifference, reraiseDifference, resolveDifference, type DifferenceDetail, side, signed } from "../../lib/settlement";
import { useSafeAction } from "../../lib/useSafeAction";
import { Again, NotReady, SourceNote } from "./SettlementParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 차이 건 하나 (4차 정산, 30번). 처리하는 사이 대사가 금액을 고치면 서버가 409로 막고, 새 금액을 보인다. 쓴 글은 남는다 (S-6)
const KEYS = ["settlementDifference", "settlementDifferences", "settlementClosing", "settlementClosings"];

export function DifferenceDialog({ id, onOpen, onClose, onDone }: { id: number; onOpen: (id: number) => void; onClose: () => void; onDone: (t: string) => void }) {
  const { data: d, error, isLoading, refetch } = useQuery({ queryKey: ["settlementDifference", id], queryFn: () => fetchDifference(id) });
  if (!d) return <Dialog title="차이 건" open onClose={onClose} actions={<button type="button" className={styles.cancel} onClick={onClose}>닫기</button>}><NotReady loading={isLoading} error={error} retry={() => void refetch()} /></Dialog>;
  return <Body key={id} d={d} onOpen={onOpen} onClose={onClose} onDone={onDone} />;
}

function Body({ d, onOpen, onClose, onDone }: { d: DifferenceDetail; onOpen: (id: number) => void; onClose: () => void; onDone: (t: string) => void }) {
  const { data: me } = useMe();
  const [how, setHow] = useState("");
  const [memo, setMemo] = useState("");
  const [seen, setSeen] = useState(d);   // 사람이 보고 확인한 값. 뒤에서 새로 읽힌 금액으로 말없이 처리되지 않게 한다
  const id = d.reconciliationDifferenceId;
  const assign = useSafeAction(KEYS, () => assignDifference(id, d.rowVer), () => {});
  const m = useSafeAction(KEYS, () => resolveDifference(id, { differenceResolutionCd: how, handlingMemoCn: memo.trim(), rowVer: seen.rowVer }), () => onDone("차이를 처리했습니다."));
  const again = useSafeAction(KEYS, () => reraiseDifference(id, { reasonCn: memo.trim(), rowVer: d.rowVer }), (n: DifferenceDetail) => { setMemo(""); onOpen(n.reconciliationDifferenceId); });
  const ended = d.differenceStatusCd === "RESOLVED", raisable = ended && "reraise" in d.actions && d.actions.reraise === null;
  const moved = seen.differenceAmt !== d.differenceAmt || seen.ourAmt !== d.ourAmt || seen.counterpartAmt !== d.counterpartAmt;
  if (!moved && seen.rowVer !== d.rowVer) setSeen(d);   // 금액은 그대로고 담당만 바뀐 것
  const editable = "resolve" in d.actions && d.actions.resolve === null, blocked = [...new Set((ended ? [d.actions.reraise] : [d.actions.assign, d.actions.resolve]).filter((x): x is string => !!x))];
  const submit = (e: FormEvent) => { e.preventDefault(); if (how && memo.trim() && !moved) m.mutate(undefined); };
  const err = m.error ?? assign.error ?? again.error;
  return (
    <Dialog title="차이 건" open wide onClose={onClose} actions={editable ? <DialogActions busy={m.isPending} ok={!!how && memo.trim() !== "" && !moved} okText="처리" onCancel={onClose} formId="difference-form" /> : <button type="button" className={styles.cancel} onClick={onClose}>닫기</button>}>
      <form id="difference-form" className={styles.dialogForm} onSubmit={submit}>
        <SourceNote data={d} />
        {err ? <p className={form.alert} role="alert">{errorText(err)}</p> : null}
        {moved && <p className={form.alert} role="alert">그사이 금액이 바뀌었습니다. {signed(seen.differenceAmt)} → {signed(d.differenceAmt)} <button type="button" className={styles.toolSmall} onClick={() => setSeen(d)}>새 금액을 확인했습니다</button></p>}
        <InfoList rows={[
          ["대상", d.paymentNo && can(me, "PAY_PAYMENT") ? <Link to={`/payments/${d.paymentNo}`}>{d.targetText}</Link> : d.shipmentRequestId && can(me, "DLV_SHIPMENT") ? <Link to={`/shipments/${d.shipmentRequestId}`}>{d.targetText}</Link> : d.targetText],
          ["대사", `${label(RECONCILIATION_KIND, d.reconciliationKindCd)}${d.counterpartNm ? `, ${d.counterpartNm}` : ""}, ${date(d.periodStartDt)} ~ ${date(d.periodEndDt)}, ${d.runSn}번째 실행`],
          ["무엇이 다른가", <>{label(DIFFERENCE_TYPE, d.differenceTypeCd)} <Again d={d} /></>],
          ["지금 금액", `우리 ${side(d.ourAmt, d.ourVal)} / 상대 ${side(d.counterpartAmt, d.counterpartVal)} / 차이 ${signed(d.differenceAmt)}`],
          ["처음 찾은 금액", `우리 ${side(d.firstOurAmt)} / 상대 ${side(d.firstCounterpartAmt)}`],
          ["찾은 때", `${dateTime(d.firstDetectedAt)}부터 ${dateTime(d.lastDetectedAt)}까지 ${num(d.detectedCnt)}번`],
          ["상태", label(DIFFERENCE_STATUS, d.differenceStatusCd)], ["담당", d.responsibleAdminNm ?? "없음"],
          ...(d.differenceResolutionCd ? [["처리", `${label(DIFFERENCE_RESOLUTION, d.differenceResolutionCd)}, ${dateTime(d.resolvedAt)}`], ["처리 내용", d.handlingMemoCn ?? "-"]] as [string, string][] : []),
        ]} />
        {d.previousReconciliationDifferenceId != null && <button type="button" className={styles.toolSmall} onClick={() => onOpen(d.previousReconciliationDifferenceId!)}>앞서 해결한 건 보기</button>}
        {!ended && "assign" in d.actions && <button type="button" className={styles.toolSmall} disabled={d.actions.assign !== null || assign.isPending} onClick={() => assign.mutate(undefined)}>내가 맡기</button>}
        {blocked.map((b) => <p key={b} className={form.small}>{b}</p>)}
        {raisable && (
          <>
            <MemoField label="다시 올리는 까닭" value={memo} onChange={setMemo} maxLength={320} />
            <button type="button" className={styles.toolSmall} disabled={memo.trim() === "" || again.isPending} onClick={() => again.mutate(undefined)}>다시 올리기</button>
            <p className={form.small}>앞 건의 처리와 내용은 그대로 남고, 같은 차이가 새 건으로 올라갑니다.</p>
          </>
        )}
        {editable && (
          <>
            {!d.resolutionCds.includes("LOSS_POSTED") && can(me, "SCM_SETTLEMENT_ADJUSTMENT", "WRITE") && <p className={form.small}>손실로 처리하려면 먼저 요청하고 다른 사람의 승인을 받아야 합니다. <Link className={form.textLink} to={`/settlement-adjustments?differenceId=${id}`}>이 차이로 조정 요청하기</Link></p>}
            <SelectField label="어떻게 처리했나" value={how} onChange={setHow} empty="고르세요" list={DIFFERENCE_RESOLUTION.filter(([c]) => d.resolutionCds.includes(c))} />
            {how === "LOSS_POSTED" && <p className={form.notice}>승인된 손실·조정이 이 차이의 근거로 남습니다.</p>}
            <MemoField label="처리 내용 (필수)" value={memo} onChange={setMemo} maxLength={300} />
          </>
        )}
      </form>
    </Dialog>
  );
}
