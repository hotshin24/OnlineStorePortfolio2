import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { label, RECEIPT_COST_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { dateTime, num, won } from "../../lib/format";
import { COST_KEYS, fetchCostSummary, fetchReceiptCosts } from "../../lib/receiptCosts";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { ImportCostTabs } from "../cargo-loss/ImportCostTabs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 입고 원가 (4차, 30번, 태그 트리 관리자화면_4차확장/01 4-9). 읽기만 한다.
const COLS = 11;

export function ReceiptCostListPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(COST_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const orderNo = query.get("purchaseOrderNo") ?? "";
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["receiptCosts", query.toString()], queryFn: () => fetchReceiptCosts(query), placeholderData: keepPreviousData });
  const sum = useQuery({ queryKey: ["receiptCostSummary", orderNo], queryFn: () => fetchCostSummary(orderNo), enabled: !!orderNo });
  const orders = can(me, "SCM_PURCHASE_ORDER"), receipts = can(me, "SCM_WAREHOUSE_WORK");
  const text = (k: "purchaseOrderNo" | "styleNo" | "from" | "to", name: string, type = "text") => (
    <label className={form.field}><span>{name}</span><input type={type} className={form.control} maxLength={type === "date" ? undefined : 30} value={draft[k]} onChange={(e) => set(k, e.target.value)} /></label>
  );
  return (
    <>
      <h1 className={styles.title}>입고 원가</h1>
      <ImportCostTabs />
      <p className={form.small}>원가는 입고와 검수를 마치면 저절로 생깁니다. 이 화면에서 고칠 수 없습니다. 부가세는 원가에 넣지 않습니다.</p>
      <form className={styles.filters} aria-label="입고 원가 검색" onSubmit={sf.submit(refetch)}>
        {text("purchaseOrderNo", "발주 번호")}{text("styleNo", "품번")}
        <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={RECEIPT_COST_STATUS} empty="전체" />
        {text("from", "입고일 시작", "date")}{text("to", "입고일 끝", "date")}
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {orderNo && (
        <section>
          <h2>{orderNo}의 컬러·사이즈별 평균 원가</h2>
          {sum.error && <p className={form.alert} role="alert">{errorText(sum.error)}</p>}
          <div className={table.wrap} tabIndex={0} role="region" aria-label="평균 원가">
            <table className={table.table}>
              <thead><tr><th scope="col">컬러 / 사이즈</th><th scope="col">SKU</th><th scope="col" className={table.num}>입고 수량</th><th scope="col" className={table.num}>원가 합계</th><th scope="col" className={table.num}>한 장 평균</th><th scope="col" className={table.num}>목표 원가</th><th scope="col">아직 임시</th></tr></thead>
              <tbody>
                {sum.isLoading ? <LoadingRow cols={7} /> : (sum.data ?? []).length === 0 ? <tr><td colSpan={7} className={table.empty}>이 발주의 원가가 없습니다.</td></tr> : sum.data?.map((s) => (
                  <tr key={s.skuNo}><th scope="row">{s.colorNm} / {s.sizeCd}</th><td className={table.nowrap}>{s.skuNo}</td><td className={table.num}>{num(s.receiptQty)}</td><td className={table.num}>{won(s.totalCostAmt)}</td><td className={table.num}>{won(s.averageUnitCostAmt)}</td><td className={table.num}>{s.targetCostAmt == null ? "없음" : won(s.targetCostAmt)}</td><td className={table.nowrap}>{s.provisionalQty > 0 ? `${num(s.provisionalQty)}장` : "없음"}</td></tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>
      )}
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <p className={styles.count} role="status">{data && <>목록 <span>{num(data.totalCnt)}</span>건</>}</p>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="입고 원가 목록">
        <table className={table.table}>
          <thead><tr><th scope="col">입고일</th><th scope="col">입고 번호</th><th scope="col">발주 번호</th><th scope="col">상품</th>{["수량", "상품 값", "사급 자재", "부대비", "합계", "한 장 원가"].map((t) => <th key={t} scope="col" className={table.num}>{t}</th>)}<th scope="col">상태</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? <tr><td colSpan={COLS} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
              : data.items.length === 0 ? <tr><td colSpan={COLS} className={table.empty}>조건에 맞는 원가가 없습니다.</td></tr> : data.items.map((c) => (
                <tr key={c.receiptCostId}>
                  <td className={table.nowrap}>{dateTime(c.arrivedAt)}</td><td className={table.nowrap}>{receipts ? <Link to={`/receipts/${c.receiptNo}`}>{c.receiptNo}</Link> : c.receiptNo}</td><td className={table.nowrap}>{orders ? <Link to={`/purchase-orders/${c.purchaseOrderNo}`}>{c.purchaseOrderNo}</Link> : c.purchaseOrderNo}</td>
                  <td>{c.styleNm} <span className={styles.muted}>{c.colorNm} / {c.sizeCd}</span></td>
                  <td className={table.num}>{num(c.receiptQty)}</td>{[c.goodsKrwAmt, c.providedMaterialCostAmt, c.landedCostAmt, c.totalCostAmt, c.confirmedUnitCostAmt].map((n, i) => <td key={i} className={table.num}>{won(n)}</td>)}
                  <td className={table.nowrap}><span className={table.badge}>{label(RECEIPT_COST_STATUS, c.costStatusCd)}</span>{c.reversedYn === "Y" && <span className={table.badge}>정정으로 되돌림</span>}</td>
                </tr>
              ))}
          </tbody>
        </table>
      </div>
      <p className={form.small}>나눠 받으면 받은 때마다 한 줄입니다. 임시인 줄은 검수를 마치면 확정됩니다. 사급 자재와 부대비는 아직 계산하지 않아 0원입니다.</p>
      {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />}
    </>
  );
}
