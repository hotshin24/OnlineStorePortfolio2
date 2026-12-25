import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LinkTabs } from "../../components/ui/LinkTabs";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { label, PURCHASE_ORDER_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, num, money } from "../../lib/format";
import { fetchChanges, fetchOrders, ORDER_KEYS } from "../../lib/purchaseOrders";
import { can, useMe } from "../../lib/session";
import { fetchSuppliers } from "../../lib/suppliers";
import { useSearchForm } from "../../lib/useSearchForm";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 발주 목록 (4차, 30번, 태그 트리 관리자화면/06 4-4)
const COLS = 9;
const STATUS = [["OPEN", "끝나지 않은 것"], ["ALL", "전체"], ...PURCHASE_ORDER_STATUS] as const;

export function OrderTabs() {
  const { data: me } = useMe();
  const mine = useQuery({ queryKey: ["purchaseOrderChanges", "MINE"], queryFn: () => fetchChanges("MINE"), enabled: can(me, "SCM_PURCHASE_ORDER", "APPROVE"), staleTime: 60_000 });
  return <LinkTabs label="발주" tabs={[{ to: "/purchase-orders", text: "발주" }, { to: "/purchase-order-changes", text: "변경 요청", count: mine.data?.length }]} />;
}

export function PurchaseOrderListPage() {
  const { data: me } = useMe();
  // 번호로 찾으면 끝난 발주도 나와야 한다
  const sf = useSearchForm(ORDER_KEYS, (p) => (p.get("status") ? {} : { status: p.get("orderNo") ? "ALL" : "OPEN" }));
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["purchaseOrders", query.toString()], queryFn: () => fetchOrders(query), placeholderData: keepPreviousData });
  const canSuppliers = can(me, "SCM_SUPPLIER");
  const suppliers = useQuery({ queryKey: ["suppliers", "size=100"], queryFn: () => fetchSuppliers(new URLSearchParams("size=100")), enabled: canSuppliers, staleTime: 60_000 });
  const text = (k: "orderNo" | "styleNo" | "dueFrom" | "dueTo", name: string, type = "text") => (
    <label className={form.field}>
      <span>{name}</span>
      <input type={type} className={form.control} maxLength={type === "date" ? undefined : 30} value={draft[k]} onChange={(e) => set(k, e.target.value)} />
    </label>
  );
  const check = (k: "waitingForMe" | "overdue" | "unissued", name: string) => (
    <label className={form.check}>
      <input type="checkbox" checked={draft[k] === "true"} onChange={(e) => set(k, String(e.target.checked))} />
      {name}
    </label>
  );
  return (
    <>
      <h1 className={styles.title}>발주</h1>
      <OrderTabs />
      <p className={form.small}>지금은 국내에서 원화로 납품하는 완성품 발주만 됩니다.</p>
      <form className={styles.filters} aria-label="발주 검색" onSubmit={sf.submit(refetch)}>
        {text("orderNo", "발주 번호")}
        {text("styleNo", "품번")}
        {canSuppliers && <SelectField label="협력사" value={draft.supplierId} onChange={(v) => set("supplierId", v)} empty="전체" list={(suppliers.data?.items ?? []).map((s) => [String(s.externalVendorId), s.vendorNm] as const)} />}
        <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={STATUS} />
        {text("dueFrom", "납기 시작", "date")}
        {text("dueTo", "납기 끝", "date")}
        <div className={styles.checks}>
          {can(me, "SCM_PURCHASE_ORDER", "APPROVE") && check("waitingForMe", "내가 결재할 것만")}
          {check("overdue", "납기 지난 것만")}
          {check("unissued", "발주서 발급 전")}
        </div>
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={styles.countRow}>
        <p className={styles.count} role="status">{data && <>목록 <span>{num(data.totalCnt)}</span>건</>}</p>
        {can(me, "SCM_PURCHASE_ORDER", "WRITE") && <Link className={styles.tool} to="/purchase-orders/new">발주 작성</Link>}
      </div>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="발주 목록">
        <table className={table.table}>
          <thead>
            <tr>
              <th scope="col">발주 번호</th><th scope="col">협력사</th><th scope="col">상품</th><th scope="col">납기</th>
              <th scope="col" className={table.num}>발주 / 입고 / 취소</th><th scope="col" className={table.num}>예정 금액</th><th scope="col">발주서</th><th scope="col">상태</th><th scope="col">작성자</th>
            </tr>
          </thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? (
              <tr><td colSpan={COLS} className={table.empty}>
                <p role="alert">{errorText(error)}</p>
                <button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button>
              </td></tr>
            ) : data.items.length === 0 ? (
              <tr><td colSpan={COLS} className={table.empty}>조건에 맞는 발주가 없습니다.</td></tr>
            ) : data.items.map((o) => (
              <tr key={o.purchaseOrderNo}>
                <td className={table.nowrap}><Link to={`/purchase-orders/${o.purchaseOrderNo}`}>{o.purchaseOrderNo}</Link></td>
                <td>{o.supplierNm}</td>
                <td>{o.styleNm ?? "-"} <span className={styles.muted}>{o.styleNo}</span></td>
                <td className={table.nowrap}>{date(o.dueDt)}</td>
                <td className={table.num}>{num(o.orderQty)} / {num(o.receivedQty)} / {num(o.canceledQty)}</td>
                <td className={table.num}>{money(o.plannedTotalAmt, o.currencyCd)}</td>
                <td className={table.nowrap}>{o.issuedDocumentVer ? `${o.issuedDocumentVer}판 발급` : <span className={table.badge}>발급 전</span>}</td>
                <td className={table.nowrap}><span className={table.badge}>{label(PURCHASE_ORDER_STATUS, o.purchaseOrderStatusCd)}</span>{!!o.overdue && <span className={table.badgeStrong}>납기 지남</span>}</td>
                <td className={table.nowrap}>{o.writtenByAdminNm}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />}
    </>
  );
}
