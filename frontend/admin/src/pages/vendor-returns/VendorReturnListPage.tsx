import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { label, VENDOR_RETURN_STATUS, VENDOR_RETURN_TYPE } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { money, num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { fetchSuppliers } from "../../lib/suppliers";
import { useSearchForm } from "../../lib/useSearchForm";
import { fetchVendorReturns, itemName, RETURN_KEYS } from "../../lib/vendorReturns";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 업체 반품 목록 (4차, 30번, 태그 트리 관리자화면_4차확장/01 4-6, IM-1590 A). 담당 브랜드만 서버가 준다.
const COLS = 9;
const STATUS = [["OPEN", "끝나지 않은 것"], ["ALL", "전체"], ...VENDOR_RETURN_STATUS] as const;

/** 보낸 수량과 받은 수량이 다른가. 받기 전이면 아니다 */
export const qtyDiffers = (r: { returnQty: number; supplierReceivedQty?: number | null }) => r.supplierReceivedQty != null && r.supplierReceivedQty !== r.returnQty;

export function VendorReturnListPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(RETURN_KEYS, (p) => (p.get("status") ? {} : { status: p.get("no") || p.get("purchaseOrderNo") ? "ALL" : "OPEN" }));
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["vendorReturns", query.toString()], queryFn: () => fetchVendorReturns(query), placeholderData: keepPreviousData });
  const canSuppliers = can(me, "SCM_SUPPLIER");
  const suppliers = useQuery({ queryKey: ["suppliers", "size=100"], queryFn: () => fetchSuppliers(new URLSearchParams("size=100")), enabled: canSuppliers, staleTime: 60_000 });
  return (
    <>
      <h1 className={styles.title}>업체 반품</h1>
      <p className={form.small}>협력사에 물건을 돌려보내거나 값을 깎는 일입니다. 고객이 돌려보낸 물건은 "회원·주문"의 반품에 있습니다.</p>
      <form className={styles.filters} aria-label="업체 반품 검색" onSubmit={sf.submit(refetch)}>
        <label className={form.field}><span>반품 번호</span><input className={form.control} maxLength={30} value={draft.no} onChange={(e) => set("no", e.target.value)} /></label>
        <label className={form.field}><span>발주 번호</span><input className={form.control} maxLength={30} value={draft.purchaseOrderNo} onChange={(e) => set("purchaseOrderNo", e.target.value)} /></label>
        {canSuppliers && <SelectField label="협력사" value={draft.supplierId} onChange={(v) => set("supplierId", v)} empty="전체" list={(suppliers.data?.items ?? []).map((s) => [String(s.externalVendorId), s.vendorNm] as const)} />}
        <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={STATUS} />
        {can(me, "SCM_PURCHASE_ORDER", "APPROVE") && <div className={styles.checks}><label className={form.check}><input type="checkbox" checked={draft.waitingForMe === "true"} onChange={(e) => set("waitingForMe", String(e.target.checked))} />내가 승인할 것만</label></div>}
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={styles.countRow}>
        <p className={styles.count} role="status">{data && <>목록 <span>{num(data.totalCnt)}</span>건</>}</p>
        {can(me, "SCM_PURCHASE_ORDER", "WRITE") && <Link className={styles.tool} to="/vendor-returns/new">업체 반품 작성</Link>}
      </div>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="업체 반품 목록">
        <table className={table.table}>
          <thead><tr><th scope="col">반품 번호</th><th scope="col">협력사</th><th scope="col">발주 번호</th><th scope="col">상품</th><th scope="col">종류</th><th scope="col" className={table.num}>보낼 / 받은 수량</th><th scope="col" className={table.num}>차감 금액</th><th scope="col">작성자</th><th scope="col">상태</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? (
              <tr><td colSpan={COLS} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
            ) : data.items.length === 0 ? <tr><td colSpan={COLS} className={table.empty}>조건에 맞는 업체 반품이 없습니다.</td></tr> : data.items.map((r) => (
              <tr key={r.vendorReturnNo}>
                <td className={table.nowrap}><Link to={`/vendor-returns/${r.vendorReturnNo}`}>{r.vendorReturnNo}</Link></td><td>{r.supplierNm}</td><td className={table.nowrap}><Link to={`/purchase-orders/${r.purchaseOrderNo}`}>{r.purchaseOrderNo}</Link></td>
                <td>{itemName(r)}</td><td className={table.nowrap}>{label(VENDOR_RETURN_TYPE, r.vendorReturnTypeCd)}</td><td className={table.num}>{num(r.returnQty)} / {num(r.supplierReceivedQty)}</td><td className={table.num}>{money(r.agreedDeductionAmt ?? r.deductionAmt, r.currencyCd)}</td>
                <td className={table.nowrap}>{r.processedByAdminNm}</td><td className={table.nowrap}><span className={table.badge}>{label(VENDOR_RETURN_STATUS, r.vendorReturnStatusCd)}</span>{qtyDiffers(r) && <span className={table.badgeStrong}>수량 다름</span>}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />}
    </>
  );
}
