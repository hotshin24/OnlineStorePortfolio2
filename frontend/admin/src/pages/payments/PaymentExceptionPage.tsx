import { useState } from "react";
import { Link } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import { fetchExceptions, type CancelAction } from "../../lib/payments";
import type { Row } from "../../lib/orders";
import { date, dateTime, num } from "../../lib/format";
import { CANCEL_MANUAL_CHECK_REASON, CANCEL_PROCESS_STATUS, label, MANUAL_CHECK_REASON, PAYMENT_CANCEL_REASON, PAYMENT_STATUS } from "../../config/codes";
import { PaymentTabs } from "./PaymentTabs";
import { Empty } from "./CancelTable";
import { CancelActionDialog, ExceptionResolveDialog, InquireDialog } from "./PaymentDialogs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 03 예외 처리함 (설계 관리자_결제_화면.pdf 3쪽 ①~⑧, 구현 IM-560 A·IM-574 A).
// 이름·연락처를 보이지 않아 열람 사유·접속 기록이 없다 (구현 IM-496 A). 정렬은 서버(결제 행: 사유의 급한 순서 → 올라온 순, 취소 행: 환급 기한 순).
type Open = { kind: "confirm" | "inquire"; row: Row } | { kind: "cancel"; row: Row; action: CancelAction } | null;

export function PaymentExceptionPage() {
  const { data: me } = useMe();
  const [all, setAll] = useState(false);
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const { data, error, isFetching, refetch, dataUpdatedAt } = useQuery({ queryKey: ["paymentExceptions", all], queryFn: () => fetchExceptions(all) });
  const canWrite = can(me, "PAY_PAYMENT", "WRITE");
  const close = () => setOpen(null);

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>결제·환불</h1>
      </div>
      <PaymentTabs />
      <div className={styles.countRow}>
        <p className={styles.count}>
          결제 행 <b>{num(data?.payments.length ?? 0)}</b> · 취소 행 <b>{num(data?.cancels.length ?? 0)}</b>
          <span>조회 {dataUpdatedAt ? new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false }) : "-"}</span>
        </p>
        <div className={styles.checks}>
          <label className={form.check}>
            <input type="checkbox" checked={all} onChange={(e) => setAll(e.target.checked)} />
            처리 완료 포함
          </label>
          <button type="button" className={styles.reset} onClick={() => void refetch()} disabled={isFetching}>
            {isFetching ? "읽는 중…" : "다시 읽기"}
          </button>
        </div>
      </div>
      {notice && (
        <p className={form.notice} role="status">
          {notice}
        </p>
      )}
      {error && (
        <p className={form.alert} role="alert">
          {errorText(error)}
        </p>
      )}

      {/* ① 결제 행 */}
      <section className={styles.block} aria-labelledby="sec-pay">
        <h2 id="sec-pay">결제 행</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>사유</th>
                <th>결제번호</th>
                <th>결제 상태</th>
                <th className={table.num}>금액 (승인 전 요청)</th>
                <th>결과 불명 · 조회</th>
                <th>올라온 때</th>
                <th>처리</th>
              </tr>
            </thead>
            <tbody>
              {data && data.payments.length === 0 && <Empty cols={7} text="처리할 결제 행이 없습니다." />}
              {data?.payments.map((p) => (
                <tr key={String(p.PAYMENT_ID)}>
                  <td>{label(MANUAL_CHECK_REASON, p.MANUAL_CHECK_REASON_CD)}</td>
                  <td className={table.nowrap}>
                    <Link to={`/payments/${p.PAYMENT_NO}`}>{p.PAYMENT_NO}</Link>
                  </td>
                  <td>
                    {label(PAYMENT_STATUS, p.PAYMENT_STATUS_CD)}
                    {p.PG_PAYMENT_STATUS_RAW_VAL && <div className={styles.muted}>PG {p.PG_PAYMENT_STATUS_RAW_VAL}</div>}
                    {!p.MANUAL_CHECK_RESOLVED_AT && String(p.PG_RESULT_CODE_RAW_VAL ?? "").startsWith("CANCELED_") && <div className={styles.muted}>{p.RESULT_CONFIRM_REASON_CN}</div>}
                  </td>
                  <td className={table.num}>{num(p.PAYMENT_STATUS_CD === "APPROVED" ? p.APPROVED_AMT : p.REQUEST_AMT)}</td>
                  <td className={table.nowrap}>
                    {dateTime(p.UNKNOWN_OCCURRED_AT)} · {num(p.INQUIRY_CNT)}회
                  </td>
                  <td className={table.nowrap}>{dateTime(p.UPDATED_AT)}</td>
                  <td>
                    {p.MANUAL_CHECK_RESOLVED_AT ? (
                      <span className={styles.muted}>
                        완료 {dateTime(p.MANUAL_CHECK_RESOLVED_AT)}
                        {p.RESULT_CONFIRM_REASON_CN ? ` · ${p.RESULT_CONFIRM_REASON_CN}` : ""}
                      </span>
                    ) : (
                      canWrite && (
                        <span className={styles.rowTools}>
                          {/* 결과를 모르면 PG 조회만, 이미 정해졌으면 예외 완료만 (STB-105). PG가 전액 취소, 남은 금액 0원이라고 답한 결제는 둘 다 (PYC-243) */}
                          {(p.PAYMENT_STATUS_CD === "UNKNOWN" || p.PAYMENT_STATUS_CD === "AUTHENTICATED") && (
                            <button type="button" className={styles.toolSmall} onClick={() => setOpen({ kind: "inquire", row: p })}>
                              PG에 다시 조회
                            </button>
                          )}
                          {((p.PAYMENT_STATUS_CD !== "UNKNOWN" && p.PAYMENT_STATUS_CD !== "AUTHENTICATED") || p.PG_RESULT_CODE_RAW_VAL === "CANCELED_NO_BALANCE") && (
                            <button type="button" className={styles.toolSmall} onClick={() => setOpen({ kind: "confirm", row: p })}>
                              예외 완료
                            </button>
                          )}
                        </span>
                      )
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {/* ⑧ 취소 행 */}
      <section className={styles.block} aria-labelledby="sec-cancel">
        <h2 id="sec-cancel">취소 행</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>사유</th>
                <th>취소번호</th>
                <th>취소 사유</th>
                <th>처리 상태</th>
                <th className={table.num}>취소 금액</th>
                <th className={table.num}>결제 잔액</th>
                <th>재시도 · 조회</th>
                <th>환불 기한</th>
                <th>처리</th>
              </tr>
            </thead>
            <tbody>
              {data && data.cancels.length === 0 && <Empty cols={9} text="처리할 취소 행이 없습니다." />}
              {data?.cancels.map((c) => (
                <tr key={String(c.PAYMENT_REFUND_ID)}>
                  <td className={table.nowrap}>{label(CANCEL_MANUAL_CHECK_REASON, c.REFUND_MANUAL_CHECK_REASON_CD)}</td>
                  <td className={table.nowrap}>
                    {c.CANCEL_NO}
                    <div className={styles.muted}>
                      <Link to={`/payments/${c.PAYMENT_NO}`}>{c.PAYMENT_NO}</Link>
                      {c.REFUND_REQUEST_ID && (
                        <>
                          {" · "}
                          <Link to={`/refund-requests/${c.REFUND_REQUEST_ID}`}>환불 요청 #{c.REFUND_REQUEST_ID}</Link>
                        </>
                      )}
                    </div>
                  </td>
                  <td className={table.nowrap}>{label(PAYMENT_CANCEL_REASON, c.REFUND_EXECUTION_REASON_CD)}</td>
                  <td>
                    {label(CANCEL_PROCESS_STATUS, c.PAYMENT_REFUND_PROCESS_STATUS_CD)}
                    {c.PG_RESULT_CODE_RAW_VAL && (
                      <div className={styles.muted}>
                        PG {c.PG_RESULT_CODE_RAW_VAL} {c.PG_RESULT_MESSAGE_CN ?? ""}
                      </div>
                    )}
                  </td>
                  <td className={table.num}>{num(c.REFUND_AMT)}</td>
                  <td className={table.num}>{num(c.REFUNDABLE_AMT)}</td>
                  <td className={table.nowrap}>
                    {num(c.RETRY_CNT)}회 · {num(c.INQUIRY_CNT)}회
                  </td>
                  <td className={table.nowrap}>{date(c.REFUND_DUE_DT)}</td>
                  <td>
                    {c.MANUAL_CHECK_RESOLVED_AT ? (
                      <span className={styles.muted}>완료 {dateTime(c.MANUAL_CHECK_RESOLVED_AT)}</span>
                    ) : (
                      canWrite && (
                        <span className={styles.rowTools}>
                          {c.PAYMENT_REFUND_PROCESS_STATUS_CD === "FAILED" && (
                            <button type="button" className={styles.toolSmall} onClick={() => setOpen({ kind: "cancel", row: c, action: "resend" })}>
                              재전송
                            </button>
                          )}
                          {c.PAYMENT_REFUND_PROCESS_STATUS_CD === "UNKNOWN" && (
                            <button type="button" className={styles.toolSmall} onClick={() => setOpen({ kind: "cancel", row: c, action: "confirm-completed" })}>
                              완료 확정
                            </button>
                          )}
                          <button type="button" className={styles.toolSmall} onClick={() => setOpen({ kind: "cancel", row: c, action: "confirm-failed" })}>
                            실패 확정
                          </button>
                        </span>
                      )
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        <p className={form.small}>결과 불명 취소는 재전송하지 않습니다(이미 처리됐을 수 있음). 완료와 실패는 누를 때 PG에 물어 확인된 쪽으로만 확정됩니다.</p>
      </section>

      {open?.kind === "confirm" && <ExceptionResolveDialog payment={open.row} onClose={close} />}
      {open?.kind === "inquire" && <InquireDialog payment={open.row} onClose={close} onDone={setNotice} />}
      {open?.kind === "cancel" && <CancelActionDialog cancel={open.row} action={open.action} onClose={close} />}
    </>
  );
}
