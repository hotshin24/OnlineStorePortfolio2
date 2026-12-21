import { Link } from "react-router";
import type { Row } from "../../lib/orders";
import { date, dateTime, num } from "../../lib/format";
import { CANCEL_MANUAL_CHECK_REASON, CANCEL_PROCESS_STATUS, label, PAYMENT_CANCEL_REASON, REFUND_METHOD } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";

/** 결제 취소 행 표 (결제 상세 ⑦, 환불 요청 상세 ④⑤가 함께 씀) */
export function CancelTable({ rows, showPayment }: { rows: Row[]; showPayment?: boolean }) {
  return (
    <div className={table.wrap}>
      <table className={table.table}>
        <thead>
          <tr>
            <th>취소번호</th>
            {showPayment && <th>결제번호</th>}
            <th>사유 · 방법</th>
            <th className={table.num}>금액</th>
            <th>처리 상태</th>
            <th>요청 · 완료</th>
            <th>재시도 · 조회</th>
            <th>환불 기한</th>
            <th>예외</th>
          </tr>
        </thead>
        <tbody>
          {rows.length === 0 && <Empty cols={showPayment ? 9 : 8} text="취소 없음" />}
          {rows.map((c) => (
            <tr key={String(c.PAYMENT_REFUND_ID)}>
              <td className={table.nowrap}>{c.CANCEL_NO}</td>
              {showPayment && (
                <td className={table.nowrap}>
                  <Link to={`/payments/${c.PAYMENT_NO}`}>{c.PAYMENT_NO}</Link>
                </td>
              )}
              <td>
                {label(PAYMENT_CANCEL_REASON, c.REFUND_EXECUTION_REASON_CD)} · {label(REFUND_METHOD, c.REFUND_METHOD_CD)}
              </td>
              <td className={table.num}>{num(c.REFUND_AMT)}</td>
              <td>
                {label(CANCEL_PROCESS_STATUS, c.PAYMENT_REFUND_PROCESS_STATUS_CD)}
                {c.PG_RESULT_CODE_RAW_VAL && (
                  <div className={styles.muted}>
                    PG {c.PG_RESULT_CODE_RAW_VAL} {c.PG_RESULT_MESSAGE_CN ?? ""}
                  </div>
                )}
              </td>
              <td className={table.nowrap}>
                {dateTime(c.REQUESTED_AT)} → {dateTime(c.COMPLETED_AT ?? c.FAILED_AT)}
              </td>
              <td className={table.nowrap}>
                {num(c.RETRY_CNT)}회 · {num(c.INQUIRY_CNT)}회
                {c.NEXT_RETRY_AT && <div className={styles.muted}>다음 재시도 {dateTime(c.NEXT_RETRY_AT)}</div>}
              </td>
              <td className={table.nowrap}>
                {date(c.REFUND_DUE_DT)}
                {c.REFUND_FULFILLED_AT && <div className={styles.muted}>이행 {dateTime(c.REFUND_FULFILLED_AT)}</div>}
              </td>
              <td>
                {c.MANUAL_CHECK_REQUIRED_YN === "Y" && (
                  <span className={c.MANUAL_CHECK_RESOLVED_AT ? table.badge : table.badgeStrong}>
                    {label(CANCEL_MANUAL_CHECK_REASON, c.REFUND_MANUAL_CHECK_REASON_CD)}
                    {c.MANUAL_CHECK_RESOLVED_AT ? " · 완료" : ""}
                  </span>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** 빈 표 한 줄 */
export function Empty({ cols, text }: { cols: number; text: string }) {
  return (
    <tr>
      <td colSpan={cols} className={table.empty}>
        {text}
      </td>
    </tr>
  );
}
