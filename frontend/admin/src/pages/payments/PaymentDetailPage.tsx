import { useState, type ReactNode } from "react";
import { Link, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { can, useMe } from "../../lib/session";
import { isApiError } from "../../lib/api";
import { errorText } from "../../lib/errors";
import { fetchPayment, fetchPayments, type PaymentUnmasked } from "../../lib/payments";
import { date, dateTime, num, won } from "../../lib/format";
import {
  CARD_COMPANY, CARD_TYPE, EASY_PAY_PROVIDER, label, MANUAL_CHECK_REASON, 
  PAYMENT_CANCEL_STATUS, PAYMENT_DISPLAY_STATUS, PAYMENT_FAILURE_REASON, PAYMENT_METHOD, PAYMENT_PURPOSE, PAYMENT_REFUND_REASON, PAYMENT_STATUS,
  PAYMENT_WINDOW_TYPE, PG, REFUND_REQUEST_STATUS, RESULT_CONFIRM_ROUTE, SALES_CHANNEL, SETTLEMENT_METHOD,
} from "../../config/codes";
import { PaymentTabs } from "./PaymentTabs";
import { CancelTable, Empty } from "./CancelTable";
import { InquireDialog, PaymentUnmaskDialog } from "./PaymentDialogs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 03 결제 상세 (설계 관리자_결제_화면.pdf 2쪽 ①~⑭ 중 1차, 구현 IM-560~IM-565, IM-574). 부가 정보(⑨)·PG 호출 로그(⑩)는 2차.
// 같은 주문의 결제 시도(⑥)는 목록 API를 주문번호로 한 번 더 부름 (IM-563 A, 접속 기록 대량 조회 1행 더).
// 상태를 바꾸는 처리(수동 확정 등)는 예외 처리함에서만 (PYC-48 A). 여기서는 PG 재조회·가림 해제만.

export function PaymentDetailPage() {
  const { paymentNo = "" } = useParams();
  const reason = useAccessReason();
  const { data: me } = useMe();
  const ready = reasonReady(reason);
  const [open, setOpen] = useState<"inquire" | "unmask" | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [unmasked, setUnmasked] = useState<PaymentUnmasked | null>(null);
  const { data, error, isPending } = useQuery({ queryKey: ["payment", paymentNo], queryFn: () => fetchPayment(paymentNo, reason!), enabled: ready });
  const orderNo = data ? String(data.payment.ORDER_NO) : "";
  const attempts = useQuery({
    queryKey: ["payments", "order", orderNo],
    queryFn: () => fetchPayments(new URLSearchParams({ orderNo, size: "50" }), reason!),
    enabled: ready && orderNo !== "",
  });

  const back = (
    <Link to="/payments" className={styles.back}>
      ← 결제 목록
    </Link>
  );
  const head = (title: ReactNode, sub?: ReactNode) => (
    <div className={`${styles.head} ${styles.pageHead}`}>
      <div>
        <h1 className={styles.title}>{title}</h1>
        {sub && <p className={styles.sub}>{sub}</p>}
      </div>
      <AccessReasonBar />
    </div>
  );
  if (!ready || error || isPending || !data)
    return (
      <>
        {back}
        {head(`결제 ${paymentNo}`)}
        <PaymentTabs />
        {!ready && <p className={form.small}>오른쪽 위 열람 사유를 고르면 결제 상세를 불러옵니다.</p>}
        {error && (
          <p className={form.alert} role="alert">
            {isApiError(error) && error.code === "PAYMENT_NOT_FOUND" ? "결제를 찾을 수 없습니다." : errorText(error)}
          </p>
        )}
        {ready && !error && <p className={form.small}>불러오는 중…</p>}
      </>
    );

  const p = data.payment;
  const pr = data.processing ?? {};
  const md = data.methodDetail ?? {};
  const canWrite = can(me, "PAY_PAYMENT", "WRITE");
  const canUnmask = can(me, "PAY_PAYMENT", "PII_UNMASK");
  const canOrder = can(me, "ORD_ORDER");
  const manualOpen = pr.MANUAL_CHECK_REQUIRED_YN === "Y" && !pr.MANUAL_CHECK_RESOLVED_AT;

  return (
    <>
      {back}
      {head(
        <>
          결제 {String(p.PAYMENT_NO)} <span className={table.badgeStrong}>{label(PAYMENT_DISPLAY_STATUS, p.PAYMENT_DISPLAY_STATUS_CD)}</span>
          {p.ABNORMAL_APPROVAL_YN === "Y" && <span className={table.badgeStrong}>이상 승인</span>}
          {manualOpen && <span className={table.badgeStrong}>예외 미처리</span>}
        </>,
        <>
          주문 {canOrder ? <Link to={`/orders/${orderNo}`}>{orderNo}</Link> : orderNo} · {num(p.PAYMENT_SN)}차 시도 · {label(PAYMENT_PURPOSE, p.PAYMENT_PURPOSE_CD)} ·{" "}
          {label(SALES_CHANNEL, p.SALES_CHANNEL_CD)}
        </>,
      )}
      <PaymentTabs />
      {notice && (
        <p className={form.notice} role="status">
          {notice}
        </p>
      )}
      {canUnmask && (
        <div className={styles.tools}>
          <button type="button" className={styles.tool} onClick={() => setOpen("unmask")}>
            가림 해제
          </button>
        </div>
      )}

      <div className={`${styles.grid} ${styles.gapTop}`}>
        {/* ③④ 상태·결과·이상 승인 */}
        <section className={styles.card} aria-labelledby="sec-status">
          <h2 id="sec-status">상태·결과</h2>
          <dl className={table.dl}>
            <dt>결제 상태</dt>
            <dd>{label(PAYMENT_STATUS, p.PAYMENT_STATUS_CD)}</dd>
            <dt>PG 원래 상태</dt>
            <dd>{pr.PG_PAYMENT_STATUS_VAL ?? "-"}</dd>
            <dt>취소 상태</dt>
            <dd>{label(PAYMENT_CANCEL_STATUS, p.PAYMENT_CANCEL_STATUS_CD)}</dd>
            <dt>확정 경로</dt>
            <dd>
              {p.RESULT_CONFIRM_ROUTE_CD ? `${label(RESULT_CONFIRM_ROUTE, p.RESULT_CONFIRM_ROUTE_CD)} · ${dateTime(p.RESULT_CONFIRMED_AT)}` : "아직 확정되지 않음"}
              {pr.RESULT_CONFIRM_REASON_CN && <div className={styles.muted}>사유: {pr.RESULT_CONFIRM_REASON_CN}</div>}
            </dd>
            <dt>실패·만료 사유</dt>
            <dd>
              {p.PAYMENT_FAILURE_REASON_CD ? label(PAYMENT_FAILURE_REASON, p.PAYMENT_FAILURE_REASON_CD) : "-"}
              {pr.PG_RESULT_CD && (
                <div className={styles.muted}>
                  PG {pr.PG_RESULT_CD} {pr.PG_RESULT_MESSAGE_CN ?? ""}
                </div>
              )}
            </dd>
            <dt>이상 승인</dt>
            <dd>{p.ABNORMAL_APPROVAL_YN === "Y" ? "예 (자동 취소 환불 요청)" : "아니요"}</dd>
          </dl>
        </section>

        {/* ⑤ 단계별 일시 */}
        <section className={styles.card} aria-labelledby="sec-time">
          <h2 id="sec-time">단계별 일시</h2>
          <dl className={table.dl}>
            <dt>생성</dt>
            <dd>{dateTime(p.CREATED_AT)}</dd>
            <dt>인증 완료</dt>
            <dd>{dateTime(pr.AUTHENTICATED_AT)}</dd>
            <dt>승인 요청</dt>
            <dd>{dateTime(p.APPROVAL_REQUESTED_AT)}</dd>
            <dt>승인</dt>
            <dd>{dateTime(p.APPROVED_AT)}</dd>
            <dt>실패 / 만료</dt>
            <dd>
              {dateTime(p.FAILED_AT)} / {dateTime(p.EXPIRED_AT)}
            </dd>
            <dt>결과 불명</dt>
            <dd>
              {dateTime(p.UNKNOWN_OCCURRED_AT)} · 조회 {num(p.INQUIRY_CNT)}회{p.NEXT_INQUIRY_AT ? ` · 다음 조회 ${dateTime(p.NEXT_INQUIRY_AT)}` : ""}
            </dd>
          </dl>
        </section>

        {/* ⑪ 금액 */}
        <section className={styles.card} aria-labelledby="sec-amt">
          <h2 id="sec-amt">금액</h2>
          <dl className={table.dl}>
            <dt>요청 금액</dt>
            <dd>{won(p.REQUEST_AMT)}</dd>
            <dt>승인 금액</dt>
            <dd>{p.PAYMENT_STATUS_CD === "APPROVED" ? won(p.APPROVED_AMT) : "-"}</dd>
            <dt>PG 취소 누계</dt>
            <dd>{won(p.CANCELED_AMT)}</dd>
            <dt>취소 처리 중</dt>
            <dd>{won(p.CANCEL_PENDING_AMT)}</dd>
            <dt>취소 가능 잔액</dt>
            <dd>
              <b>{won(p.CANCELABLE_AMT)}</b> (PG가 알려 준 잔액 {p.PG_BALANCE_AMT == null ? "-" : won(p.PG_BALANCE_AMT)})
            </dd>
            <dt>과세 / 부가세 / 면세</dt>
            <dd>
              {num(p.TAXABLE_SUPPLY_AMT)} / {num(p.VAT_AMT)} / {num(p.TAX_FREE_AMT)}
            </dd>
          </dl>
        </section>

        {/* ⑫⑬ 결제 수단·PG */}
        <section className={styles.card} aria-labelledby="sec-method">
          <h2 id="sec-method">결제 수단·PG</h2>
          <dl className={table.dl}>
            <dt>수단</dt>
            <dd>
              {label(PAYMENT_METHOD, p.PAYMENT_METHOD_CD)}
              {pr.EASY_PAY_PROVIDER_CD ? ` · ${label(EASY_PAY_PROVIDER, pr.EASY_PAY_PROVIDER_CD)}` : ""} · {label(PAYMENT_WINDOW_TYPE, pr.PAYMENT_WINDOW_TYPE_CD)}
            </dd>
            {md.CARD_COMPANY_CD && (
              <>
                <dt>카드</dt>
                <dd>
                  {label(CARD_COMPANY, md.CARD_COMPANY_CD)} (매입 {label(CARD_COMPANY, md.CARD_ACQUIRER_CD)}) · {md.MASKED_CARD_NUMBER_VAL} · {label(CARD_TYPE, md.CARD_TYPE_CD)} ·{" "}
                  {Number(md.INSTALLMENT_MONTHS_CNT ?? 0) > 0 ? `${md.INSTALLMENT_MONTHS_CNT}개월` : "일시불"}
                  <div className={styles.muted}>승인번호 {md.CARD_APPROVAL_NO ?? "-"}</div>
                </dd>
              </>
            )}
            {md.MASKED_MOBILE_PHONE_NUMBER_VAL && (
              <>
                <dt>휴대폰 결제</dt>
                <dd>{md.MASKED_MOBILE_PHONE_NUMBER_VAL}</dd>
              </>
            )}
            <dt>PG·가맹점</dt>
            <dd>
              {label(PG, p.PG_CD)} · MID {pr.PG_MID_VAL ?? "-"} · {label(SETTLEMENT_METHOD, pr.SETTLEMENT_METHOD_CD)}
            </dd>
            <dt>PG 거래번호</dt>
            <dd className={styles.muted}>
              {p.PG_TRANSACTION_NO ?? "-"}
              {pr.PG_APPROVAL_TRANSACTION_NO && <div>승인 거래 {pr.PG_APPROVAL_TRANSACTION_NO}</div>}
            </dd>
            {pr.PG_RECEIPT_URL && (
              <>
                <dt>매출전표</dt>
                <dd>
                  <a href={String(pr.PG_RECEIPT_URL)} target="_blank" rel="noreferrer">
                    PG 영수증 열기
                  </a>
                </dd>
              </>
            )}
          </dl>
          {unmasked && (
            <div className={form.notice}>
              <strong>가림 해제</strong>
              {"depositorNm" in unmasked && <div>입금자명: {unmasked.depositorNm ?? "없음"}</div>}
              {"mobilePhoneNumber" in unmasked && <div>휴대폰 결제 번호: {unmasked.mobilePhoneNumber ?? "없음"}</div>}
              {unmasked.refundAccounts && (
                <div>
                  환불 계좌:{" "}
                  {unmasked.refundAccounts.length === 0
                    ? "없음 (1차 환불은 PG 취소)"
                    : unmasked.refundAccounts.map((a) => `${a.cancelNo} ${a.refundBankCd ?? ""} ${a.refundAccountNumber ?? ""} ${a.refundAccountHolderNm ?? ""}`).join(", ")}
                </div>
              )}
            </div>
          )}
        </section>

        {/* ⑭ 예외 수동 처리 */}
        <section className={styles.card} aria-labelledby="sec-manual">
          <h2 id="sec-manual">예외 수동 처리</h2>
          {pr.MANUAL_CHECK_REQUIRED_YN === "Y" ? (
            <dl className={table.dl}>
              <dt>사유</dt>
              <dd>{label(MANUAL_CHECK_REASON, pr.MANUAL_CHECK_REASON_CD)}</dd>
              <dt>처리</dt>
              <dd>{pr.MANUAL_CHECK_RESOLVED_AT ? `완료 ${dateTime(pr.MANUAL_CHECK_RESOLVED_AT)} · 관리자 ${pr.MANUAL_CHECK_RESOLVER_ADMIN_USER_ID ?? "-"}` : "미처리"}</dd>
            </dl>
          ) : (
            <p className={styles.lead}>해당 없음 (이 결제는 처리 대상이 된 적 없음)</p>
          )}
          {manualOpen && (
            <div className={styles.tools}>
              {canWrite && (
                <button type="button" className={styles.tool} onClick={() => setOpen("inquire")}>
                  PG에 다시 조회
                </button>
              )}
              <Link to="/payment-exceptions" className={styles.tool}>
                예외 처리함에서 처리
              </Link>
            </div>
          )}
        </section>
      </div>

      {/* ⑥ 같은 주문의 결제 시도 */}
      <section className={styles.block} aria-labelledby="sec-attempts">
        <h2 id="sec-attempts">같은 주문의 결제 시도</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th className={table.num}>차수</th>
                <th>결제번호</th>
                <th>수단</th>
                <th>표시 상태</th>
                <th>사유</th>
                <th className={table.num}>요청</th>
                <th>일시</th>
              </tr>
            </thead>
            <tbody>
              {attempts.isPending && <Empty cols={7} text="불러오는 중…" />}
              {attempts.error && <Empty cols={7} text={errorText(attempts.error)} />}
              {attempts.data?.items.map((a) => (
                <tr key={String(a.PAYMENT_ID)}>
                  <td className={table.num}>{a.PAYMENT_SN}</td>
                  <td className={table.nowrap}>{a.PAYMENT_NO === p.PAYMENT_NO ? <b>{a.PAYMENT_NO} (이 결제)</b> : <Link to={`/payments/${a.PAYMENT_NO}`}>{a.PAYMENT_NO}</Link>}</td>
                  <td>{label(PAYMENT_METHOD, a.PAYMENT_METHOD_CD)}</td>
                  <td>{label(PAYMENT_DISPLAY_STATUS, a.PAYMENT_DISPLAY_STATUS_CD)}</td>
                  <td>{a.PAYMENT_FAILURE_REASON_CD ? label(PAYMENT_FAILURE_REASON, a.PAYMENT_FAILURE_REASON_CD) : "-"}</td>
                  <td className={table.num}>{num(a.REQUEST_AMT)}</td>
                  <td className={table.nowrap}>{dateTime(a.APPROVED_AT ?? a.FAILED_AT ?? a.EXPIRED_AT ?? a.CREATED_AT)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {/* ⑦ 취소 내역 */}
      <section className={styles.block} aria-labelledby="sec-cancels">
        <h2 id="sec-cancels">취소 내역</h2>
        <CancelTable rows={data.cancels} />
      </section>

      {/* ⑧ 환불 요청 */}
      <section className={styles.block} aria-labelledby="sec-refunds">
        <h2 id="sec-refunds">같은 주문의 환불 요청</h2>
        <div className={table.wrap}>
          <table className={table.table}>
            <thead>
              <tr>
                <th>환불 요청</th>
                <th>사유</th>
                <th>상태</th>
                <th className={table.num}>총액</th>
                <th>기산일 · 기한</th>
                <th>요청 · 완료</th>
              </tr>
            </thead>
            <tbody>
              {data.refundRequests.length === 0 && <Empty cols={6} text="환불 요청 없음" />}
              {data.refundRequests.map((r) => (
                <tr key={String(r.REFUND_REQUEST_ID)}>
                  <td className={table.nowrap}>
                    <Link to={`/refund-requests/${r.REFUND_REQUEST_ID}`}>#{r.REFUND_REQUEST_ID}</Link>
                  </td>
                  <td>{label(PAYMENT_REFUND_REASON, r.PAYMENT_REFUND_REASON_CD)}</td>
                  <td>{label(REFUND_REQUEST_STATUS, r.REFUND_REQUEST_STATUS_CD)}</td>
                  <td className={table.num}>{num(r.REFUND_TOTAL_AMT)}</td>
                  <td className={table.nowrap}>
                    {date(r.REFUND_BASE_DT)} · {date(r.REFUND_DUE_DT)}
                  </td>
                  <td className={table.nowrap}>
                    {dateTime(r.REQUESTED_AT)} → {dateTime(r.COMPLETED_AT)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {open === "inquire" && <InquireDialog payment={{ ...p, ...pr }} onClose={() => setOpen(null)} onDone={setNotice} />}
      {open === "unmask" && <PaymentUnmaskDialog paymentNo={paymentNo} onClose={() => setOpen(null)} onDone={setUnmasked} />}
    </>
  );
}
