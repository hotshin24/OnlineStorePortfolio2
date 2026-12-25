import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { COMPANY_SIZE, label, PAYMENT_TERM, PRODUCTION_METHOD, SUPPLIER_TRADE_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { num } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { fetchSuppliers, roleText, SUPPLIER_KEYS } from "../../lib/suppliers";
import { useSearchForm } from "../../lib/useSearchForm";
import { SupplierTabs } from "./SupplierAccountCheckPage";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 협력사 목록 (4차, 30번, 태그 트리 관리자화면/06 4-2). 개인정보가 없어 열람 사유를 받지 않는다.
const COLS = 10;
const GRADE = [["A", "A"], ["B", "B"], ["C", "C"], ["D", "D"], ["NONE", "평가 전"]] as const;

export function SupplierListPage() {
  const { data: me } = useMe();
  const sf = useSearchForm(SUPPLIER_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["suppliers", query.toString()], queryFn: () => fetchSuppliers(query), placeholderData: keepPreviousData });
  return (
    <>
      <h1 className={styles.title}>협력사</h1>
      <SupplierTabs />
      <form className={styles.filters} aria-label="협력사 검색" onSubmit={sf.submit(refetch)}>
        <label className={form.field}>
          <span>이름 또는 업체 코드</span>
          <input className={form.control} maxLength={50} value={draft.q} onChange={(e) => set("q", e.target.value)} />
        </label>
        <SelectField label="거래 상태" value={draft.tradeStatus} onChange={(v) => set("tradeStatus", v)} list={SUPPLIER_TRADE_STATUS} empty="전체" />
        <SelectField label="평가 등급" value={draft.grade} onChange={(v) => set("grade", v)} list={GRADE} empty="전체" />
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={styles.countRow}>
        <p className={styles.count} role="status">{data && <>목록 <span>{num(data.totalCnt)}</span>건</>}</p>
        {can(me, "SCM_SUPPLIER", "WRITE") && <Link className={styles.tool} to="/suppliers/new">협력사 등록</Link>}
      </div>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="협력사 목록">
        <table className={table.table}>
          <thead>
            <tr>
              {["업체 코드", "이름", "하는 일", "기업 규모", "기본 생산 방식", "결제 조건", "약정 납기"].map((h) => <th key={h} scope="col">{h}</th>)}
              <th scope="col">등급</th>
              <th scope="col" className={table.num}>진행 중 발주</th>
              <th scope="col">상태</th>
            </tr>
          </thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? (
              <tr><td colSpan={COLS} className={table.empty}>
                <p role="alert">{errorText(error)}</p>
                <button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button>
              </td></tr>
            ) : data.items.length === 0 ? (
              <tr><td colSpan={COLS} className={table.empty}>조건에 맞는 협력사가 없습니다.</td></tr>
            ) : data.items.map((s) => (
              <tr key={s.externalVendorId}>
                <td className={table.nowrap}><Link to={`/suppliers/${s.externalVendorId}`}>{s.vendorCd}</Link></td>
                <td>{s.vendorNm}</td>
                <td>{roleText(s)}</td>
                <td className={table.nowrap}>{label(COMPANY_SIZE, s.companySizeCd)}</td>
                <td className={table.nowrap}>{label(PRODUCTION_METHOD, s.defaultProductionMethodCd)}</td>
                <td className={table.nowrap}>{label(PAYMENT_TERM, s.paymentTermCd)} {s.paymentDayCnt}일</td>
                <td className={table.nowrap}>{typeof s.agreedLeadDayCnt === "number" ? `${s.agreedLeadDayCnt}일` : "-"}</td>
                <td className={table.nowrap}>{s.evaluationGradeCd ?? "평가 전"}</td>
                <td className={table.num}>{num(s.openOrderCnt)}</td>
                <td className={table.nowrap}><span className={table.badge}>{label(SUPPLIER_TRADE_STATUS, s.tradeStatusCd)}</span></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />}
    </>
  );
}
