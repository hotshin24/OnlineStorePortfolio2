import { useState } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { fetchRefund } from "../../lib/payments";
import { date, dateTime, num, won } from "../../lib/format";
import { label, PAYMENT_REFUND_REASON, REFUND_HOLD_REASON, REFUND_REQUEST_STATUS } from "../../config/codes";
import { PaymentTabs } from "./PaymentTabs";
import { CancelTable } from "./CancelTable";
import { RejudgeDialog } from "./PaymentDialogs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 03 환불 요청 상세 (설계 관리자_결제_화면.pdf 4쪽 ①~⑦, 계좌 환불 ⑧은 2차, 구현 IM-560 A·IM-574 A).
// [다시 판정]은 보류 사유가 금액 대사 필요일 때만 (구현 IM-500 A). 결과 확인 대기 보류는 예외 처리함의 취소 행 처리로 풀림.
export function RefundDetailPage() {
  const { id = "" } = useParams();
  const reason = useAccessReason();
  const { data: me } = useMe();
  const ready = reasonReady(reason);
  const [open, setOpen] = useState(false);
  const { data, error } = useQuery({ queryKey: ["refund", id], queryFn: () => fetchRefund(id, reason!), enabled: ready });

  const head = (
    <>
      <Link to="/refund-requests" className={styles.back}>
        ← 환불 요청 목록
      </Link>
      <div className={`${styles.head} ${styles.pageHead}`}>
        <div>
          <h1 className={styles.title}>
            환불 요청 #{id}
            {data && <span className={table.badgeStrong}>{label(REFUND_REQUEST_STATUS, data.refundRequest.REFUND_REQUEST_STATUS_CD)}</span>}
          </h1>
          {data && (
            <p className={styles.sub}>
              주문 {can(me, "ORD_ORDER") ? <Link to={`/orders/${data.refundRequest.ORDER_NO}`}>{data.refundRequest.ORDER_NO}</Link> : data.refundRequest.ORDER_NO} · 요청{" "}
              {dateTime(data.refundRequest.REQUESTED_AT)}
            </p>
          )}
        </div>
        <AccessReasonBar />
      </div>
      <PaymentTabs />
    </>
  );
  if (!ready) return (<>{head}<p className={form.small}>오른쪽 위 열람 사유를 고르면 환불 요청을 불러옵니다.</p></>);
  if (error) return (<>{head}<p className={form.alert} role="alert">{errorText(error)}</p></>);
  if (!data) return (<>{head}<p className={form.small}>불러오는 중…</p></>);

  const r = data.refundRequest;
  const done = Number(r.PAYMENT_REFUND_COMPLETED_AMT ?? 0);
  return (
    <>
      {head}
      <div className={styles.grid}>
        <section className={styles.card} aria-labelledby="sec-basis">
          <h2 id="sec-basis">요청·근거</h2>
          <dl className={table.dl}>
            <dt>환불 사유</dt>
            <dd>{label(PAYMENT_REFUND_REASON, r.PAYMENT_REFUND_REASON_CD)}</dd>
            <dt>중복 방지 키</dt>
            <dd className={styles.muted}>{r.REFUND_REQUEST_KEY_VAL}</dd>
            {r.SHIPMENT_REQUEST_ITEM_ID && (
              <>
                <dt>결품 출고 요청 상품</dt>
                <dd>{r.SHIPMENT_REQUEST_ITEM_ID}</dd>
              </>
            )}
            <dt>상태</dt>
            <dd>
              {label(REFUND_REQUEST_STATUS, r.REFUND_REQUEST_STATUS_CD)} · 바뀐 때 {dateTime(r.REFUND_STATUS_CHANGED_AT)}
            </dd>
            <dt>보류</dt>
            <dd>{r.REFUND_HOLD_REASON_CD ? `${label(REFUND_HOLD_REASON, r.REFUND_HOLD_REASON_CD)} (${dateTime(r.REFUND_HOLD_STARTED_AT)}부터)` : "-"}</dd>
            <dt>처리 시작 · 완료</dt>
            <dd>
              {dateTime(r.PROCESS_STARTED_AT)} → {dateTime(r.COMPLETED_AT)}
            </dd>
          </dl>
          {r.REFUND_HOLD_REASON_CD === "RECONCILIATION_REQUIRED" && can(me, "PAY_PAYMENT", "WRITE") && (
            <button type="button" className={styles.tool} onClick={() => setOpen(true)}>
              다시 판정
            </button>
          )}
          {r.REFUND_HOLD_REASON_CD === "EXECUTION_UNKNOWN" && (
            <p className={form.small}>
              결과 확인 대기 보류는 <Link to="/payment-exceptions">예외 처리함</Link>의 취소 행을 처리하면 다시 판정됩니다.
            </p>
          )}
        </section>

        <section className={styles.card} aria-labelledby="sec-amt">
          <h2 id="sec-amt">금액 배분 · 환불 기한</h2>
          <dl className={table.dl}>
            <dt>총 환불액</dt>
            <dd>
              <b>{won(r.REFUND_TOTAL_AMT)}</b>
            </dd>
            <dt>PG 환불</dt>
            <dd>
              {won(r.PG_REFUND_AMT)} (완료 {won(done)})
            </dd>
            <dt>적립금 · 예치금 복원</dt>
            <dd>
              {num(r.POINT_RESTORE_AMT)} · {num(r.DEPOSIT_RESTORE_AMT)} (2차)
            </dd>
            <dt>기산일 · 기한</dt>
            <dd>
              {date(r.REFUND_BASE_DT)} · {date(r.REFUND_DUE_DT)}
            </dd>
          </dl>
        </section>
      </div>
      <section className={styles.block} aria-labelledby="sec-cancels">
        <h2 id="sec-cancels">결제 취소 행</h2>
        <CancelTable rows={data.cancels} showPayment />
      </section>
      {open && <RejudgeDialog refund={r} onClose={() => setOpen(false)} />}
    </>
  );
}
