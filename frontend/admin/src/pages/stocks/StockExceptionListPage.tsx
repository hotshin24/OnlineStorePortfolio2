import { Link, useNavigate } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { useSearchForm } from "../../lib/useSearchForm";
import { errorText } from "../../lib/errors";
import { EXCEPTION_KEYS, fetchStockExceptions, signed } from "../../lib/stocks";
import { dateTime, num } from "../../lib/format";
import { label, STOCK_EXCEPTION_STATUS, STOCK_EXCEPTION_TYPE, STOCK_EXCEPTION_TYPE_P1, WAREHOUSE } from "../../config/codes";
import { StockTabs } from "./StockTabs";
import table from "../../components/ui/Table.module.css";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 05 재고 예외 목록 (설계 관리자_재고_화면.pdf ⑰, 구현 IM-582 A·IM-584 A). 처음은 확인 중만, 서버는 최근 500행까지 (IM-300 A).
const STATUS = [["ALL", "전체"], ...STOCK_EXCEPTION_STATUS] as const;

function defaults(p: URLSearchParams) {
  return p.get("status") ? {} : { status: "CHECKING" };
}

export function StockExceptionListPage() {
  const navigate = useNavigate();
  const sf = useSearchForm(EXCEPTION_KEYS, defaults);
  const { draft, query, set } = sf;
  const { data, error, isFetching, refetch, dataUpdatedAt } = useQuery({
    queryKey: ["stockExceptions", query.toString()],
    queryFn: () => fetchStockExceptions(query),
    placeholderData: keepPreviousData,
  });
  return (
    <>
      <h1 className={styles.title}>재고</h1>
      <StockTabs />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="재고 예외 검색">
        <div className={styles.filterRow}>
          <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={STATUS} />
          <SelectField label="유형" value={draft.type} onChange={(v) => set("type", v)} list={STOCK_EXCEPTION_TYPE_P1} empty="전체" />
          <SelectField label="창고" value={draft.warehouseId} onChange={(v) => set("warehouseId", v)} list={WAREHOUSE} empty="전체" />
          <label className={form.field}>
            <span>감지 일자</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />
              ~
              <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
            </span>
          </label>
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
        <section aria-label="재고 예외 목록 결과" aria-busy={isFetching}>
          <p className={styles.count}>
            목록 <b>{num(data.length)}</b>건{" "}
            <span>
              {data.length === 500 && "최근 500건까지만 보입니다 · "}조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}
            </span>
          </p>
          <div className={table.wrap}>
            <table className={table.table}>
              <thead>
                <tr>
                  <th>예외</th>
                  <th>감지</th>
                  <th>유형</th>
                  <th>상품 (컬러 / 사이즈)</th>
                  <th>창고</th>
                  <th className={table.num}>장부</th>
                  <th className={table.num}>비교</th>
                  <th className={table.num}>차이</th>
                  <th>상태</th>
                  <th>내용</th>
                </tr>
              </thead>
              <tbody>
                {data.length === 0 && (
                  <tr>
                    <td colSpan={10} className={table.empty}>
                      조건에 맞는 재고 예외가 없습니다.
                    </td>
                  </tr>
                )}
                {data.map((e) => (
                  <tr key={e.stockExceptionId} className={table.clickable} onClick={() => navigate(`/stock-exceptions/${e.stockExceptionId}`)}>
                    <td>
                      <Link to={`/stock-exceptions/${e.stockExceptionId}`} onClick={(ev) => ev.stopPropagation()}>
                        #{e.stockExceptionId}
                      </Link>
                    </td>
                    <td className={table.nowrap}>{dateTime(e.detectedAt)}</td>
                    <td className={table.nowrap}>{label(STOCK_EXCEPTION_TYPE, e.stockExceptionTypeCd)}</td>
                    <td>
                      {e.styleNm ?? "-"}
                      {e.skuNo && (
                        <div className={`${styles.muted} ${table.nowrap}`}>
                          {e.colorDisplayNm} / {e.sizeCd} · {e.skuNo}
                          {e.inboundPlanId && ` · 이동 #${e.inboundPlanId}`}
                        </div>
                      )}
                    </td>
                    <td className={table.nowrap}>{e.warehouseNm ?? "-"}</td>
                    <td className={table.num}>{num(e.lastBookQty ?? e.firstBookQty)}</td>
                    <td className={table.num}>{num(e.lastComparedQty ?? e.firstComparedQty)}</td>
                    <td className={table.num}>{signed(e.lastDifferenceQty ?? e.firstDifferenceQty)}</td>
                    <td className={table.nowrap}>
                      <span className={e.stockExceptionStatusCd === "CHECKING" ? table.badgeStrong : table.badge}>{label(STOCK_EXCEPTION_STATUS, e.stockExceptionStatusCd)}</span>
                      {e.outdated && e.stockExceptionStatusCd === "CHECKING" && <div className={styles.muted}>최근 대사에서는 안 보임</div>}
                    </td>
                    <td className={styles.lines}>{e.handlingCn ?? "-"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}
    </>
  );
}
