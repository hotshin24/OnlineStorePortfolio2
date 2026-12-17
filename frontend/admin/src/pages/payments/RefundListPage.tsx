import { can, useMe } from "../../lib/session";
import { ExcelExportButton } from "../../components/ui/ExcelExport";
import { Link, useNavigate } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { Pagination } from "../../components/ui/Pagination";
import { useSearchForm } from "../../lib/useSearchForm";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { errorText } from "../../lib/errors";
import { fetchRefunds, REFUND_KEYS } from "../../lib/payments";
import { date, daysAgo, num, shortDateTime } from "../../lib/format";
import { label, PAYMENT_REFUND_REASON, REFUND_HOLD_REASON, REFUND_REQUEST_STATUS } from "../../config/codes";
import { PaymentTabs } from "./PaymentTabs";
import { Empty } from "./CancelTable";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 03 환불 요청 목록 (설계 관리자_결제_화면.pdf 4쪽 환불 요청, 구현 IM-560 A·IM-561 A). 기한 조건은 끝나지 않은 요청만.
function defaults(p: URLSearchParams) {
  if (["from", "to", "orderNo", "dueBy", "holdReasonCd"].some((k) => p.has(k))) return {};
  return { from: daysAgo(29), to: daysAgo(0) };
}

export function RefundListPage() {
  const reason = useAccessReason();
  const navigate = useNavigate();
  const sf = useSearchForm(REFUND_KEYS, defaults);
  const { draft, query, set, go } = sf;
  const { data: me } = useMe();
  const ready = reasonReady(reason);
  const { data, error, isFetching, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["refunds", query.toString(), reason?.code, reason?.desc],
    queryFn: () => fetchRefunds(query, reason!),
    enabled: ready,
    placeholderData: keepPreviousData,
  });

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>결제·환불</h1>
        <AccessReasonBar />
      </div>
      <PaymentTabs />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="환불 요청 검색">
        <div className={styles.filterRow}>
          <label className={form.field}>
            <span>요청 일시 (최대 92일)</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />
              ~
              <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
            </span>
          </label>
          <label className={form.field}>
            <span>주문번호</span>
            <input className={form.control} value={draft.orderNo} onChange={(e) => set("orderNo", e.target.value)} placeholder="20261216-2KHP88" />
          </label>
          <label className={form.field}>
            <span>상태</span>
            <select className={form.control} value={draft.status} onChange={(e) => set("status", e.target.value)}>
              <option value="">전체</option>
              {REFUND_REQUEST_STATUS.map(([c, n]) => (
                <option key={c} value={c}>
                  {n}
                </option>
              ))}
            </select>
          </label>
          <label className={form.field}>
            <span>보류 사유</span>
            <select className={form.control} value={draft.holdReasonCd} onChange={(e) => set("holdReasonCd", e.target.value)}>
              <option value="">전체</option>
              {REFUND_HOLD_REASON.map(([c, n]) => (
                <option key={c} value={c}>
                  {n}
                </option>
              ))}
            </select>
          </label>
          <label className={form.field}>
            <span>환불 기한 (이날까지, 미완료만)</span>
            <input type="date" className={form.control} value={draft.dueBy} onChange={(e) => set("dueBy", e.target.value)} />
          </label>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={!ready || isFetching}>
              {isFetching ? "검색 중…" : "검색"}
            </button>
            <button type="button" className={styles.reset} onClick={sf.reset}>
              초기화
            </button>
          </div>
        </div>
      </form>

      {error && (
        <p className={form.alert} role="alert">
          {errorText(error)}
        </p>
      )}
      {!ready && <p className={form.small}>오른쪽 위 열람 사유를 고르면 목록을 불러옵니다.</p>}

      {data && (
        <section aria-label="환불 요청 목록 결과" aria-busy={isFetching}>
          <div className={styles.countRow}>
            <p className={styles.count}>
              목록 <b>{num(data.totalCnt)}</b>건 <span>{data.condition} · 조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span>
            </p>
            {can(me, "PAY_PAYMENT", "EXPORT") && <ExcelExportButton path="/api/admin/refund-requests/export" query={query} totalCnt={data.totalCnt} reason />}
          </div>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>환불 요청</th>
                  <th>주문번호</th>
                  <th>사유</th>
                  <th className={table.num}>총액</th>
                  <th className={table.num}>PG / 적립금 / 예치금</th>
                  <th>상태</th>
                  <th>기산일 · 기한</th>
                  <th>요청 · 완료</th>
                </tr>
              </thead>
              <tbody>
                {data.items.length === 0 && <Empty cols={8} text="조건에 맞는 환불 요청이 없습니다." />}
                {data.items.map((r) => (
                  <tr key={String(r.REFUND_REQUEST_ID)} className={table.clickable} onClick={() => navigate(`/refund-requests/${r.REFUND_REQUEST_ID}`)}>
                    <td className={table.nowrap}>
                      <Link to={`/refund-requests/${r.REFUND_REQUEST_ID}`} onClick={(e) => e.stopPropagation()}>
                        #{r.REFUND_REQUEST_ID}
                      </Link>
                    </td>
                    <td className={table.nowrap}>{r.ORDER_NO}</td>
                    <td>{label(PAYMENT_REFUND_REASON, r.PAYMENT_REFUND_REASON_CD)}</td>
                    <td className={table.num}>{num(r.REFUND_TOTAL_AMT)}</td>
                    <td className={table.num}>
                      {num(r.PG_REFUND_AMT)} / {num(r.POINT_RESTORE_AMT)} / {num(r.DEPOSIT_RESTORE_AMT)}
                    </td>
                    <td>
                      {label(REFUND_REQUEST_STATUS, r.REFUND_REQUEST_STATUS_CD)}
                      {r.REFUND_HOLD_REASON_CD && <div className={styles.muted}>{label(REFUND_HOLD_REASON, r.REFUND_HOLD_REASON_CD)}</div>}
                    </td>
                    <td className={table.nowrap}>
                      {date(r.REFUND_BASE_DT)} · {date(r.REFUND_DUE_DT)}
                    </td>
                    <td className={table.nowrap}>
                      {shortDateTime(r.REQUESTED_AT)} → {shortDateTime(r.COMPLETED_AT)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
          <p className={form.small}>환불 금액은 요청을 만든 쪽(고객 취소·반품, 결품, 이상 승인)이 정하고 여기서는 고치지 않습니다. 목록 조회는 개인정보 접속 기록에 남습니다.</p>
        </section>
      )}
    </>
  );
}
