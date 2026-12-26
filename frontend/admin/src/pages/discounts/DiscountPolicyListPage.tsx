import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { DISCOUNT_STATUS, DISCOUNT_TYPE, label } from "../../config/codes";
import { benefitText, fetchPolicies, issuedText, who } from "../../lib/discounts";
import { errorText } from "../../lib/errors";
import { num, shortDateTime, won } from "../../lib/format";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { DiscountTabs } from "./DiscountTabs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 할인·쿠폰 목록과 결재 목록 (22번, 태그 트리 05 3-2·3-5, IM-1405 A). 상태는 서버가 하나로 정해 준 값.
// 결재 탭은 결재할 권한이 있는 사람에게만 보인다. 결정은 내용을 보고 하도록 상세에서만 한다.
const KEYS = ["type", "displayStatus", "keyword", "from", "to", "page", "size"] as const;
const HEADS = ["정책 번호", "이름", "종류", "혜택", "발급 기간", "발급 / 한도", "예산", "상태", "등록"];
const STRONG = new Set(["APPROVAL_PENDING", "APPROVAL_REJECTED", "BUDGET_EXHAUSTED", "ISSUE_EXHAUSTED", "STOPPED"]);

export function DiscountPolicyListPage({ mode }: { mode: "all" | "approvals" }) {
  const { data: me } = useMe();
  const pending = mode === "approvals";
  const sf = useSearchForm(KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const sent = new URLSearchParams(query);
  if (pending) sent.set("approvalStatus", "PENDING");
  const { data, error, isFetching, isLoading, refetch, dataUpdatedAt } = useQuery({ queryKey: ["discountPolicies", sent.toString()], queryFn: () => fetchPolicies(sent), placeholderData: keepPreviousData });

  return (
    <>
      <div className={styles.countRow}>
        <h1 className={styles.title}>할인·쿠폰</h1>
        {can(me, "PRM_DISCOUNT_POLICY", "WRITE") && <Link to="/discounts/new" className={styles.search}>쿠폰 정책 등록</Link>}
      </div>
      <DiscountTabs />
      <form className={styles.filters} onSubmit={sf.submit(refetch)} aria-label="할인 정책 검색">
        <div className={styles.filterRow}>
          <SelectField label="종류" value={draft.type} onChange={(v) => set("type", v)} list={DISCOUNT_TYPE} empty="전체" />
          {!pending && <SelectField label="상태" value={draft.displayStatus} onChange={(v) => set("displayStatus", v)} list={DISCOUNT_STATUS} empty="전체" />}
          <label className={form.field}><span>번호나 이름</span><input className={form.control} value={draft.keyword} maxLength={100} onChange={(e) => set("keyword", e.target.value)} /></label>
          <label className={form.field}>
            <span>발급 기간이 걸치는 날</span>
            <span className={styles.range}>
              <input type="date" className={form.control} value={draft.from} onChange={(e) => set("from", e.target.value)} aria-label="시작일" />
              ~
              <input type="date" className={form.control} value={draft.to} onChange={(e) => set("to", e.target.value)} aria-label="종료일" />
            </span>
          </label>
          <div className={styles.buttons}>
            <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
            <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
          </div>
        </div>
      </form>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {(data || isLoading) && (
        <section aria-label="할인 정책 결과" aria-busy={isFetching}>
          {data && <p className={styles.count}>목록 <b>{num(data.totalCnt)}</b>건 <span>조회 {new Date(dataUpdatedAt).toLocaleTimeString("ko-KR", { hour12: false })}</span></p>}
          <div className={table.wrap} tabIndex={0} role="region" aria-label="할인 정책 목록">
            <table className={table.table}>
              <thead><tr>{HEADS.map((h) => <th key={h}>{h}</th>)}</tr></thead>
              <tbody>
                {!data && <LoadingRow cols={HEADS.length} />}
                {data?.items.length === 0 && <tr><td colSpan={HEADS.length} className={table.empty}>{pending ? "결재를 기다리는 정책이 없습니다." : "조건에 맞는 정책이 없습니다."}</td></tr>}
                {data?.items.map((p) => (
                  <tr key={p.discountPolicyNo}>
                    <td className={table.nowrap}><Link to={`/discounts/${p.discountPolicyNo}`}>{p.discountPolicyNo}</Link></td>
                    <td>{p.managementNm}<div className={styles.muted}>{p.customerDisplayNm}</div></td>
                    <td className={table.nowrap}>{label(DISCOUNT_TYPE, p.discountPolicyTypeCd)}</td>
                    <td>{benefitText(p)}</td>
                    <td className={table.nowrap}>{shortDateTime(p.policyStartAt)} ~<br />{shortDateTime(p.policyEndAt)}</td>
                    <td className={table.nowrap}>{issuedText(p)}</td>
                    <td className={table.nowrap}>{p.budgetAmt === null ? "정하지 않음" : won(p.budgetAmt)}</td>
                    <td className={table.nowrap}><span className={STRONG.has(p.displayStatusCd) ? table.badgeStrong : table.badge}>{label(DISCOUNT_STATUS, p.displayStatusCd)}</span></td>
                    <td className={table.nowrap}>{who(p.registeredByAdminUserId, p.registeredByAdminNm)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(x) => go({ page: String(x) })} onSize={(s) => go({ size: String(s), page: "" })} />}
        </section>
      )}
    </>
  );
}
