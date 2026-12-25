import { useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { confirmReturn, type ReturnResult } from "../../lib/orders";
import { REQUEST_CHANNEL } from "../../config/codes";
import { dateTime, won } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 고객 청약철회 반품 확인 창: 주문 상세와 출고 상세가 같이 쓴다 (OC-371 A, PYC-219 B, IC-544 A, IM-390 A, IM-728 A).
// 권한은 (DLV_SHIPMENT, WRITE) + 그 상품을 내보낸 창고 담당 (AD-51 A), 창고 범위는 서버가 본다.

// qty: 반품 목록에서 열면 그 신청의 남은 수량으로 미리 채움 (관리자 35 IM-958 A). 없으면 주문에 남은 수량
// requestedAt: 그 상품에 진행 중 반품 신청이 있으면 가장 이른 신청 일시 (접수 일시 칸을 미리 채움, 클레임 CL-115 A)
export type ReturnTarget = { orderItemId: number; name: string; remain: number; rowVersion: number; deliveredAt: unknown; requestedAt?: string | null; qty?: number };

const CHANNELS = REQUEST_CHANNEL.filter(([c]) => c === "PHONE" || c === "EMAIL");

function today(): string {
  const d = new Date();
  d.setMinutes(d.getMinutes() - d.getTimezoneOffset());
  return d.toISOString().slice(0, 10);
}

export function ReturnDialog({ target, onClose }: { target: ReturnTarget; onClose: () => void }) {
  const qc = useQueryClient();
  const reload = () => ["order", "orders", "orderClaims", "shipment", "shipments", "returns", "homeTodo"].forEach((k) => qc.invalidateQueries({ queryKey: [k] }));
  const { remain } = target;
  const [qty, setQty] = useState(String(target.qty ?? remain));
  const [normal, setNormal] = useState(String(target.qty ?? remain));
  const [channel, setChannel] = useState("PHONE");
  const [receivedAt, setReceivedAt] = useState(target.requestedAt ? target.requestedAt.slice(0, 16) : "");
  const [arrivedDt, setArrivedDt] = useState(today());
  const [memo, setMemo] = useState("");
  const [result, setResult] = useState<ReturnResult | null>(null);
  const q = Number(qty), n = Number(normal);
  // 미리 채운 신청 일시를 그대로 두면 초까지 보냄 (분으로 자르면 배송 완료와 같은 분에 신청한 건이 "배송 완료 전 접수"로 거절됨)
  const exactAt = target.requestedAt && receivedAt === target.requestedAt.slice(0, 16) ? target.requestedAt : `${receivedAt}:00`;
  const m = useMutation({
    mutationFn: () =>
      confirmReturn(target.orderItemId, { qty: q, normalQty: n, defectiveQty: q - n, receiptChannelCd: channel, receivedAt: exactAt, arrivedDt, memo, rowVersion: target.rowVersion }),
    onSuccess: (r) => {
      setResult(r);
      reload();
    },
    onError: (e) => isApiError(e) && e.code === "ROW_VERSION_CONFLICT" && reload(),
  });
  const ok = Number.isInteger(q) && q >= 1 && q <= remain && normal !== "" && Number.isInteger(n) && n >= 0 && n <= q && arrivedDt !== "" && receivedAt !== "";
  if (result)
    return (
      <Dialog title="반품 확인 완료" open onClose={onClose} actions={<button type="button" className={styles.ok} onClick={onClose}>닫기</button>}>
        <p className={styles.lead}>
          {result.seq}회차 반품을 확인했습니다 (누계 {result.returnedQty}개). 환불 {won(result.refundAmt ?? 0)}
          {result.waivedDeliveryFeeDeductedAmt > 0 && ` (면제 배송비 ${won(result.waivedDeliveryFeeDeductedAmt)} 차감)`}
          {result.deliveryFeeRefundedAmt > 0 && ` (처음 낸 배송비 ${won(result.deliveryFeeRefundedAmt)} 포함)`}을 요청했습니다.
        </p>
      </Dialog>
    );
  return (
    <Dialog
      title="고객 청약철회 반품 확인"
      open
      onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={ok} okText="반품 확인" onCancel={onClose} formId="return-dialog-form" />}
    >
      <form id="return-dialog-form" className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), m.mutate())}>
        <p className={form.small}>
          {target.name} · 남은 수량 {remain}개 · 배송 완료 {dateTime(target.deliveredAt)}. 저장하면 반품, 재고 입고, 환불 요청을 한 번에 만들고, 진행 중인 반품 신청이 있으면 그 신청을 채웁니다.
        </p>
        {m.error && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
        <div className={styles.pair}>
          <label className={form.field}>
            <span>반품 수량</span>
            <input type="number" min={1} max={remain} className={form.control} value={qty} onChange={(e) => setQty(e.target.value)} />
          </label>
          <label className={form.field}>
            <span>그중 정상 (나머지 불량)</span>
            <input type="number" min={0} max={q || 0} className={form.control} value={normal} onChange={(e) => setNormal(e.target.value)} />
          </label>
        </div>
        <div className={styles.pair}>
          <SelectField label="접수 경로" value={channel} onChange={setChannel} list={CHANNELS} />
          <label className={form.field}>
            <span>고객센터 접수 일시</span>
            <input type="datetime-local" required className={form.control} value={receivedAt} onChange={(e) => setReceivedAt(e.target.value)} />
          </label>
        </div>
        <p className={form.small}>접수 일시는 고객센터가 고객의 반품 신청을 받은 시각입니다. 배송 완료일부터 7일 안이어야 하며, 모르면 고객센터에 확인하세요. 불량·오배송·설명과 다른 상품이면 그 사유로 대신 접수한 뒤 확인합니다. 그때는 3개월까지 받고 배송비를 빼지 않습니다.</p>
        <label className={form.field}>
          <span>창고 도착 일자 (환불 기한을 세는 날)</span>
          <input type="date" className={form.control} value={arrivedDt} onChange={(e) => setArrivedDt(e.target.value)} />
        </label>
        <MemoField value={memo} onChange={setMemo} label="메모" />
      </form>
    </Dialog>
  );
}
