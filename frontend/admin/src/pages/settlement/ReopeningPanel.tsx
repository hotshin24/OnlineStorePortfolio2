import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { SectionCard } from "../../components/ui/SectionCard";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { approveReopening, decideReopening, fetchReopening, requestReopening } from "../../lib/settlementReopening";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";

// 월 상세와 별도로 재사용. c는 fetchClosing의 최신 응답을 그대로 전달한다.
export function ReopeningPanel({ ym, c }: { ym: string; c: { rowVer: number; settlementClosingStatusCd: string; handedOverAt?: string | null } }) {
  const { data: me } = useMe();
  const qc = useQueryClient();
  const read = can(me, "SCM_SETTLEMENT_CLOSING");
  const q = useQuery({ queryKey: ["settlementReopening", ym], queryFn: () => fetchReopening(ym), enabled: read });
  const [reason, setReason] = useState("");
  const [approveConfirmed, setApproveConfirmed] = useState(false);
  const [notice, setNotice] = useState("");
  const r = q.data?.request;
  const own = !!r && r.requestedByAdminUserId === me?.adminUserId;
  const available = q.isSuccess && !q.isFetching && !q.isError;
  const write = can(me, "SCM_SETTLEMENT_CLOSING", "WRITE");
  const approve = can(me, "SCM_SETTLEMENT_CLOSING", "APPROVE");
  const requestable = available && r === null && write && !c.handedOverAt && ["PRE_CLOSED", "CLOSED"].includes(c.settlementClosingStatusCd);
  const validReason = reason.trim().length > 0 && Array.from(reason.trim()).length <= 334;
  const refresh = () => Promise.all([
    "settlementClosing", "settlementClosings", "settlementReopening", "settlementOptions", "settlementAdjustmentOptions",
  ].map((key) => qc.invalidateQueries({ queryKey: [key] })));
  const m = useMutation({
    mutationFn: async (action: "request" | "approve" | "reject" | "withdraw") => {
      if (!available) throw new Error("최신 요청을 다시 조회하세요.");
      if (action === "request" && requestable && validReason) return requestReopening(ym, { rowVer: c.rowVer, reasonCn: reason.trim() });
      if (!r || r.closingReopeningStatusCd !== "REQUESTED") throw new Error("처리할 수 있는 요청이 없습니다.");
      if (action === "approve" && !own && approve && approveConfirmed) return approveReopening(ym, r.closingReopeningId, r.rowVer);
      if (validReason && ((action === "withdraw" && own && write) || (action === "reject" && !own && approve))) return decideReopening(ym, r.closingReopeningId, action as "withdraw" | "reject", { rowVer: r.rowVer, reasonCn: reason.trim() });
      throw new Error("권한, 확인 항목과 필수 사유를 확인하세요.");
    },
    onSuccess: () => { setReason(""); setApproveConfirmed(false); setNotice("처리를 저장했습니다. 최신 월 상태와 요청을 확인하세요."); },
    onSettled: refresh,
  });
  if (!read) return null;
  const pending = available && r?.closingReopeningStatusCd === "REQUESTED";
  const busy = m.isPending || q.isFetching;
  return <SectionCard title="월 마감 다시 열기">
    {q.isPending && <p role="status">요청 조회 중…</p>}
    {q.isError && <p className={form.alert} role="alert">{errorText(q.error)}</p>}
    <button type="button" disabled={busy} onClick={() => { void q.refetch(); }}>요청 다시 조회</button>
    {available && r === null && <p>진행 중인 요청이 없습니다.</p>}
    {r && <dl className={table.dl}>
      <dt>요청 번호</dt><dd>{r.closingReopeningId}</dd><dt>요청자 번호</dt><dd>{r.requestedByAdminUserId}</dd>
      <dt>상태</dt><dd>{r.closingReopeningStatusCd}</dd><dt>사유</dt><dd>{r.requestReasonCn}</dd>
      <dt>이전 마감 버전</dt><dd>{r.beforeClosingVersionNo}</dd><dt>이전 상태</dt><dd>{r.beforeClosingStatusCd}</dd>
      <dt>이전 회계 기준</dt><dd>{r.beforeAccountingPolicyVer ?? "미지정"}</dd>
    </dl>}
    {r?.closingReopeningStatusCd === "APPROVED" && <p>승인된 요청입니다. 재가마감하면 진행 요청이 해제됩니다.</p>}
    {(requestable || (pending && ((own && write) || (!own && approve)))) && <>
      <label className={form.field}>요청·반려·거두기 사유 (필수, 334자 이하)<textarea value={reason} onChange={(e) => setReason(e.target.value)} disabled={busy} /></label>
      {requestable && <button type="button" disabled={busy || !validReason} onClick={() => m.mutate("request")}>다시 열기 요청</button>}
      {pending && own && write && <button type="button" disabled={busy || !validReason} onClick={() => m.mutate("withdraw")}>요청 거두기</button>}
      {pending && !own && approve && <>
        <label><input type="checkbox" checked={approveConfirmed} onChange={(e) => setApproveConfirmed(e.target.checked)} disabled={busy} />승인하면 월은 OPEN으로 돌아가며 전기 자료는 보존됩니다.</label>
        <button type="button" disabled={busy || !approveConfirmed} onClick={() => m.mutate("approve")}>다시 열기 승인</button>
        <button type="button" disabled={busy || !validReason} onClick={() => m.mutate("reject")}>반려</button>
      </>}
    </>}
    {notice && <p role="status">{notice}</p>}
    {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
  </SectionCard>;
}
