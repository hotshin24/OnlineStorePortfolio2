import { can, useMe } from "../../lib/session";
import { ExcelExportButton } from "../../components/ui/ExcelExport";
import { Link, useNavigate } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { AccessReasonBar } from "../../components/ui/AccessReasonBar";
import { Pagination } from "../../components/ui/Pagination";
import { ColumnResizer } from "../../components/ui/ColumnResizer";
import { useColumnWidths } from "../../lib/useColumnWidths";
import { useSearchForm } from "../../lib/useSearchForm";
import { reasonReady, useAccessReason } from "../../lib/accessReason";
import { errorText } from "../../lib/errors";
import { fetchPayments, paymentEnvironmentName, PAYMENT_KEYS } from "../../lib/payments";
import { daysAgo, num, shortDateTime } from "../../lib/format";
import { label, MANUAL_CHECK_REASON, PAYMENT_FAILURE_REASON, PAYMENT_METHOD, PAYMENT_PURPOSE, PAYMENT_STATUS, PAYMENT_DISPLAY_STATUS, PG } from "../../config/codes";
import { PaymentTabs } from "./PaymentTabs";
import table from "../../components/ui/Table.module.css";
import { SelectField } from "../../components/ui/DialogParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 03 결제 목록 (설계 관리자_결제_화면.pdf 1쪽 ①~⑩, 구현 IM-560~IM-562). 엑셀 다운로드(⑨)는 개인정보 다운로드 작업 때.
const COLUMNS: [string, number | null][] = [
  ["결제번호", 180], ["주문번호", 150], ["차수", 60], ["용도", 80], ["수단 / PG / 환경", 180], ["요청", 100], ["승인", 100], ["취소 누계", 100],
  ["표시 상태", 110], ["승인 일시", 110], ["표시", null],
];
const NUM_COLS = [2, 5, 6, 7];

function defaults(p: URLSearchParams) {
  if (["from", "to", "orderNo", "paymentNo"].some((k) => p.has(k))) return {};
  return { from: daysAgo(6), to: daysAgo(0) };
}

export function PaymentListPage() {
  const reason = useAccessReason();
  const navigate = useNavigate();
  const sf = useSearchForm(PAYMENT_KEYS, defaults);
  const { draft, query, set, go } = sf;
  const { data: me } = useMe();
  const ready = reasonReady(reason);
  const { data, error, isFetching, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["payments", query.toString(), reason?.code, reason?.desc],
    queryFn: () => fetchPayments(query, reason!),
    enabled: ready,
    placeholderData: keepPreviousData,
  });
  const cols = useColumnWidths("payments", COLUMNS.filter(([, w]) => w !== null).map(([, w]) => w as number));
  const select = (k: (typeof PAYMENT_KEYS)[number], title: string, list: readonly (readonly [string, string])[]) => (
    <SelectField label={title} value={draft[k]} onChange={(v) => set(k, v)} list={list} empty="전체" />
  );

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>결제·환불</h1>
        <AccessReasonBar />
      </div>
      <PaymentTabs />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="결제 검색">
        <div className={styles.filterRow}>
          <label className={form.field}>
            <span>생성 일시 (최대 92일)</span>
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
            <span>결제번호</span>
            <input className={form.control} value={draft.paymentNo} onChange={(e) => set("paymentNo", e.target.value)} placeholder="20261216-2KHP88001" />
          </label>
          <label className={form.field}>
            <span>회원번호</span>
            <input className={form.control} value={draft.memberNo} onChange={(e) => set("memberNo", e.target.value)} placeholder="M0000000000" />
          </label>
        </div>
        <div className={styles.filterRow}>
          {/* 결제 상태는 표의 상태 열과 같은 값(환불 포함), 승인 결과는 승인 처리만 (관리자 32 IM-949 B) */}
          {select("displayStatus", "결제 상태 (환불 포함)", PAYMENT_DISPLAY_STATUS)}
          {select("status", "승인 결과", PAYMENT_STATUS)}
          {select("method", "수단", PAYMENT_METHOD)}
          {select("purpose", "용도", PAYMENT_PURPOSE)}
          {select("failureReason", "실패·만료 사유", PAYMENT_FAILURE_REASON)}
          <div className={styles.checks}>
            <label className={form.check}>
              <input type="checkbox" checked={draft.manualOpen === "true"} onChange={(e) => set("manualOpen", String(e.target.checked))} />
              예외 미처리만
            </label>
            <label className={form.check}>
              <input type="checkbox" checked={draft.abnormal === "true"} onChange={(e) => set("abnormal", String(e.target.checked))} />
              이상 승인만
            </label>
          </div>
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
        <section aria-label="결제 목록 결과" aria-busy={isFetching}>
          <div className={styles.countRow}>
            <p className={styles.count}>
              목록 <b>{num(data.totalCnt)}</b>건 <span>{data.condition} · 조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span>
            </p>
            {can(me, "PAY_PAYMENT", "EXPORT") && <ExcelExportButton path="/api/admin/payments/export" query={query} totalCnt={data.totalCnt} reason />}
            {cols.changed && (
              <button type="button" className={form.textLink} onClick={cols.resetAll}>
                열 너비 처음대로
              </button>
            )}
          </div>
          <div className={table.wrap}>
            <table className={`${table.table} ${table.fixed}`} style={{ minWidth: cols.minWidth }}>
              <colgroup>
                {COLUMNS.map(([name, w], i) => (
                  <col key={name} style={w === null ? undefined : { width: cols.widths[i] }} />
                ))}
              </colgroup>
              <thead>
                <tr>
                  {COLUMNS.map(([name, w], i) => (
                    <th key={name} className={NUM_COLS.includes(i) ? table.num : undefined}>
                      {name}
                      {w !== null && <ColumnResizer label={name} width={cols.widths[i]} onResize={(px) => cols.resize(i, px)} onReset={() => cols.resetOne(i)} />}
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {data.items.length === 0 && (
                  <tr>
                    <td colSpan={COLUMNS.length} className={table.empty}>
                      조건에 맞는 결제가 없습니다.
                    </td>
                  </tr>
                )}
                {data.items.map((p) => (
                  <tr key={String(p.PAYMENT_ID)} className={table.clickable} onClick={() => navigate(`/payments/${p.PAYMENT_NO}`)}>
                    <td className={table.nowrap}>
                      <Link to={`/payments/${p.PAYMENT_NO}`} onClick={(e) => e.stopPropagation()}>
                        {p.PAYMENT_NO}
                      </Link>
                    </td>
                    <td className={table.nowrap}>{p.ORDER_NO}</td>
                    <td className={table.num}>{p.PAYMENT_SN}</td>
                    <td>{label(PAYMENT_PURPOSE, p.PAYMENT_PURPOSE_CD)}</td>
                    <td>
                      {label(PAYMENT_METHOD, p.PAYMENT_METHOD_CD)} / {label(PG, p.PG_CD)}
                      <div className={styles.muted}>{paymentEnvironmentName(p.PG_ENVIRONMENT_CD)}</div>
                    </td>
                    <td className={table.num}>{num(p.REQUEST_AMT)}</td>
                    <td className={table.num}>{p.PAYMENT_STATUS_CD === "APPROVED" ? num(p.APPROVED_AMT) : "-"}</td>
                    <td className={table.num}>{Number(p.PG_CANCELED_AMT ?? 0) > 0 ? num(p.PG_CANCELED_AMT) : "-"}</td>
                    <td>
                      {label(PAYMENT_DISPLAY_STATUS, p.PAYMENT_DISPLAY_STATUS_CD)}
                      {p.PAYMENT_FAILURE_REASON_CD && <div className={styles.muted}>{label(PAYMENT_FAILURE_REASON, p.PAYMENT_FAILURE_REASON_CD)}</div>}
                    </td>
                    <td className={table.nowrap}>{shortDateTime(p.APPROVED_AT)}</td>
                    <td>
                      {p.MANUAL_CHECK_REQUIRED_YN === "Y" &&
                        (p.MANUAL_CHECK_RESOLVED_AT ? (
                          <span className={table.badge}>예외 처리 완료</span>
                        ) : (
                          <span className={table.badgeStrong} title={label(MANUAL_CHECK_REASON, p.MANUAL_CHECK_REASON_CD)}>
                            예외 미처리
                          </span>
                        ))}
                      {p.ABNORMAL_APPROVAL_YN === "Y" && <span className={table.badgeStrong}>이상 승인</span>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
          <p className={form.small}>같은 주문의 실패·재시도·추가 결제가 모두 행으로 보입니다. 목록 조회는 개인정보 접속 기록(대량 조회)에 남습니다.</p>
        </section>
      )}
    </>
  );
}
