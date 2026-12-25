import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { label, SUPPLIER_PAYMENT_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, num, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { currencyOf, paymentMoney, fetchPayableSuppliers, fetchPayments, PAYMENT_KEYS, type PaymentRow } from "../../lib/supplierPayments";
import { useSearchForm } from "../../lib/useSearchForm";
import { PayableTabs } from "./PayableTabs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 협력사 지급 목록 (4차, 30번, 태그 트리 관리자화면_4차확장/01 4-3)
const COLS = 10;
const STATUS = [["OPEN", "끝나지 않은 것"], ["ALL", "전체"], ...SUPPLIER_PAYMENT_STATUS] as const;

/** 법정 기한까지 남은 날. 끝난 지급은 서버가 비워 준다 */
export function DueBadge({ p }: { p: PaymentRow }) {
  const d = p.legalDueRemainingDays;
  if (d == null) return null;
  return <span className={d <= 7 ? table.badgeStrong : table.badge}>{d < 0 ? `법정 기한 ${-d}일 지남` : d === 0 ? "오늘이 법정 기한" : `${d}일 남음`}</span>;
}

export function SupplierPaymentListPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(PAYMENT_KEYS, (p) => (p.get("status") ? {} : { status: p.get("no") ? "ALL" : "OPEN" }));
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["supplierPayments", query.toString()], queryFn: () => fetchPayments(query), placeholderData: keepPreviousData });
  const suppliers = useQuery({ queryKey: ["payableSuppliers"], queryFn: fetchPayableSuppliers, staleTime: 60_000 });
  // 대금이 남은 협력사와 지금 목록에 보이는 협력사
  const names = new Map<string, string>([...(suppliers.data ?? []), ...(data?.items ?? [])].map((s) => [String(s.supplierVendorId), s.supplierNm]));
  const al = data?.alerts;
  return (
    <>
      <h1 className={styles.title}>협력사 대금</h1>
      <PayableTabs />
      {al && (al.legalOverdueCnt > 0 || al.resultUnknownCnt > 0) && (
        <p className={form.alert} role="alert">
          {al.legalOverdueCnt > 0 && <Link to="/supplier-payments?dueWithinDays=0">법정 기한이 지났거나 오늘인 지급 보기 (지난 것 {num(al.legalOverdueCnt)}건)</Link>}{al.legalOverdueCnt > 0 && al.resultUnknownCnt > 0 && " · "}
          {al.resultUnknownCnt > 0 && <Link to="/supplier-payments?status=RESULT_UNKNOWN">결과를 모르는 송금 {num(al.resultUnknownCnt)}건</Link>}
        </p>
      )}
      <form className={styles.filters} aria-label="지급 검색" onSubmit={sf.submit(refetch)}>
        <label className={form.field}><span>지급 번호 또는 이체 번호</span><input className={form.control} maxLength={30} value={draft.no} onChange={(e) => set("no", e.target.value)} /></label>
        <SelectField label="협력사" value={draft.supplierId} onChange={(v) => set("supplierId", v)} empty="전체" list={[...names]} />
        <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} list={STATUS} />
        <label className={form.field}><span>약정 지급일 시작</span><input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} /></label>
        <label className={form.field}><span>약정 지급일 끝</span><input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} /></label>
        <div className={styles.checks}>
          {can(me, "SCM_SUPPLIER_PAYMENT", "APPROVE") && <label className={form.check}><input type="checkbox" checked={draft.waitingForMe === "true"} onChange={(e) => set("waitingForMe", String(e.target.checked))} />내가 승인할 것만</label>}
          <label className={form.check}><input type="checkbox" checked={draft.dueWithinDays !== ""} onChange={(e) => set("dueWithinDays", e.target.checked ? "7" : "")} />법정 기한이 7일 안이거나 지난 것</label>
        </div>
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={styles.countRow}>
        <p className={styles.count} role="status">{data && <>목록 <span>{num(data.totalCnt)}</span>건</>}</p>
        {can(me, "SCM_SUPPLIER_PAYMENT", "WRITE") && <Link className={styles.tool} to="/supplier-payments/new">지급 작성</Link>}
      </div>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="지급 목록">
        <table className={table.table}>
          <thead>
            <tr>
              <th scope="col">지급 번호</th><th scope="col">협력사</th><th scope="col" className={table.num}>공급가액</th><th scope="col" className={table.num}>세액</th><th scope="col" className={table.num}>보낼 돈</th>
              <th scope="col">약정 지급일</th><th scope="col">법정 기한</th><th scope="col">요청자</th><th scope="col">승인자</th><th scope="col">상태</th>
            </tr>
          </thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? (
              <tr><td colSpan={COLS} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
            ) : data.items.length === 0 ? <tr><td colSpan={COLS} className={table.empty}>조건에 맞는 지급이 없습니다.</td></tr> : data.items.map((p) => (
              <tr key={p.supplierPaymentNo}>
                <td className={table.nowrap}><Link to={`/supplier-payments/${p.supplierPaymentNo}`}>{p.supplierPaymentNo}</Link></td>
                <td>{p.supplierNm}</td><td className={table.num}>{won(p.ledgerTotalKrwAmt)}</td><td className={table.num}>{currencyOf(p) !== "KRW" ? "-" : p.vatAmt == null ? "세금계산서 전" : won(p.vatAmt)}</td><td className={table.num}>{paymentMoney(p)}</td>
                <td className={table.nowrap}>{date(p.agreedPaymentDt)}</td><td className={table.nowrap}>{date(p.legalDueDt)} <DueBadge p={p} /></td>
                <td className={table.nowrap}>{p.requestedByAdminNm ?? "-"}</td><td className={table.nowrap}>{p.approvedByAdminNm ?? "-"}</td>
                <td className={table.nowrap}><span className={table.badge}>{label(SUPPLIER_PAYMENT_STATUS, p.supplierPaymentStatusCd)}</span></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />}
    </>
  );
}
