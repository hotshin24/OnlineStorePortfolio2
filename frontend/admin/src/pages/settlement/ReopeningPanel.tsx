import { useState } from "react";
import { useQuery } from "@tanstack/react-query";
import { SectionCard } from "../../components/ui/SectionCard";
import { InfoList } from "../../components/ui/InfoList";
import { MemoField } from "../../components/ui/DialogParts";
import { FormDialog } from "../../components/ui/FormDialog";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { label, SETTLEMENT_CLOSING_STATUS } from "../../config/codes";
import { approveReopening, decideReopening, fetchReopening, requestReopening, type ClosingDetail, type Reopening } from "../../lib/settlement";
import { useSafeAction } from "../../lib/useSafeAction";
import form from "../../components/ui/Form.module.css";
const titles = { request: "다시 열기 요청", approve: "다시 열기 승인", withdraw: "요청 거두기", reject: "반려" };
type Action = keyof typeof titles;
const states: Record<string, string> = { REQUESTED: "승인 대기", APPROVED: "승인됨 · 재가마감 대기" };
export function ReopeningPanel({ c }: { c: ClosingDetail }) {
  const { data: me } = useMe();
  const q = useQuery({ queryKey: ["settlementReopening", c.closingYm], queryFn: () => fetchReopening(c.closingYm), enabled: can(me, "SCM_SETTLEMENT_CLOSING") });
  const [action, setAction] = useState<Action | null>(null);
  const r = q.data?.request;
  const own = r?.requestedByAdminUserId === me?.adminUserId;
  const write = can(me, "SCM_SETTLEMENT_CLOSING", "WRITE"), approve = can(me, "SCM_SETTLEMENT_CLOSING", "APPROVE");
  const requestable = !c.handedOverAt && ["PRE_CLOSED", "CLOSED"].includes(c.settlementClosingStatusCd);
  if (!can(me, "SCM_SETTLEMENT_CLOSING")) return null;
  return <SectionCard title="월 마감 다시 열기">
    {q.error ? <p role="alert" className={form.alert}>{errorText(q.error)} <button type="button" onClick={() => void q.refetch()}>다시 조회</button></p> : !q.data ? <p>요청을 읽는 중입니다.</p> : r ? <>
      <InfoList rows={[["요청 번호", r.closingReopeningId], ["요청자 번호", r.requestedByAdminUserId], ["사유", r.requestReasonCn], ["상태", states[r.closingReopeningStatusCd] ?? r.closingReopeningStatusCd], ["요청 전 마감 버전", r.beforeClosingVersionNo], ["요청 전 상태", label(SETTLEMENT_CLOSING_STATUS, r.beforeClosingStatusCd)], ["요청 전 회계 기준", r.beforeAccountingPolicyVer ?? "미지정"]]} />
      {r.closingReopeningStatusCd === "REQUESTED" && <div>
        {own && write && <button type="button" onClick={() => setAction("withdraw")}>{titles.withdraw}</button>}
        {!own && approve && <><button type="button" onClick={() => setAction("approve")}>{titles.approve}</button><button type="button" onClick={() => setAction("reject")}>{titles.reject}</button></>}
      </div>}
      {r.closingReopeningStatusCd === "APPROVED" && <p>월이 열렸습니다. 전기 자료는 보존되며, 가마감을 다시 계산하면 요청이 종료됩니다.</p>}
    </> : <><p>진행 중인 요청이 없습니다.</p>{write && requestable && <button type="button" onClick={() => setAction("request")}>{titles.request}</button>}</>}
    {action && !q.error && q.data && (action === "request" ? !r && write && requestable : r?.closingReopeningStatusCd === "REQUESTED" && (action === "withdraw" ? own && write : !own && approve)) && <ReopeningDialog key={`${action}-${r?.closingReopeningId ?? 0}`} c={c} request={r ?? null} action={action} onClose={() => setAction(null)} />}
  </SectionCard>;
}
function ReopeningDialog({ c, request: r, action, onClose }: { c: ClosingDetail; request: Reopening | null; action: Action; onClose: () => void }) {
  const [reason, setReason] = useState("");
  const m = useSafeAction(["settlementClosing", "settlementClosings", "settlementReopening", "settlementAdjustmentOptions"], async () => {
    if (action === "request") await requestReopening(c.closingYm, { rowVer: c.rowVer, reasonCn: reason.trim() });
    else if (r && action === "approve") await approveReopening(c.closingYm, r.closingReopeningId, r.rowVer);
    else if (r && (action === "withdraw" || action === "reject")) await decideReopening(c.closingYm, r.closingReopeningId, action, { rowVer: r.rowVer, reasonCn: reason.trim() });
  }, onClose);
  return <FormDialog id="reopening-form" title={titles[action]} okText={titles[action]} ok={action === "approve" || (reason.trim().length > 0 && reason.length <= 334)} busy={m.isPending} error={m.error} onClose={onClose} onSubmit={() => m.mutate(undefined)}>
    {action === "approve" ? <p className={form.alert}>승인하면 월 상태가 OPEN으로 바뀝니다. 기존 전기 자료는 보존되며, 가마감을 다시 계산해야 합니다.</p> : <MemoField label="사유 (필수)" value={reason} onChange={setReason} maxLength={334} />}
  </FormDialog>;
}
