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
import { fetchShipments, SHIPMENT_KEYS } from "../../lib/shipments";
import { date, daysAgo, num, shortDateTime } from "../../lib/format";
import { DELIVERY_SERVICE_TYPE, label, REQUEST_REASON, SHIPMENT_HOLD_REASON, SHIPMENT_REQUEST_STATUS, WAREHOUSE } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 04 출고 요청 목록 (설계 관리자_배송_화면.pdf 1쪽 ①~⑨, 구현 IM-576~IM-578). 엑셀 다운로드(⑩)는 개인정보 다운로드 작업 때.
// 기본 보기: 적용 기한 빠른 순, 최근 7일 (IM-578 A의 "미출고만" 기본 체크는 사용자 지시로 뺌. 미출고만·기한 조건을 켜면 기간 없이)
const COLUMNS: [string, number | null][] = [
  ["주문번호", 160], ["원인", 110], ["요청 상태", 120], ["요청 일시", 110], ["적용 기한", 120], ["서비스", 90], ["창고", 120], ["받는 사람", 100], ["표시", null],
];
const OPEN = ["WAITING_AVAILABLE_DATE", "WAITING_PICKUP_ARRIVAL", "WAITING_STOCK", "READY", "WAREHOUSE_WORKING", "PARTIALLY_SHIPPED"];

function defaults(p: URLSearchParams) {
  if (p.toString() !== "") return {};
  return { sort: "DUE" };
}

/** 적용 기한 표시: 미출고 요청만 초과·오늘·내일 */
function dueBadge(due: unknown, status: unknown): string | null {
  if (!due || !OPEN.includes(String(status))) return null;
  const d = String(due).slice(0, 10);
  const today = daysAgo(0);
  const tomorrow = new Date(Date.now() + 86_400_000).toLocaleDateString("sv-SE");
  if (d < today) return "기한 초과";
  if (d === today) return "오늘";
  if (d === tomorrow) return "내일";
  return null;
}

export function ShipmentListPage() {
  const reason = useAccessReason();
  const navigate = useNavigate();
  const sf = useSearchForm(SHIPMENT_KEYS, defaults);
  const { draft, query, set, go } = sf;
  const { data: me } = useMe();
  const ready = reasonReady(reason);
  const { data, error, isFetching, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["shipments", query.toString(), reason?.code, reason?.desc],
    queryFn: () => fetchShipments(query, reason!),
    enabled: ready,
    placeholderData: keepPreviousData,
  });
  const cols = useColumnWidths("shipments", COLUMNS.filter(([, w]) => w !== null).map(([, w]) => w as number));
  const select = (k: (typeof SHIPMENT_KEYS)[number], title: string, list: readonly (readonly [string, string])[]) => (
    <label className={form.field}>
      <span>{title}</span>
      <select className={form.control} value={draft[k]} onChange={(e) => set(k, e.target.value)}>
        <option value="">전체</option>
        {list.map(([c, n]) => (
          <option key={c} value={c}>
            {n}
          </option>
        ))}
      </select>
    </label>
  );
  const check = (k: (typeof SHIPMENT_KEYS)[number], text: string) => (
    <label className={form.check}>
      <input type="checkbox" checked={draft[k] === "true"} onChange={(e) => set(k, String(e.target.checked))} />
      {text}
    </label>
  );

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>출고·배송</h1>
        <AccessReasonBar />
      </div>
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="출고 요청 검색">
        <div className={styles.filterRow}>
          <label className={form.field}>
            <span>요청 일시 (미출고·기한 조건이면 비워도 됨)</span>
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
            <span>출고번호</span>
            <input className={form.control} value={draft.shipmentNo} onChange={(e) => set("shipmentNo", e.target.value)} placeholder="20261216-XUFPEV" />
          </label>
          <label className={form.field}>
            <span>송장번호</span>
            <input className={form.control} value={draft.trackingNo} onChange={(e) => set("trackingNo", e.target.value)} />
          </label>
        </div>
        <div className={styles.filterRow}>
          {select("status", "요청 상태", SHIPMENT_REQUEST_STATUS)}
          {select("reason", "원인", REQUEST_REASON)}
          {select("serviceType", "서비스 유형", DELIVERY_SERVICE_TYPE)}
          {select("warehouseId", "창고", WAREHOUSE)}
          <label className={form.field}>
            <span>정렬</span>
            <select className={form.control} value={draft.sort} onChange={(e) => set("sort", e.target.value)}>
              <option value="DUE">적용 기한 빠른 순</option>
              <option value="REQUESTED">요청 최신 순</option>
            </select>
          </label>
        </div>
        <div className={styles.filterRow}>
          <div className={styles.checks}>
            {check("openOnly", "미출고만")}
            {check("overdue", "기한 초과")}
            {check("dueSoon", "기한 임박 (오늘·내일)")}
            {check("holdOnly", "보류 중")}
            {check("shortageOnly", "결품 있음")}
            {check("cancelStalled", "취소 확인 지연 (요청 후 4시간)")}
            {check("dispatchStalled", "출발 대기 정체 (24시간)")}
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
      {(draft.cancelStalled === "true" || draft.dispatchStalled === "true") && (
        <p className={form.small}>정체 조건(관리자 24 IM-811 B)은 기간 칸을 쓰지 않고 지금 출발 대기인 출고 전체에서 찾습니다. 기준 시간은 정책값입니다.</p>
      )}

      {error && (
        <p className={form.alert} role="alert">
          {errorText(error)}
        </p>
      )}
      {!ready && <p className={form.small}>오른쪽 위 열람 사유를 고르면 목록을 불러옵니다.</p>}

      {data && (
        <section aria-label="출고 요청 목록 결과" aria-busy={isFetching}>
          <div className={styles.countRow}>
            <p className={styles.count}>
              목록 <b>{num(data.totalCnt)}</b>건 <span>{data.condition} · 조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span>
            </p>
            {can(me, "DLV_SHIPMENT", "WRITE") && (
              <Link className={styles.toolSmall} to="/shipments/non-order/new">
                비주문 출고 만들기
              </Link>
            )}
            {can(me, "DLV_SHIPMENT", "EXPORT") && <ExcelExportButton path="/api/admin/shipments/export" query={query} totalCnt={data.totalCnt} reason />}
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
                    <th key={name}>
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
                      조건에 맞는 출고 요청이 없습니다.
                    </td>
                  </tr>
                )}
                {data.items.map((r) => {
                  const due = dueBadge(r.SHIP_DUE_DT, r.SHIPMENT_REQUEST_STATUS_CD);
                  return (
                    <tr key={String(r.SHIPMENT_REQUEST_ID)} className={table.clickable} onClick={() => navigate(`/shipments/${r.SHIPMENT_REQUEST_ID}`)}>
                      <td className={table.nowrap}>
                        <Link to={`/shipments/${r.SHIPMENT_REQUEST_ID}`} onClick={(e) => e.stopPropagation()}>
                          {r.ORDER_NO ?? `요청 #${r.SHIPMENT_REQUEST_ID}`}
                        </Link>
                      </td>
                      <td>{label(REQUEST_REASON, r.REQUEST_REASON_CD)}</td>
                      <td>{label(SHIPMENT_REQUEST_STATUS, r.SHIPMENT_REQUEST_STATUS_CD)}</td>
                      <td className={table.nowrap}>{shortDateTime(r.REQUESTED_AT)}</td>
                      <td className={table.nowrap}>
                        {date(r.SHIP_DUE_DT)} {due && <span className={due === "기한 초과" ? table.badgeStrong : table.badge}>{due}</span>}
                      </td>
                      <td>{label(DELIVERY_SERVICE_TYPE, r.DELIVERY_SERVICE_TYPE_CD)}</td>
                      <td>{label(WAREHOUSE, String(r.WAREHOUSE_ID))}</td>
                      <td>{r.RECIPIENT_NM ?? "-"}</td>
                      <td>
                        {Number(r.ACTIVE_HOLD_CNT ?? 0) > 0 && <span className={table.badgeStrong}>{label(SHIPMENT_HOLD_REASON, r.SHIPMENT_HOLD_REASON_CD)}</span>}
                        {Number(r.OUT_OF_STOCK_QTY ?? 0) > 0 && <span className={table.badge}>결품 {num(r.OUT_OF_STOCK_QTY)}</span>}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
          <p className={form.small}>회수(반품·교환)는 2차 회수 요청 화면에서 봅니다. 받는 사람 이름은 가려 보이고, 목록 조회는 개인정보 접속 기록(대량 조회)에 남습니다.</p>
        </section>
      )}
    </>
  );
}
