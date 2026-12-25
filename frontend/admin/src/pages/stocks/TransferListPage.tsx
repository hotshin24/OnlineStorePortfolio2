import { useState } from "react";
import { Link, useNavigate } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { Pagination } from "../../components/ui/Pagination";
import { ColumnResizer } from "../../components/ui/ColumnResizer";
import { SelectField } from "../../components/ui/DialogParts";
import { useColumnWidths } from "../../lib/useColumnWidths";
import { useSearchForm } from "../../lib/useSearchForm";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { fetchTransfers, TRANSFER_KEYS } from "../../lib/stockMoves";
import { date, dateTime, num } from "../../lib/format";
import { INBOUND_PLAN_STATUS, label, WAREHOUSE } from "../../config/codes";
import { StockTabs } from "./StockTabs";
import { RegisterDialog } from "./TransferDialogs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 06 창고 이동 목록 (설계 관리자_재고_입고_화면.pdf 3쪽, 구현 IM-587 A·IM-589 A). 출발·도착 중 하나라도 담당 창고인 이동만 서버가 준다.
const COLUMNS: [string, number | null][] = [
  ["이동", 70], ["상품 (컬러 / 사이즈)", 220], ["경로", 110], ["도착 예정일", 100], ["도착 확인 기한", 130], ["예정", 64], ["출발", 64], ["도착", 64], ["이동 중", 72],
  ["기다리는 확보", 120], ["상태", null],
];
const NUMERIC = ["예정", "출발", "도착", "이동 중", "기다리는 확보"];

const short = (w: unknown) => String(w ?? "").split(" ")[0];

export function TransferListPage() {
  const navigate = useNavigate();
  const { data: me } = useMe();
  const [register, setRegister] = useState(false);
  const sf = useSearchForm(TRANSFER_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["stockTransfers", query.toString()],
    queryFn: () => fetchTransfers(query),
    placeholderData: keepPreviousData,
  });
  const cols = useColumnWidths("stockTransfers", COLUMNS.filter(([, w]) => w !== null).map(([, w]) => w as number));

  return (
    <>
      <h1 className={styles.title}>재고</h1>
      <StockTabs />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="창고 이동 검색">
        <div className={styles.filterRow}>
          <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={INBOUND_PLAN_STATUS} empty="전체" />
          <SelectField label="출발 창고" value={draft.fromWarehouseId} onChange={(v) => set("fromWarehouseId", v)} list={WAREHOUSE} empty="전체" />
          <SelectField label="도착 창고" value={draft.toWarehouseId} onChange={(v) => set("toWarehouseId", v)} list={WAREHOUSE} empty="전체" />
          <label className={form.field}>
            <span>도착 예정일</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.plannedFrom} onChange={(e) => set("plannedFrom", e.target.value)} aria-label="도착 예정일 시작" />
              ~
              <input type="date" className={form.control} value={draft.plannedTo} onChange={(e) => set("plannedTo", e.target.value)} aria-label="도착 예정일 끝" />
            </span>
          </label>
          <label className={form.field}>
            <span>품번</span>
            <input className={form.control} value={draft.styleNo} onChange={(e) => set("styleNo", e.target.value)} />
          </label>
          <label className={form.field}>
            <span>SKU 번호</span>
            <input className={form.control} value={draft.skuNo} onChange={(e) => set("skuNo", e.target.value)} />
          </label>
        </div>
        <div className={styles.filterRow}>
          <div className={`${styles.checks} ${styles.checksWrap}`}>
            <label className={form.check}>
              <input type="checkbox" checked={draft.overdue === "true"} onChange={(e) => set("overdue", String(e.target.checked))} />
              도착 기한 지남
            </label>
            <label className={form.check}>
              <input type="checkbox" checked={draft.decisionPending === "true"} onChange={(e) => set("decisionPending", String(e.target.checked))} />
              주문 확인을 기다림
            </label>
            <label className={form.check}>
              <input type="checkbox" checked={draft.lossPending === "true"} onChange={(e) => set("lossPending", String(e.target.checked))} />
              분실 정리 대기
            </label>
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
        <section aria-label="창고 이동 목록 결과" aria-busy={isFetching}>
          <div className={styles.countRow}>
            <p className={styles.count}>
              이동 <b>{num(data.totalCnt)}</b>건 <span>조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span>
            </p>
            <div className={styles.rowTools}>
              {cols.changed && (
                <button type="button" className={form.textLink} onClick={cols.resetAll}>
                  열 너비 처음대로
                </button>
              )}
              {can(me, "INV_STOCK", "WRITE") && (
                <button type="button" className={styles.toolSmall} onClick={() => setRegister(true)}>
                  이동 등록
                </button>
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
                      {me?.warehouseScopes.length === 0 ? "담당 창고가 없어 볼 수 있는 이동이 없습니다. 계정·권한 관리자에게 담당 창고를 요청하세요." : "조건에 맞는 이동이 없습니다."}
                    </td>
                  </tr>
                )}
                {data.items.map((t) => (
                  <tr key={String(t.INBOUND_PLAN_ID)} className={table.clickable} onClick={() => navigate(`/stock-transfers/${t.INBOUND_PLAN_ID}`)}>
                    <td>
                      <Link to={`/stock-transfers/${t.INBOUND_PLAN_ID}`} onClick={(e) => e.stopPropagation()}>
                        #{t.INBOUND_PLAN_ID}
                      </Link>
                    </td>
                    <td>
                      {t.STYLE_NM}
                      <div className={`${styles.muted} ${table.nowrap}`}>
                        {t.COLOR_DISPLAY_NM} / {t.SIZE_CD} · {t.SKU_NO}
                      </div>
                    </td>
                    <td>
                      {short(t.FROM_WAREHOUSE_NM)} → {short(t.TO_WAREHOUSE_NM)}
                    </td>
                    <td>{date(t.PLANNED_DT)}</td>
                    <td>{dateTime(t.TRANSFER_ARRIVAL_DUE_AT)}</td>
                    <td className={table.num}>{num(t.PLANNED_QTY)}</td>
                    <td className={table.num}>{num(t.TRANSFER_SHIPPED_QTY)}</td>
                    <td className={table.num}>{num(t.RECEIVED_QTY)}</td>
                    <td className={table.num}>
                      <b>{num(t.IN_TRANSIT_QTY)}</b>
                    </td>
                    <td className={table.num}>{num(t.COMMITTED_QTY)}</td>
                    <td>
                      <span className={table.badge}>{transferStatus(t)}</span>
                      {t.OVERDUE_YN === "Y" && <span className={table.badgeStrong}>기한 지남</span>}
                      {t.INBOUND_PLAN_STATUS_CD === "PARTIALLY_RECEIVED" && Number(t.INSPECTION_PENDING_QTY ?? 0) + Number(t.SHORTAGE_QTY ?? 0) > 0 && <span className={table.badgeStrong}>주문 확인 대기</span>}
                      {t.LOSS_PENDING_YN === "Y" && <span className={table.badgeStrong}>분실 정리 대기</span>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
        </section>
      )}
      {register && <RegisterDialog onClose={() => setRegister(false)} onDone={(id) => navigate(`/stock-transfers/${id}`)} />}
    </>
  );
}

/** 상태 이름: 예정(PLANNED)은 출발 전과 이동 중을 나눠 보인다 */
function transferStatus(t: { INBOUND_PLAN_STATUS_CD?: unknown; TRANSFER_SHIPPED_QTY?: unknown }): string {
  if (t.INBOUND_PLAN_STATUS_CD !== "PLANNED") return label(INBOUND_PLAN_STATUS, t.INBOUND_PLAN_STATUS_CD);
  return Number(t.TRANSFER_SHIPPED_QTY) > 0 ? "이동 중" : "출발 전";
}
