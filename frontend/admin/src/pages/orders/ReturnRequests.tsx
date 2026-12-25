import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import { proxyReturn, type Claim } from "../../lib/returns";
import { CLAIM_APPLICANT, CLAIM_STATUS, RETURN_REASON } from "../../config/codes";
import { dateTime } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 관리자 34 주문 상세의 반품 신청 구역과 대리 신청 창 (클레임 CL-114 A, 2026-12-20).
// 도착 확인은 주문 상품 줄의 [반품 확인]이 하고, 서버가 진행 중 신청을 먼저 채운다 (CL-115 A).

const label = (list: readonly (readonly [string, string])[], v: unknown) => list.find(([c]) => c === v)?.[1] ?? String(v ?? "-");

export type ProxyItem = { orderItemNo: string; name: string; max: number };

export function ReturnRequestsSection({ claims, canProxy, onProxy }: { claims: Claim[]; canProxy: boolean; onProxy: () => void }) {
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
                      <td className={table.nowrap} rowSpan={c.items.length}>{label(CLAIM_STATUS, c.claimStatusCd)}</td>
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
      {canProxy && (
        <button type="button" className={styles.tool} onClick={onProxy}>
          대리 신청
        </button>
      )}
    </section>
  );
}

export function ProxyReturnDialog({ orderNo, items, onClose }: { orderNo: string; items: ProxyItem[]; onClose: () => void }) {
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
        <p className={form.small}>접수 일시는 배송 완료일부터 7일 안이어야 합니다. 불량, 오배송, 설명과 다름은 3개월까지 받습니다.</p>
        <MemoField value={memo} onChange={setMemo} label="메모 (고객이 말한 내용)" maxLength={334} />
      </form>
    </Dialog>
  );
}
