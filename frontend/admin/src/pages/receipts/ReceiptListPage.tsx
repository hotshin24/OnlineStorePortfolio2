import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { SectionCard } from "../../components/ui/SectionCard";
import { label, RECEIPT_WORK_STATUS, WAREHOUSE } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, dateTime, num } from "../../lib/format";
import { fetchExpected, fetchReceipts, RECEIPT_KEYS } from "../../lib/receipts";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { ReceiptTabs } from "../vendor-returns/VendorReturnCarryOutPages";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 입고·검수 목록 (4차, 30번, 태그 트리 관리자화면/06 4-8). 담당 창고의 것만 서버가 준다.
const STAGE = [["OPEN", "끝나지 않은 것"], ["WAITING", "도착 대기"], ["IN_PROGRESS", "세는 중"], ["INSPECTION", "검수가 남은 것"], ["COMPLETED", "완료"], ["CANCELED", "취소"], ["ALL", "전체"]] as const;

export function ReceiptListPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(RECEIPT_KEYS, (p) => (p.get("stage") ? {} : { stage: p.get("receiptNo") || p.get("orderNo") ? "ALL" : "OPEN" }));
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["receipts", query.toString()], queryFn: () => fetchReceipts(query), placeholderData: keepPreviousData });
  const expected = useQuery({ queryKey: ["receiptsExpected", ""], queryFn: () => fetchExpected() });
  const writable = can(me, "SCM_WAREHOUSE_WORK", "WRITE");
  const orders = can(me, "SCM_PURCHASE_ORDER");
  const mine = WAREHOUSE.filter(([id]) => me?.warehouseScopes.includes(-1) || me?.warehouseScopes.includes(Number(id)));
  const text = (k: "receiptNo" | "orderNo", name: string) => (
    <label className={form.field}>
      <span>{name}</span>
      <input className={form.control} maxLength={30} value={draft[k]} onChange={(e) => set(k, e.target.value)} />
    </label>
  );
  const check = (k: "pendingOnly" | "noticeSoon", name: string) => (
    <label className={form.check}>
      <input type="checkbox" checked={draft[k] === "true"} onChange={(e) => set(k, String(e.target.checked))} />
      {name}
    </label>
  );
  return (
    <>
      <h1 className={styles.title}>입고·검수</h1>
      <ReceiptTabs />
      <SectionCard title="도착 예정" tools={writable && <Link className={form.textLink} to="/receipts/new">입고 시작</Link>}>
        {expected.error && <p className={form.alert} role="alert">{errorText(expected.error)}</p>}
        <div className={table.wrap} tabIndex={0} role="region" aria-label="도착 예정">
          <table className={table.table}>
            <thead><tr><th scope="col">도착 예정일</th><th scope="col">발주 번호</th><th scope="col">협력사</th><th scope="col">상품</th><th scope="col">SKU</th><th scope="col" className={table.num}>남은 예정</th></tr></thead>
            <tbody>
              {expected.isLoading ? <LoadingRow cols={6} /> : expected.data?.length === 0 ? <tr><td colSpan={6} className={table.empty}>도착할 물건이 없습니다.</td></tr> : expected.data?.map((p) => (
                <tr key={p.inboundPlanId}>
                  <td className={table.nowrap}>{date(p.plannedDt)}{p.overdue && <span className={table.badgeStrong}>지남</span>}</td>
                  <td className={table.nowrap}>{orders ? <Link to={`/purchase-orders/${p.purchaseOrderNo}`}>{p.purchaseOrderNo}</Link> : p.purchaseOrderNo}{p.vendorReturnNo && <span className={table.badge}>대체 납품</span>}</td>
                  <td>{p.supplierNm}</td><td>{p.styleNm} <span className={styles.muted}>{p.colorNm} / {p.sizeCd}</span></td><td className={table.nowrap}>{p.skuNo}</td><td className={table.num}>{num(p.remainingQty)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {expected.data?.length === 200 && <p className={form.small}>빠른 순서로 200건까지만 보입니다.</p>}
      </SectionCard>
      <h2 className={styles.gapTop}>입고 작업</h2>
      <form className={styles.filters} aria-label="입고 검색" onSubmit={sf.submit(refetch)}>
        {text("receiptNo", "입고 번호")}
        {text("orderNo", "발주 번호")}
        <SelectField label="창고" value={draft.warehouseId} onChange={(v) => set("warehouseId", v)} empty="담당 창고 모두" list={mine} />
        <SelectField label="단계" value={draft.stage} onChange={(v) => set("stage", v)} list={STAGE} />
        <div className={styles.checks}>{check("pendingOnly", "처리 대기가 있는 것만")}{check("noticeSoon", "통지 기한이 가까운 것만")}</div>
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <p className={styles.count} role="status">{data && <>목록 <span>{num(data.totalCnt)}</span>건</>}</p>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="입고 목록">
        <table className={table.table}>
          <thead>
            <tr>
              <th scope="col">입고 번호</th><th scope="col">도착 일시</th><th scope="col">창고</th><th scope="col">협력사</th><th scope="col" className={table.num}>센 수량 / 예정</th><th scope="col" className={table.num}>처리 대기</th>
              <th scope="col" className={table.num}>검수 남음</th><th scope="col">담당</th><th scope="col">상태</th>
            </tr>
          </thead>
          <tbody>
            {isLoading ? <LoadingRow cols={9} /> : !data ? (
              <tr><td colSpan={9} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
            ) : data.items.length === 0 ? <tr><td colSpan={9} className={table.empty}>조건에 맞는 입고가 없습니다.</td></tr> : data.items.map((r) => (
              <tr key={r.receiptNo}>
                <td className={table.nowrap}><Link to={`/receipts/${r.receiptNo}`}>{r.receiptNo}</Link></td>
                <td className={table.nowrap}>{r.arrivedAt ? dateTime(r.arrivedAt) : `예정 ${date(r.expectedArrivalDt)}`}</td><td className={table.nowrap}>{r.warehouseNm}</td><td>{r.supplierNm ?? "-"}</td>
                <td className={table.num}>{num(r.countedQty)} / {num(r.plannedQty)}</td><td className={table.num}>{r.pendingQty > 0 ? <b>{num(r.pendingQty)}</b> : 0}</td><td className={table.num}>{num(r.uninspectedQty)}</td>
                <td className={table.nowrap}>{r.responsibleAdminNm ?? "-"}</td><td className={table.nowrap}><span className={table.badge}>{label(RECEIPT_WORK_STATUS, r.workStatusCd)}</span></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />}
    </>
  );
}
