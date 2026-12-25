import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { proxyReturn, recordNotArrived, type Claim } from "../../lib/returns";
import { CLAIM_APPLICANT, CLAIM_STATUS, NOT_ARRIVED_CAUSE, RETURN_REASON } from "../../config/codes";
import { date, dateTime, won } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 관리자 34 주문 상세의 반품 신청 구역과 대리 신청 창 (클레임 CL-114 A, 2026-12-20).
// 도착 확인은 주문 상품 줄의 [반품 확인]이 하고, 서버가 진행 중 신청을 먼저 채운다 (CL-115 A).

const label = (list: readonly (readonly [string, string])[], v: unknown) => list.find(([c]) => c === v)?.[1] ?? String(v ?? "-");

export type ProxyItem = { orderItemNo: string; name: string; max: number };

export function ReturnRequestsSection({ claims, canProxy, onProxy, onNotArrived }: { claims: Claim[]; canProxy: boolean; onProxy: () => void; onNotArrived?: (c: Claim) => void }) {
  return (
    <section className={styles.block} aria-labelledby="sec-returns">
      <h2 id="sec-returns">반품 신청</h2>
      <div className={table.wrap}>
        <table className={table.table}>
          <thead>
            <tr>
              <th>신청 번호</th>
              <th>신청자</th>
              <th>상태</th>
              <th>상품 · 사유</th>
              <th className={table.num}>신청 · 받음</th>
              <th>신청 일시</th>
            </tr>
          </thead>
          <tbody>
            {claims.length === 0 && (
              <tr>
                <td colSpan={6} className={styles.muted}>반품 신청이 없습니다.</td>
              </tr>
            )}
            {claims.map((c) =>
              c.items.map((i, k) => (
                <tr key={`${c.claimNo}-${i.orderItemNo}`}>
                  {k === 0 && (
                    <>
                      <td className={table.nowrap} rowSpan={c.items.length}>{c.claimNo}</td>
                      <td className={table.nowrap} rowSpan={c.items.length}>{label(CLAIM_APPLICANT, c.applicantTypeCd)}</td>
                      <td className={table.nowrap} rowSpan={c.items.length}>
                        {label(CLAIM_STATUS, c.claimStatusCd)}
                        {onNotArrived && c.claimStatusCd === "APPROVED" && (
                          <><br /><button type="button" className={styles.toolSmall} onClick={() => onNotArrived(c)} aria-label={`${c.claimNo} 오지 않은 반품 확인`}>오지 않은 반품 확인</button></>
                        )}
                      </td>
                    </>
                  )}
                  <td>
                    {i.styleNm} <span className={styles.muted}>{i.colorNm}/{i.sizeNm} · {label(RETURN_REASON, i.reasonCd)}</span>
                    {i.reasonDetail && <><br /><span className={styles.muted}>{i.reasonDetail}</span></>}
                  </td>
                  <td className={table.num}>{i.requestedQty} · {i.approvedQty}</td>
                  {k === 0 && <td className={table.nowrap} rowSpan={c.items.length}>{dateTime(c.requestedAt)}</td>}
                </tr>
              )),
            )}
          </tbody>
        </table>
      </div>
      {claims.some((c) => c.reasonChanges?.length) && (
        <>
          <h3>검수에서 확정한 사유</h3>
          <div className={table.wrap} tabIndex={0} role="region" aria-label="검수에서 확정한 사유 기록">
            <table className={table.table}>
              <thead><tr><th>확인 일시</th><th>신청 번호</th><th>사유</th><th>환불액</th><th>까닭과 증빙</th><th>확인한 사람</th></tr></thead>
              <tbody>
                {claims.flatMap((c) => (c.reasonChanges ?? []).map((r, n) => {
                  const same = r.fromCd === r.toCd, item = c.items.find((i) => i.claimItemId === r.claimItemId);
                  return (
                    <tr key={`${c.claimNo}-r${n}`}>
                      <td className={table.nowrap}>{dateTime(r.at)}</td>
                      <td className={table.nowrap}>{c.claimNo}{r.seq != null && <><br /><span className={styles.muted}>{r.seq}번째 확인</span></>}</td>
                      <td>{item && <>{item.styleNm}<br /></>}{same ? `${label(RETURN_REASON, r.toCd)} (신청 그대로)` : `${label(RETURN_REASON, r.fromCd)} → ${label(RETURN_REASON, r.toCd)}`}</td>
                      <td className={table.nowrap}>{r.refundAfter == null ? "-" : r.refundBefore == null || r.refundBefore === r.refundAfter ? won(r.refundAfter) : `${won(r.refundBefore)} → ${won(r.refundAfter)}`}</td>
                      <td>{r.why ?? "-"}{r.evidence && <><br /><span className={styles.muted}>{r.evidence}</span></>}</td>
                      <td className={table.nowrap}>{r.adminNm ?? "-"}</td>
                    </tr>
                  );
                }))}
              </tbody>
            </table>
          </div>
        </>
      )}
      {claims.some((c) => c.checks?.length) && (
        <>
          <h3>오지 않은 반품 확인 기록</h3>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead><tr><th>확인 일시</th><th>신청 번호</th><th>까닭</th><th>확인한 근거</th><th>결과</th><th>확인한 사람</th></tr></thead>
              <tbody>
                {claims.flatMap((c) => (c.checks ?? []).map((k, i) => (
                  <tr key={`${c.claimNo}-${i}`}>
                    <td className={table.nowrap}>{dateTime(k.loggedAt)}</td><td className={table.nowrap}>{c.claimNo}</td><td className={table.nowrap}>{label(NOT_ARRIVED_CAUSE, k.causeCd)}</td><td>{k.evidence}</td>
                    <td className={table.nowrap}>{k.resultCd === "CLOSED" ? "신청을 닫음" : "기록만, 계속 기다림"}</td><td className={table.nowrap}>{k.adminNm ?? "-"}</td>
                  </tr>
                )))}
              </tbody>
            </table>
          </div>
        </>
      )}
      {canProxy && (
        <button type="button" className={styles.tool} onClick={onProxy}>
          대리 신청
        </button>
      )}
    </section>
  );
}

const EVIDENCE = { min: 10, max: 300 };

/** 오지 않은 반품 확인 (STB-103, 대기-30 A): 기간이 지났다는 것만으로는 닫지 않는다. 고객이 보내지 않은 것이 확인된 때만 닫고, 택배사·회사·모름은 기록만 남긴다 */
export function NotArrivedDialog({ orderNo, claim: c, onClose, onDone }: { orderNo: string; claim: Claim; onClose: () => void; onDone: (text: string) => void }) {
  const qc = useQueryClient();
  const [cause, setCause] = useState("");
  const [evidence, setEvidence] = useState("");
  const reload = () => ["order", "orders", "orderClaims", "returns"].forEach((k) => qc.invalidateQueries({ queryKey: [k] }));
  const m = useMutation({
    mutationFn: () => recordNotArrived(orderNo, c.claimNo, { cause, evidence: evidence.trim(), rowVersion: c.rowVersion }),
    onSuccess: (r) => {
      reload();
      onDone(r.closed ? "반품 신청을 닫았습니다." : "확인 기록을 남겼습니다. 반품 신청은 그대로 도착을 기다립니다.");
    },
    onError: reload,
  });
  const close = cause === "CUSTOMER", blocked = close ? c.closeBlocked : null, n = evidence.trim().length;
  return (
    <Dialog title="오지 않은 반품 확인" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={cause !== "" && !blocked && n >= EVIDENCE.min} okText={close ? "신청 닫기" : "확인 기록 남기기"} onCancel={onClose} formId="not-arrived-form" />}>
      <form id="not-arrived-form" className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={styles.lead}>{c.claimNo} · 신청 {dateTime(c.requestedAt)}{c.closableFrom && ` · 닫을 수 있는 날 ${date(c.closableFrom)}부터`}</p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <SelectField label="오지 않은 까닭 (필수)" value={cause} onChange={setCause} list={NOT_ARRIVED_CAUSE} empty="고르세요" />
        {close && !blocked && <p className={form.small}>신청을 닫습니다. 이미 받은 상품의 환불은 그대로입니다. 닫은 뒤 물건이 오면 처음 신청한 일시로 대리 신청을 하고 받습니다.</p>}
        {blocked && <p className={form.notice} role="status">{blocked}</p>}
        {cause !== "" && !close && <p className={form.small}>신청을 닫지 않고 확인한 내용만 남깁니다. 고객의 반품 신청은 그대로입니다.</p>}
        <MemoField value={evidence} onChange={setEvidence} label={`확인한 근거 (필수, ${EVIDENCE.min}자 이상)`} maxLength={EVIDENCE.max} />
        <p className={form.small}>언제 누구에게 무엇을 확인했는지 적습니다. 예: 12월 24일 고객과 통화, 보내지 않기로 했다고 함.</p>
      </form>
    </Dialog>
  );
}

export function ProxyReturnDialog({ orderNo, items, closedAt, onClose }: { orderNo: string; items: ProxyItem[]; closedAt?: string | null; onClose: () => void }) {
  const qc = useQueryClient();
  const [itemNo, setItemNo] = useState(items[0]?.orderItemNo ?? "");
  const [qty, setQty] = useState("1");
  const [reason, setReason] = useState("SIMPLE_CHANGE_OF_MIND");
  const [receivedAt, setReceivedAt] = useState("");
  const [memo, setMemo] = useState("");
  const max = items.find((i) => i.orderItemNo === itemNo)?.max ?? 0;
  const q = Number(qty);
  const m = useMutation({
    mutationFn: () => proxyReturn(orderNo, { items: [{ orderItemNo: itemNo, qty: q, reasonCd: reason }], reasonDetail: memo, receivedAt: `${receivedAt}:00` }),
    onSuccess: () => {
      ["order", "orders", "orderClaims"].forEach((k) => qc.invalidateQueries({ queryKey: [k] }));
      onClose();
    },
  });
  const ok = itemNo !== "" && Number.isInteger(q) && q >= 1 && q <= max && receivedAt !== "";
  return (
    <Dialog
      title="반품 대리 신청"
      open
      onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={ok} okText="신청" onCancel={onClose} formId="proxy-return-form" />}
    >
      <form id="proxy-return-form" className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={form.small}>
          고객센터가 전화·메일로 받은 반품을 고객 대신 신청합니다. 신청은 바로 승인되고, 상품이 도착하면 주문 상품 줄의 [반품 확인]으로 받습니다.
        </p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <SelectField label="주문 상품" value={itemNo} onChange={setItemNo} list={items.map((i) => [i.orderItemNo, `${i.name} (남은 ${i.max}개)`] as const)} />
        <div className={styles.pair}>
          <label className={form.field}>
            <span>수량</span>
            <input type="number" min={1} max={max} className={form.control} value={qty} onChange={(e) => setQty(e.target.value)} />
          </label>
          <SelectField label="사유" value={reason} onChange={setReason} list={RETURN_REASON} />
        </div>
        <label className={form.field}>
          <span>고객센터 접수 일시</span>
          <input type="datetime-local" required className={form.control} value={receivedAt} onChange={(e) => setReceivedAt(e.target.value)} />
        </label>
        {closedAt && (
          <p className={form.small}>
            오지 않아 닫은 신청이 있습니다. 그 물건이 도착한 것이면 처음 신청한 일시로 접수합니다. <button type="button" className={styles.toolSmall} onClick={() => setReceivedAt(closedAt.slice(0, 16))}>{dateTime(closedAt)} 넣기</button>
          </p>
        )}
        <p className={form.small}>접수 일시는 배송 완료일부터 7일 안이어야 합니다. 불량, 오배송, 설명과 다름은 3개월까지 받습니다.</p>
        <MemoField value={memo} onChange={setMemo} label="메모 (고객이 말한 내용)" maxLength={334} />
      </form>
    </Dialog>
  );
}
