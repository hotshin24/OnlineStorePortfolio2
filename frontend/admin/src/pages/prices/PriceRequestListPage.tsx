import { Link, useLocation, useNavigate } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Pagination } from "../../components/ui/Pagination";
import { ColumnResizer } from "../../components/ui/ColumnResizer";
import { SelectField } from "../../components/ui/DialogParts";
import { useColumnWidths } from "../../lib/useColumnWidths";
import { useSearchForm } from "../../lib/useSearchForm";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { columnCodes, fetchStyleOptions } from "../../lib/products";
import { fetchPriceRequests, PRICE_KEYS } from "../../lib/prices";
import { fetchPendingLimits } from "../../lib/discountLimits";
import { daysAgo, num, shortDateTime } from "../../lib/format";
import { label } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 09 가격 변경 요청 목록 (설계 관리자_가격_화면.pdf ①, 구현 IM-626 A·IM-627 A): 담당 브랜드 범위 안 요청만 서버가 준다. 최신 요청 먼저.
const COLUMNS: [string, number | null][] = [
  ["요청 번호", 150], ["제목", 220], ["대상 품번", 140], ["요청자", 80], ["요청 일시", 110], ["스타일·행", 90], ["최대 할인율", 104],
  ["특별 할인", 88], ["결재 상태", 110], ["결재", null],
];
const NUMERIC = ["최대 할인율", "특별 할인"];

function defaults(p: URLSearchParams) {
  if (p.toString() !== "") return {};
  return { from: daysAgo(29), to: daysAgo(0) };
}

export function PriceRequestListPage() {
  const navigate = useNavigate();
  const notice = (useLocation().state as { notice?: string } | null)?.notice;
  const { data: me } = useMe();
  const { data: o } = useQuery({ queryKey: ["styleOptions"], queryFn: fetchStyleOptions, staleTime: 60_000 });
  const sf = useSearchForm(PRICE_KEYS, defaults);
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["priceRequests", query.toString()],
    queryFn: () => fetchPriceRequests(query),
    placeholderData: keepPreviousData,
  });
  const limits = useQuery({ queryKey: ["pendingLimits"], queryFn: fetchPendingLimits });
  const cols = useColumnWidths("priceRequests", COLUMNS.filter(([, w]) => w !== null).map(([, w]) => w as number));
  const approvals = columnCodes(o, "PRD_PRICE_CHANGE_REQUEST.PRICE_CHANGE_APPROVAL_STATUS_CD");
  const withdrawals = columnCodes(o, "PRD_PRICE_CHANGE_REQUEST.PRICE_REVOCATION_REASON_CD");
  const approver = can(me, "PRD_PRICE_CHANGE", "APPROVE");

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>가격 변경 요청·결재</h1>
      </div>
      {notice && (
        <p className={form.notice} role="status">
          {notice}
        </p>
      )}
      {(limits.data?.length ?? 0) > 0 && (
        <section className={form.notice} aria-label="할인 한도 승인 대기">
          할인 한도 승인 대기 {limits.data!.length}건:{" "}
          {limits.data!.slice(0, 10).map((l, i) => (
            <span key={l.id}>{i > 0 && ", "}<Link to={`/products/styles/${l.styleId}`}>{l.styleNo}</Link> {l.beforeEffectiveRt}% → {l.afterEffectiveRt}% ({l.requestedByNm})</span>
          ))}
          {limits.data!.length > 10 && " …"}
        </section>
      )}
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="가격 변경 요청 검색">
        <div className={styles.filterRow}>
          <label className={form.field}>
            <span>요청 기간</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />
              <span aria-hidden="true">~</span>
              <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
            </span>
          </label>
          <SelectField label="결재 상태" value={draft.approvalStatusCd} onChange={(v) => set("approvalStatusCd", v)} list={approvals} empty="전체" />
          <label className={form.field}>
            <span>품번</span>
            <input className={form.control} value={draft.styleNo} onChange={(e) => set("styleNo", e.target.value.toUpperCase())} placeholder="MW26FWKN101" />
          </label>
        </div>
        <div className={styles.filterRow}>
          <div className={styles.checks}>
            <label className={form.check}>
              <input type="checkbox" checked={draft.status === "ALL"} onChange={(e) => set("status", e.target.checked ? "ALL" : "")} />
              철회한 요청 포함
            </label>
            {approver && (
              <label className={form.check}>
                <input type="checkbox" checked={draft.waitingForMe === "true"} onChange={(e) => set("waitingForMe", e.target.checked ? "true" : "")} />
                내가 결재할 것만
              </label>
            )}
          </div>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={isFetching}>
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
      {data && (
        <section aria-label="가격 변경 요청 목록 결과" aria-busy={isFetching}>
          <div className={styles.countRow}>
            <p className={styles.count}>
              요청 <b>{num(data.totalCnt)}</b>건 <span>조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span>
            </p>
            <div className={styles.rowTools}>
              {cols.changed && (
                <button type="button" className={form.textLink} onClick={cols.resetAll}>
                  열 너비 처음대로
                </button>
              )}
              {can(me, "PRD_PRICE_CHANGE", "WRITE") && (
                <Link to="/products/price-changes/new" className={styles.toolSmall}>
                  새 요청
                </Link>
              )}
              {can(me, "PRD_PRICE_CHANGE", "WRITE") && (
                <Link to="/products/price-changes/upload" className={styles.toolSmall}>
                  엑셀로 요청 만들기
                </Link>
              )}
            </div>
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
                    <th key={name} className={NUMERIC.includes(name) ? table.num : undefined}>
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
                      조건에 맞는 요청이 없습니다.
                    </td>
                  </tr>
                )}
                {data.items.map((r) => {
                  const over = Number(r.overLimitStyleCnt ?? 0) > 0;
                  const more = Number(r.targetStyleCnt ?? 0) - 1;
                  return (
                    <tr key={String(r.requestNo)} className={table.clickable} onClick={() => navigate(`/products/price-changes/${r.requestNo}`)}>
                      <td>
                        <Link to={`/products/price-changes/${r.requestNo}`} onClick={(e) => e.stopPropagation()}>
                          {r.requestNo}
                        </Link>
                      </td>
                      <td>{r.title}</td>
                      <td>
                        {r.firstStyleNo ?? "-"}
                        {more > 0 && <span className={styles.muted}> 외 {more}</span>}
                      </td>
                      <td>{r.requestedByAdminNm ?? r.requestedByAdminUserId}</td>
                      <td>{shortDateTime(r.requestedAt)}</td>
                      <td>
                        스타일 {num(r.targetStyleCnt)} · 행 {num(r.targetPriceRowCnt)}
                      </td>
                      <td className={table.num}>{r.maxRequestedDiscountRt == null ? "-" : `${num(r.maxRequestedDiscountRt)}%`}</td>
                      <td className={table.num}>{over ? <span className={table.badgeStrong}>{num(r.overLimitStyleCnt)}</span> : "-"}</td>
                      <td>
                        {r.revokedAt ? (
                          <span className={table.badge}>철회 · {label(withdrawals, r.withdrawalReasonCd)}</span>
                        ) : (
                          <span className={r.approvalStatusCd === "PENDING" ? table.badgeStrong : table.badge}>{label(approvals, r.approvalStatusCd)}</span>
                        )}
                      </td>
                      <td>{r.approvalDecidedAt ? `${shortDateTime(r.approvalDecidedAt)} · ${r.approvedByAdminNm ?? ""}` : "-"}</td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
        </section>
      )}
    </>
  );
}
