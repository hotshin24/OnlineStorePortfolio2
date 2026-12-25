import { useEffect, useRef, useState } from "react";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { isApiError } from "../../lib/api";
import { errorText, seenErrorText } from "../../lib/errors";
import { fetchRefundByKey, isUnknownResult } from "../../lib/refundStatus";
import { NOT_SAVED, RefundProgress, SavedRefund, UnknownResult } from "../../components/ui/RefundOutcome";
import { confirmReturn, previewReturn, type ReturnInput, type ReturnPreview, type ReturnResult } from "../../lib/orders";
import { label, REQUEST_CHANNEL, RETURN_REASON, SELLER_RETURN_REASONS } from "../../config/codes";
import { dateTime, num, won } from "../../lib/format";
import form from "../../components/ui/Form.module.css";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";

// 고객 청약철회 반품 확인 창: 주문 상세와 출고 상세가 같이 쓴다 (OC-371 A, PYC-219 B, IC-544 A, IM-390 A, IM-728 A).
// 권한은 (DLV_SHIPMENT, WRITE) + 그 상품을 내보낸 창고 담당 (AD-51 A), 창고 범위는 서버가 본다.

// appliedQty: 고객이 신청한 수량. 안내로만 보이고, 칸은 비워 실제 도착한 수량을 넣게 한다 (환불화면 승인 조건 ①)
// requestedAt: 그 상품에 진행 중 반품 신청이 있으면 가장 이른 신청 일시 (접수 일시 칸을 미리 채움, 클레임 CL-115 A)
export type ReturnTarget = { orderItemId: number; name: string; remain: number; rowVersion: number; deliveredAt: unknown; requestedAt?: string | null; appliedQty?: number;
  // 고객이 신청할 때 고른 사유. 신청이 없으면 비움
  reasonCd?: string | null;
  // 택배로 회수하는 상품이면 창고에서 세어 지금 확인할 수 있는 수량과 아직 확인하지 않은 수량
  pickup?: { confirmable: number; open: number } | null;
};
const seller = (cd: string) => SELLER_RETURN_REASONS.includes(cd);
const named = (cd: string) => `${label(RETURN_REASON, cd)} (${seller(cd) ? "판매자 부담" : "고객 부담"})`;
const REASONS = RETURN_REASON.map(([c]): [string, string] => [c, named(c)]);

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
  const [qty, setQty] = useState("");
  const [normal, setNormal] = useState("");
  const [channel, setChannel] = useState("PHONE");
  const [receivedAt, setReceivedAt] = useState(target.requestedAt ? target.requestedAt.slice(0, 16) : "");
  const [arrivedDt, setArrivedDt] = useState(today());
  const [memo, setMemo] = useState("");
  // 검수한 사람이 직접 고른다. 처음에는 아무것도 골라 두지 않는다 (IM-1425 A)
  const [how, setHow] = useState<"" | "PICKUP" | "SENT">("");
  const [same, setSame] = useState<boolean | null>(target.reasonCd ? null : false);
  const [other, setOther] = useState("");
  const [why, setWhy] = useState("");
  const [evidence, setEvidence] = useState("");
  const [different, setDifferent] = useState(false);   // 분실로 환불한 것과 다른 상품임을 확인. 미리 볼 때마다 다시 묻는다
  const reason = same ? (target.reasonCd ?? "") : other;
  const explain = reason !== "" && !same && (target.requestedAt ? reason !== target.reasonCd : seller(reason));
  const [result, setResult] = useState<ReturnResult | null>(null);
  const q = Number(qty), n = Number(normal);
  // 미리 채운 신청 일시를 그대로 두면 초까지 보냄 (분으로 자르면 배송 완료와 같은 분에 신청한 건이 "배송 완료 전 접수"로 거절됨)
  const exactAt = target.requestedAt && receivedAt === target.requestedAt.slice(0, 16) ? target.requestedAt : `${receivedAt}:00`;
  // 저장 전 확인 (STB-42 A): 서버가 셈한 금액을 보이고, 본 그 내용(seen.body)만 저장한다. 금액이나 수량이 바뀌면 그 확인은 버리고 처음부터
  const [seen, setSeen] = useState<{ body: ReturnInput; p: ReturnPreview } | null>(null);
  const [notice, setNotice] = useState("");
  const [stale, setStale] = useState(false);   // 이 창이 연 때의 수량이 이미 옛것: 닫고 다시 열어야 한다
  const body: ReturnInput = { qty: q, normalQty: n, defectiveQty: q - n, receiptChannelCd: channel, receivedAt: exactAt, arrivedDt, memo: memo.trim(), rowVersion: target.rowVersion,
    confirmedReasonCd: reason, reasonChangeDesc: explain ? why.trim() : null, inspectionEvidenceDesc: explain ? evidence.trim() : null, ...(target.pickup ? { sentByCustomer: how === "SENT" } : {}) };
  const preview = useMutation({
    mutationFn: (b: ReturnInput) => previewReturn(target.orderItemId, b),
    onMutate: () => setNotice(""),   // 앞의 안내가 이번 오류를 가리지 않게
    onSuccess: (p, b) => (setDifferent(false), setSeen({ body: b, p })),
    onError: (e) => isApiError(e) && e.code === "ROW_VERSION_CONFLICT" && (setStale(true), reload()),
  });
  const headRef = useRef<HTMLParagraphElement>(null);
  const qtyRef = useRef<HTMLInputElement>(null);
  const [back, setBack] = useState(false);
  const checking = seen !== null;
  useEffect(() => (checking ? headRef.current?.focus() : back ? qtyRef.current?.focus() : undefined), [checking, back]);
  const restart = (text: string) => (setNotice(text), setBack(true), setSeen(null));
  const m = useMutation({
    mutationFn: (x: { body: ReturnInput; p: ReturnPreview }) => confirmReturn(target.orderItemId, { ...x.body, expectedRefundAmt: x.p.refundAmt, requestKey: x.p.requestKey, ...(x.p.lostRefundedQty ? { lostRefundedQty: x.p.lostRefundedQty } : {}) }),
    onSuccess: (r) => (setResult(r), reload()),
    onError: (e) => {
      if (isUnknownResult(e)) return;
      if (isApiError(e) && e.code === "ROW_VERSION_CONFLICT") {
        setStale(true);
        reload();
      }
      restart(seenErrorText(e));
    },
  });
  // 응답을 못 받았을 때: 요청 키로 서버의 처리 상태를 읽는다. 저장된 것이 없을 때만 처음부터 다시 확인하게 한다
  const verify = useMutation({
    mutationFn: (key: string) => fetchRefundByKey(key),
    onSuccess: (r) => {
      reload();
      if (r.saved) return;
      m.reset();
      restart(NOT_SAVED);
    },
  });
  const needMemo = !target.requestedAt;   // 고객이 신청한 반품은 그 신청이 근거다. 없으면 근거를 적는다
  const ok = !stale && Number.isInteger(q) && q >= 1 && q <= remain && normal !== "" && Number.isInteger(n) && n >= 0 && n <= q && arrivedDt !== "" && receivedAt !== "" && (!needMemo || memo.trim() !== "")
    && reason !== "" && (!explain || (why.trim() !== "" && evidence.trim() !== "")) && (!target.pickup || how === "SENT" || (how === "PICKUP" && q <= target.pickup.confirmable));
  if (result)
    return (
      <Dialog title="반품 확인 저장됨" open onClose={onClose} actions={<button type="button" className={styles.ok} onClick={onClose}>닫기</button>}>
        <p className={styles.lead}>
          {result.seq}회차 반품을 저장했습니다 (누계 {result.returnedQty}개)
          {result.waivedDeliveryFeeDeductedAmt > 0 && ` · 면제 배송비 ${won(result.waivedDeliveryFeeDeductedAmt)} 차감`}
          {result.deliveryFeeRefundedAmt > 0 && ` · 처음 낸 배송비 ${won(result.deliveryFeeRefundedAmt)} 포함`}
        </p>
        <RefundProgress id={result.refundRequestId} amt={result.refundAmt ?? 0} />
      </Dialog>
    );
  if (seen && verify.data?.saved)
    return (
      <Dialog title="반품 확인 저장됨" open onClose={onClose} actions={<button type="button" className={styles.ok} onClick={onClose}>닫기</button>}>
        <SavedRefund r={verify.data} expected={seen.p.refundAmt} />
      </Dialog>
    );
  if (seen) {
    const { p } = seen;
    const unknown = m.isError && isUnknownResult(m.error);
    const lost = p.lostRefundedQty ?? 0, before = p.refundAmtByRequestedReason;
    return (
      <Dialog
        title="고객 청약철회 반품 확인"
        open
        onClose={onClose}
        actions={
          <>
            <button type="button" className={styles.cancel} disabled={m.isPending || unknown} onClick={() => (m.reset(), restart(""))}>고치기</button>
            <button type="button" className={styles.ok} disabled={m.isPending || unknown || (lost > 0 && !different)} onClick={() => m.mutate(seen)}>{m.isPending ? "처리 중…" : `${won(p.refundAmt)} 환불하고 저장`}</button>
          </>
        }
      >
        <div className={styles.dialogForm}>
          <p className={styles.lead} tabIndex={-1} ref={headRef}>이대로 저장할까요? 실제로 도착한 상품과 견주어 보세요.</p>
          {unknown && <UnknownResult checking={verify.isPending} failed={verify.isError} onCheck={() => verify.mutate(seen.p.requestKey)} />}
          <dl className={table.dl}>
            <dt>상품</dt><dd>{p.itemNm}</dd>
            <dt>컬러 / 사이즈</dt><dd>{p.colorNm} / {p.sizeNm}</dd>
            <dt>주문 수량</dt><dd>{num(p.orderQty)}개{p.canceledQty > 0 && ` (취소 ${num(p.canceledQty)}개)`}</dd>
            <dt>기존 반품</dt><dd>{num(p.previousReturnedQty)}개</dd>
            <dt>이번 반품</dt><dd><b>{num(p.qty)}개</b> (정상 {num(p.normalQty)} · 불량 {num(p.defectiveQty)})</dd>
            <dt>남은 수량</dt><dd>{num(p.remainAfterQty)}개</dd>
            {target.reasonCd && <><dt>고객이 신청한 사유</dt><dd>{named(target.reasonCd)}</dd></>}
            <dt>검수해서 확정한 사유</dt><dd><b>{named(seen.body.confirmedReasonCd)}</b></dd>
          </dl>
          <dl className={table.dl}>
            <dt>상품 환불</dt><dd>{won(p.productRefundAmt)}</dd>
            {p.waivedDeliveryFeeDeductedAmt > 0 && <><dt>면제 배송비 차감</dt><dd>−{won(p.waivedDeliveryFeeDeductedAmt)}</dd></>}
            {!!p.returnShippingFeeDeductedAmt && <><dt>반품 배송비</dt><dd>−{won(p.returnShippingFeeDeductedAmt)}</dd></>}
            {!!p.pointShortageDeductedAmt && <><dt>이미 쓴 적립금 차감</dt><dd>−{won(p.pointShortageDeductedAmt)}</dd></>}
            {p.deliveryFeeRefundedAmt > 0 && <><dt>처음 낸 배송비</dt><dd>+{won(p.deliveryFeeRefundedAmt)}</dd></>}
            <dt>환불 예정액</dt><dd><b>{won(p.refundAmt)}</b></dd>
            {!!p.pointRestoreAmt && <><dt>돌려주는 적립금 (환불과 따로)</dt><dd>{won(p.pointRestoreAmt)}</dd></>}
            <dt>낸 돈 · 이미 환불</dt><dd>{won(p.paidAmt)} · {won(p.alreadyRefundedAmt)}</dd>
            <dt>이번 환불 뒤 남는 돈</dt><dd>{won(p.refundableLeftAmt)}</dd>
          </dl>
          {before !== undefined && before !== p.refundAmt && <p className={form.notice}>신청한 사유 그대로면 {won(before)}, 확정한 사유로는 {won(p.refundAmt)}입니다.</p>}
          {lost > 0 && (
            <div className={form.alert}>
              <p>이 주문 상품은 회수 중 분실로 {num(lost)}개를 이미 환불했습니다. 그 상품을 되찾은 것이면 여기서 저장하지 마세요. 두 번 환불하게 됩니다. 재고 화면의 현장 발견으로 넣어 주세요.</p>
              <label className={form.check}><input type="checkbox" checked={different} onChange={(e) => setDifferent(e.target.checked)} />분실로 환불한 {num(lost)}개와 다른 상품임을 확인했습니다</label>
            </div>
          )}
          <p className={form.small}>저장하면 반품, 재고 입고, 환불 요청을 한 번에 만듭니다. 환불은 되돌릴 수 없습니다.</p>
        </div>
      </Dialog>
    );
  }
  return (
    <Dialog
      title="고객 청약철회 반품 확인"
      open
      onClose={onClose}
      actions={<DialogActions busy={preview.isPending} ok={ok} okText="다음" onCancel={onClose} formId="return-dialog-form" />}
    >
      <form id="return-dialog-form" className={styles.dialogForm} onSubmit={(e) => (e.preventDefault(), ok && preview.mutate(body))}>
        <p className={form.small}>
          {target.name} · 남은 수량 {remain}개 · 배송 완료 {dateTime(target.deliveredAt)}. 다음에서 환불 예정액을 확인한 뒤 저장합니다.
        </p>
        {(preview.error || notice) && <p className={form.alert} role="alert">{preview.error ? (stale ? seenErrorText : errorText)(preview.error) : notice}</p>}
        {target.appliedQty !== undefined && <p className={form.small}>고객이 신청한 수량은 {target.appliedQty}개입니다. 신청 수량이 아니라 실제로 도착한 수량을 세어 넣으세요.</p>}
        <div className={styles.pair}>
          <label className={form.field}>
            <span>반품 수량 (실제 도착한 수)</span>
            <input ref={qtyRef} type="number" required min={1} max={remain} className={form.control} value={qty} onChange={(e) => setQty(e.target.value)} />
          </label>
          <label className={form.field}>
            <span>그중 정상 (나머지 불량)</span>
            <input type="number" required min={0} max={q || 0} className={form.control} value={normal} onChange={(e) => setNormal(e.target.value)} />
          </label>
        </div>
        {target.pickup && (
          <fieldset className={form.fieldset}>
            <legend className={form.legend}>어떻게 왔나요 (필수)</legend>
            <label className={form.check}><input type="radio" name="return-how" checked={how === "PICKUP"} disabled={target.pickup.confirmable < 1} onChange={() => setHow("PICKUP")} />택배로 회수 (지금 확인할 수 있는 {num(target.pickup.confirmable)}개, 아직 확인하지 않은 {num(target.pickup.open)}개)</label>
            <label className={form.check}><input type="radio" name="return-how" checked={how === "SENT"} onChange={() => setHow("SENT")} />고객이 직접 부침</label>
            {target.pickup.confirmable < 1 && <p className={form.small}>택배로 온 상품은 회수 화면에서 박스의 수량을 먼저 세어야 확인할 수 있습니다.</p>}
            {how === "PICKUP" && q > target.pickup.confirmable && <p className={form.small} role="status">창고에서 센 {num(target.pickup.confirmable)}개까지만 확인할 수 있습니다.</p>}
          </fieldset>
        )}
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>검수해서 확정한 사유 (필수)</legend>
          <p className={form.small}>{target.reasonCd ? `고객이 신청한 사유: ${named(target.reasonCd)}. ` : ""}상품을 보고 직접 고르세요. 사유에 따라 반품 배송비를 누가 내는지가 달라집니다.</p>
          {target.reasonCd && (
            <>
              <label className={form.check}><input type="radio" name="return-reason" checked={same === true} onChange={() => setSame(true)} />신청 사유 그대로</label>
              <label className={form.check}><input type="radio" name="return-reason" checked={same === false} onChange={() => setSame(false)} />다른 사유로 확정</label>
            </>
          )}
          {same === false && <SelectField label="확정한 사유" value={other} onChange={setOther} list={REASONS.filter(([c]) => c !== target.reasonCd)} empty="고르세요" />}
          {explain && (
            <>
              <MemoField label="바꾼 까닭 (필수)" value={why} onChange={setWhy} maxLength={80} />
              <MemoField label="검수에서 확인한 증빙 (필수, 예: 라벨 사진의 사이즈 S)" value={evidence} onChange={setEvidence} maxLength={80} />
              <p className={form.alert}>이 두 칸은 고객에게 그대로 보일 수 있는 글입니다. 다른 고객이나 직원의 이름, 내부 판단은 적지 마세요.</p>
            </>
          )}
        </fieldset>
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
        <MemoField value={memo} onChange={setMemo} label={needMemo ? "근거 (필수, 예: 고객센터 문의 번호, 도착 사진)" : "메모"} />
      </form>
    </Dialog>
  );
}
