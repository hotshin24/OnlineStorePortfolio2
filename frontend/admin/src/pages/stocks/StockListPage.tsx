import { Link, useNavigate } from "react-router";
import { keepPreviousData, useMutation, useQuery } from "@tanstack/react-query";
import { Pagination } from "../../components/ui/Pagination";
import { ColumnResizer } from "../../components/ui/ColumnResizer";
import { SelectField } from "../../components/ui/DialogParts";
import { useColumnWidths } from "../../lib/useColumnWidths";
import { useSearchForm } from "../../lib/useSearchForm";
import { errorText } from "../../lib/errors";
import { can, useMe } from "../../lib/session";
import { exportStocks, fetchStockOptions, fetchStocks, STOCK_KEYS } from "../../lib/stocks";
import { num } from "../../lib/format";
import type { Row } from "../../lib/orders";
import { SKU_SALE_STATUS, STOCK_COMPOSITION_TYPE, STOCK_GRADE, STOCK_SORT, WAREHOUSE, type CodeList } from "../../config/codes";
import { StockTabs } from "./StockTabs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 05 재고 목록 (설계 관리자_재고_화면.pdf 1쪽 ①~⑬⑮, 구현 IM-581~IM-583). 안전 재고 일괄 변경(⑫)·보류 건(⑭)은 2차.
// 개인정보가 없어 열람 사유 칸이 없다. 합계는 지금 쪽이 아니라 조건 전체 (IM-506 A).
const QTY: [string, string][] = [
  ["판매 가능", "AVAILABLE_QTY"], ["일반 주문", "GENERAL_ORDERABLE_QTY"], ["안전", "SAFETY_STOCK_QTY"], ["정상", "NORMAL_QTY"], ["예약", "RESERVED_QTY"],
  ["할당", "ALLOCATED_QTY"], ["검수", "INSPECTION_PENDING_QTY"], ["불량", "DEFECTIVE_QTY"], ["보류", "HOLD_QTY"], ["실물", "PHYSICAL_TOTAL_QTY"],
];
const COLUMNS: [string, number | null][] = [["상품 (컬러 / 사이즈)", 220], ["창고", 70], ["등급", 60], ...QTY.map(([n]): [string, number] => [n, 64]), ["표시", null]];
const CHECKS: [(typeof STOCK_KEYS)[number], string][] = [
  ["soldOut", "일반 주문 품절"], ["availableZero", "판매 가능 0"], ["manualSafety", "안전 재고 수동"], ["inspectionPending", "검수 대기 있음"],
  ["defective", "불량 있음"], ["hold", "보류 있음"], ["openException", "확인 중 예외"],
];

function defaults(p: URLSearchParams) {
  return p.get("sort") ? {} : { sort: "ORDERABLE" };
}

function optionList(rows: Row[] | undefined, id: string, name: string): CodeList {
  return (rows ?? []).map((r) => [String(r[id]), `${r[name]}${r.USE_YN === "N" ? " (사용 중지)" : ""}`] as const);
}

/** 품절 시작부터 며칠째 (당일은 1일) */
function soldOutDays(at: unknown): number {
  return Math.max(1, Math.ceil((Date.now() - new Date(String(at)).getTime()) / 86_400_000));
}

export function StockListPage() {
  const navigate = useNavigate();
  const { data: me } = useMe();
  const sf = useSearchForm(STOCK_KEYS, defaults);
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["stocks", query.toString()],
    queryFn: () => fetchStocks(query),
    placeholderData: keepPreviousData,
  });
  const opt = useQuery({ queryKey: ["stockOptions"], queryFn: fetchStockOptions, staleTime: 300_000 });
  const excel = useMutation({ mutationFn: () => exportStocks(query) });
  const cols = useColumnWidths("stocks", COLUMNS.filter(([, w]) => w !== null).map(([, w]) => w as number));
  const categories: CodeList = (opt.data?.categories ?? []).map(
    (c) => [String(c.CATEGORY_PATH_KEY_VAL), `${"　".repeat(Number(c.CATEGORY_LEVEL_VAL) - 1)}${c.CATEGORY_NM}${c.USE_YN === "N" ? " (사용 중지)" : ""}`] as const,
  );
  const text = (k: (typeof STOCK_KEYS)[number], title: string, placeholder?: string) => (
    <label className={form.field}>
      <span>{title}</span>
      <input className={form.control} value={draft[k]} onChange={(e) => set(k, e.target.value)} placeholder={placeholder} />
    </label>
  );
  const select = (k: (typeof STOCK_KEYS)[number], title: string, list: CodeList) => (
    <SelectField label={title} value={draft[k]} onChange={(v) => set(k, v)} list={list} empty="전체" />
  );

  return (
    <>
      <h1 className={styles.title}>재고</h1>
      <StockTabs />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="재고 검색">
        <div className={styles.filterRow}>
          {select("warehouseId", "창고", WAREHOUSE)}
          {select("brandId", "브랜드", optionList(opt.data?.brands, "BRAND_ID", "BRAND_NM"))}
          {select("seasonId", "시즌", optionList(opt.data?.seasons, "SEASON_ID", "SEASON_NM"))}
          {select("category", "관리 분류 (하위 포함)", categories)}
          {text("styleNo", "품번")}
          {text("skuNo", "SKU 번호")}
          {text("barcode", "바코드 (스캔)")}
          {select("saleStatus", "판매 상태", SKU_SALE_STATUS)}
          {select("grade", "등급", STOCK_GRADE)}
          {select("composition", "구성", STOCK_COMPOSITION_TYPE)}
          <SelectField label="정렬" value={draft.sort} onChange={(v) => set("sort", v)} list={STOCK_SORT} />
        </div>
        <div className={styles.filterRow}>
          <div className={`${styles.checks} ${styles.checksWrap}`}>
            {CHECKS.map(([k, name]) => (
              <label key={k} className={form.check}>
                <input type="checkbox" checked={draft[k] === "true"} onChange={(e) => set(k, String(e.target.checked))} />
                {name}
              </label>
            ))}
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

      {(error ?? excel.error ?? opt.error) && (
        <p className={form.alert} role="alert">
          {errorText(error ?? excel.error ?? opt.error)}
        </p>
      )}

      {data && (
        <section aria-label="재고 목록 결과" aria-busy={isFetching}>
          <div className={styles.countRow}>
            <p className={styles.count}>
              목록 <b>{num(data.totalCnt)}</b>건 <span>조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span>
            </p>
            <div className={styles.rowTools}>
              {cols.changed && (
                <button type="button" className={form.textLink} onClick={cols.resetAll}>
                  열 너비 처음대로
                </button>
              )}
              {can(me, "INV_STOCK", "EXPORT") && (
                <button type="button" className={styles.toolSmall} disabled={excel.isPending || data.totalCnt === 0} onClick={() => excel.mutate()}>
                  {excel.isPending ? "만드는 중…" : "엑셀 다운로드"}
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
                    <th key={name} className={i > 2 && w !== null ? table.num : undefined}>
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
                      {me?.warehouseScopes.length === 0 ? "담당 창고가 없어 볼 수 있는 재고가 없습니다. 계정·권한 관리자에게 담당 창고를 요청하세요." : "조건에 맞는 재고가 없습니다."}
                    </td>
                  </tr>
                )}
                {data.items.map((r) => (
                  <tr key={String(r.STOCK_ID)} className={table.clickable} onClick={() => navigate(`/stocks/${r.STOCK_ID}`)}>
                    <td>
                      <Link to={`/stocks/${r.STOCK_ID}`} onClick={(e) => e.stopPropagation()}>
                        {r.STYLE_NM}
                      </Link>
                      <div className={`${styles.muted} ${table.nowrap}`}>
                        {r.COLOR_DISPLAY_NM} / {r.SIZE_CD} · {r.SKU_NO}
                      </div>
                    </td>
                    <td>{String(r.WAREHOUSE_NM).split(" ")[0]}</td>
                    <td>{r.STOCK_GRADE_EVALUATION_YM ? (r.STOCK_GRADE_CD ?? "-") : "미산정"}</td>
                    {QTY.map(([name, k]) => (
                      <td key={name} className={table.num}>
                        {k === "AVAILABLE_QTY" || k === "GENERAL_ORDERABLE_QTY" ? <b>{num(r[k])}</b> : num(r[k])}
                        {k === "SAFETY_STOCK_QTY" && r.SAFETY_STOCK_MANUAL_YN === "Y" && <div className={styles.muted}>수동</div>}
                      </td>
                    ))}
                    <td>
                      {r.SOLD_OUT_AT && <span className={table.badgeStrong}>품절 {soldOutDays(r.SOLD_OUT_AT)}일째</span>}
                      {Number(r.OPEN_EXCEPTION_CNT) > 0 && <span className={table.badgeStrong}>예외 {num(r.OPEN_EXCEPTION_CNT)}</span>}
                      {Number(r.TRANSFER_IN_TRANSIT_QTY) > 0 && <span className={table.badge}>이동 중 {num(r.TRANSFER_IN_TRANSIT_QTY)}</span>}
                    </td>
                  </tr>
                ))}
              </tbody>
              {data.items.length > 0 && (
                <tfoot>
                  <tr>
                    <th colSpan={3} scope="row">
                      조건 전체 합계
                    </th>
                    {QTY.map(([name, k]) => (
                      <td key={name} className={table.num}>
                        {num(data.totals[k])}
                      </td>
                    ))}
                    <td />
                  </tr>
                </tfoot>
              )}
            </table>
          </div>
          <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />
          <p className={form.small}>판매 가능 = 정상 − 예약 − 할당, 일반 주문 = 판매 가능 − 안전(0보다 작으면 0), 실물 = 정상 + 검수 + 불량 + 보류. 품절 표시는 일반 주문 기준입니다.</p>
        </section>
      )}
    </>
  );
}
