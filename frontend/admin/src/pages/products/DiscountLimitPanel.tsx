import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { Loading } from "../../components/ui/Loading";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { dateTime, won } from "../../lib/format";
import { label } from "../../config/codes";
import { changeLimit, decideLimit, fetchLimit, LIMIT_REASON, LIMIT_STATUS, previewLimit, type LimitBody, type LimitChange, type LimitState } from "../../lib/discountLimits";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 상품 상세 "할인 한도" 구역 (STB-123, 할인한도-화면 수정 A). 한도를 넘는 할인은 요청할 수 없다. 늘리려면 다른 결재 권한자의 승인을 받는다.
const FORM = "discount-limit-form";
type Kind = "approve" | "reject" | "revoke";
const KIND: Record<Kind, string> = { approve: "승인", reject: "반려", revoke: "철회" };

const limitText = (rt: unknown, end: unknown) => (rt == null ? "회사 기본" : `${rt}%${end ? ` (${dateTime(end)}까지)` : ""}`);

export function DiscountLimitPanel({ styleId, onDone }: { styleId: number; onDone: (text: string) => void }) {
  const { data: me } = useMe();
  const { data: s, error } = useQuery({ queryKey: ["discountLimit", styleId], queryFn: () => fetchLimit(styleId), enabled: can(me, "PRD_PRICE_CHANGE") });
  const [open, setOpen] = useState<"change" | { kind: Kind; row: LimitChange } | null>(null);
  if (!can(me, "PRD_PRICE_CHANGE")) return null;
  const approver = can(me, "PRD_PRICE_CHANGE", "APPROVE");
  const pending = s?.history.find((h) => h.statusCd === "PENDING");
  const done = (text: string) => (setOpen(null), onDone(text));
  return (
    <section className={styles.block} aria-labelledby="sec-limit">
      <h2 id="sec-limit">할인 한도</h2>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {!s && !error && <Loading />}
      {s && (
        <>
          <dl className={table.dl}>
            <dt>지금 한도</dt>
            <dd>
              <b>{s.effectiveRt}%</b> {s.ended ? `상품에 정한 ${s.limitRt}%는 ${dateTime(s.endAt)}에 끝남, 지금은 회사 기본 ${s.companyDefaultRt}%`
                : s.limitRt == null ? "회사 기본" : `이 상품만 따로${s.endAt ? `, ${dateTime(s.endAt)}까지. 그 뒤에는 회사 기본 ${s.companyDefaultRt}%` : ""}`}
            </dd>
            <dt>결재 없이 할 수 있는 할인</dt>
            <dd>{s.basisRt}%까지{s.basisRt < s.effectiveRt && `. ${s.basisRt}%를 넘으면 한도를 올린 두 사람이 아닌 관리자가 승인해야 합니다`}</dd>
          </dl>
          <p className={form.small}>한도를 넘는 할인은 누구도 요청할 수 없습니다. 한도를 바꿔도 이미 만든 주문의 금액은 그대로입니다.</p>
          {pending && (
            <div className={form.notice}>
              <p>
                승인 대기: {pending.beforeEffectiveRt}% → {limitText(pending.afterLimitRt, pending.afterEndAt)} · {pending.requestedByNm} · {label(LIMIT_REASON, pending.reasonCd)}: {pending.reasonCn}
              </p>
              <div className={styles.tools}>
                {approver && pending.requestedBy !== me?.adminUserId && (["approve", "reject"] as const).map((k) => (
                  <button key={k} type="button" className={styles.tool} onClick={() => setOpen({ kind: k, row: pending })}>한도 변경 {KIND[k]}</button>
                ))}
                {pending.requestedBy === me?.adminUserId && <button type="button" className={styles.tool} onClick={() => setOpen({ kind: "revoke", row: pending })}>한도 변경 철회</button>}
              </div>
            </div>
          )}
          {(approver || can(me, "PRD_PRICE_CHANGE", "WRITE")) && <button type="button" className={styles.tool} onClick={() => setOpen("change")}>한도 바꾸기</button>}
          {s.history.length > 0 && (
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th>요청</th><th>변경</th><th>상태</th><th>까닭</th><th>요청자</th><th>결정</th><th>그때 넘던 할인</th></tr></thead>
                <tbody>
                  {s.history.map((h) => (
                    <tr key={h.id}>
                      <td className={table.nowrap}>{dateTime(h.requestedAt)}</td>
                      <td>{h.beforeEffectiveRt}% → {limitText(h.afterLimitRt, h.afterEndAt)}</td>
                      <td className={table.nowrap}>{label(LIMIT_STATUS, h.statusCd)}</td>
                      <td>{label(LIMIT_REASON, h.reasonCd)}: {h.reasonCn}</td>
                      <td className={table.nowrap}>{h.requestedByNm}</td>
                      <td>{h.decidedByNm ? `${h.decidedByNm}${h.commentCn ? `: ${h.commentCn}` : ""}` : h.directionCd === "REDUCE" ? "줄임이라 승인 없음" : "-"}</td>
                      <td className={table.nowrap}>진행 중 {h.runningOverCnt} · 예약 {h.reservedOverCnt}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
      {open === "change" && s && <ChangeDialog state={s} approver={approver} onClose={() => setOpen(null)} onDone={done} />}
      {open && open !== "change" && <DecideDialog {...open} onClose={() => setOpen(null)} onDone={done} />}
    </section>
  );
}

function useRefresh(styleId: number) {
  const qc = useQueryClient();
  return () => {
    for (const k of [["discountLimit", styleId], ["pendingLimits"], ["style"]]) void qc.invalidateQueries({ queryKey: k });
  };
}

function ChangeDialog({ state: s, approver, onClose, onDone }: { state: LimitState; approver: boolean; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useRefresh(s.styleId);
  const [company, setCompany] = useState(false);
  const [rt, setRt] = useState(String(s.limitRt ?? s.effectiveRt));
  const [end, setEnd] = useState("");
  const [reason, setReason] = useState("SEASON_OFF");
  const [cn, setCn] = useState("");
  const [seen] = useState({ seenLimitRt: s.limitRt, seenEndAt: s.endAt });   // 창을 연 때의 값. 그사이 바뀌었으면 서버가 409로 알린다
  const valid = company || (/^\d{1,2}$/.test(rt.trim()));
  const body: LimitBody = { limitRt: company ? null : Number(rt), endAt: company || !end ? null : `${end}:00`, reasonCd: reason, reasonCn: cn.trim(), ...seen };
  const changed = body.limitRt !== s.limitRt || body.endAt !== s.endAt;
  const impact = useQuery({ queryKey: ["limitPreview", s.styleId, body.limitRt, body.endAt], queryFn: () => previewLimit(s.styleId, body), enabled: valid && changed, retry: false, staleTime: 0, gcTime: 0 });
  const m = useMutation({
    mutationFn: () => changeLimit(s.styleId, body),
    onSuccess: (r) => (refresh(), onDone(r.statusCd === "APPLIED" ? "할인 한도를 줄였습니다." : "할인 한도를 올려 달라고 요청했습니다. 다른 결재 권한자가 승인하면 적용됩니다.")),
    onError: refresh,
  });
  const i = impact.data;
  const blocked = i?.directionCd === "REDUCE" && !approver;
  return (
    <Dialog title="할인 한도 바꾸기" open onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={valid && changed && !!i && !blocked && cn.trim() !== ""} okText={i?.directionCd === "REDUCE" ? "줄이기" : "승인 요청"} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>{s.styleNo} · 지금 {s.effectiveRt}%</p>
        <label className={form.check}><input type="checkbox" checked={company} onChange={(e) => setCompany(e.target.checked)} /> 회사 기본값 쓰기 ({s.companyDefaultRt}%)</label>
        {!company && (
          <>
            <label className={form.field}><span>한도 (%)</span><input type="number" min={0} max={99} required className={form.control} value={rt} onChange={(e) => setRt(e.target.value)} /></label>
            <label className={form.field}><span>끝나는 때 (비우면 계속)</span><input type="datetime-local" className={form.control} value={end} onChange={(e) => setEnd(e.target.value)} /></label>
          </>
        )}
        <div aria-live="polite">
          {impact.error && <p className={form.alert} role="alert">{errorText(impact.error)}</p>}
          {i && (
            <>
              <p className={form.small}>
                {i.directionCd === "EXPAND" ? "늘리는 변경입니다. 다른 결재 권한자가 승인해야 적용됩니다. 요청한 사람과 승인한 사람은 이 한도로 나가는 특별 할인을 승인할 수 없습니다."
                  : blocked ? "줄이는 변경은 바로 적용되어 가격 결재 권한이 필요합니다." : "줄이는 변경입니다. 바로 적용됩니다."}
              </p>
              {i.items.length === 0 ? <p className={form.small}>새 한도를 넘는 할인이 없습니다.</p> : (
                <>
                  <p className={form.notice}>새 한도를 넘는 할인: 진행 중 {i.items.filter((x) => x.running).length}개는 끝날 때까지 이어지고, 예약 {i.items.filter((x) => !x.running).length}개는 시작하는 때에 적용되지 않습니다.</p>
                  <div className={table.wrap}>
                    <table className={table.table}>
                      <thead><tr><th>할인</th><th className={table.num}>판매가</th><th className={table.num}>할인율</th><th>기간</th></tr></thead>
                      <tbody>{i.items.map((x) => (
                        <tr key={x.priceHistId}><td className={table.nowrap}>{x.running ? "진행 중" : "예약"}</td><td className={table.num}>{won(x.salePriceAmt)}</td><td className={table.num}>{x.discountRt}%</td>
                          <td>{dateTime(x.startAt)} ~ {x.endAt ? dateTime(x.endAt) : "계속"}</td></tr>
                      ))}</tbody>
                    </table>
                  </div>
                </>
              )}
            </>
          )}
        </div>
        <SelectField label="사유" value={reason} onChange={setReason} list={LIMIT_REASON} />
        <MemoField label="상세 사유 (필수)" value={cn} onChange={setCn} maxLength={334} />
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

function DecideDialog({ kind, row, onClose, onDone }: { kind: Kind; row: LimitChange; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useRefresh(row.styleId);
  const [comment, setComment] = useState("");
  const m = useMutation({ mutationFn: () => decideLimit(row.id, kind, comment.trim() || null), onSuccess: () => (refresh(), onDone(`할인 한도 변경을 ${KIND[kind]}했습니다.`)), onError: refresh });
  return (
    <Dialog title={`할인 한도 변경 ${KIND[kind]}`} open onClose={onClose}
      actions={<DialogActions formId={FORM} busy={m.isPending} ok={kind !== "reject" || comment.trim() !== ""} okText={KIND[kind]} onCancel={onClose} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>{row.beforeEffectiveRt}% → {limitText(row.afterLimitRt, row.afterEndAt)}</p>
        {kind === "approve" && <p className={form.small}>승인하면 바로 적용됩니다. 승인한 뒤에는 이 한도로 나가는 특별 할인을 승인할 수 없습니다.</p>}
        {kind !== "revoke" && <MemoField label={kind === "reject" ? "반려 의견 (필수)" : "의견 (선택)"} value={comment} onChange={setComment} maxLength={334} />}
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
