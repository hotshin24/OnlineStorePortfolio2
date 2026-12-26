import { Link } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { LOST_CLAIM_STAGE, label } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, num } from "../../lib/format";
import { fetchLostClaims } from "../../lib/lostClaims";
import { useSearchForm } from "../../lib/useSearchForm";
import { ShipmentTabs } from "../shipments/ShipmentTabs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";
import own from "./Pickups.module.css";

const KEYS = ["stage", "page", "size"] as const;
const VIEWS: [string, string][] = [["", "모두"], ...LOST_CLAIM_STAGE.map(([c, t]): [string, string] => [c, t])];

/** 오지 않은 반품 상품의 심사 목록 (태그 트리 16-1). 목표일을 넘긴 것이 맨 위인 차례는 서버가 준 그대로 */
export function LostClaimPage() {
  const { query, go } = useSearchForm(KEYS, () => ({}));
  const stage = query.get("stage") ?? "";
  const { data, error, isFetching } = useQuery({ queryKey: ["lostClaims", query.toString()], queryFn: () => fetchLostClaims(query), placeholderData: keepPreviousData });
  return (
    <>
      <h1 className={styles.title}>오지 않은 상품 심사</h1>
      <ShipmentTabs />
      <p className={styles.lead}>고객은 보냈다고 하는데 창고에 오지 않은 반품 상품입니다. 목표일은 회사가 정한 날입니다. 지나도 저절로 거절되지 않으니 심사해 주세요.</p>
      <div className={own.views} role="group" aria-label="보기">
        {VIEWS.map(([c, t]) => <button key={c} type="button" className={own.view} aria-pressed={stage === c} onClick={() => go({ stage: c, page: "" })}>{t}</button>)}
      </div>
      {error && <p className={form.alert} role="alert">{errorText(error)}</p>}
      {!(error && !data) && (
        <section aria-label="오지 않은 상품 심사 결과" aria-busy={isFetching}>
          {data && <div className={styles.countRow}><p className={styles.count}>목록 <b>{num(data.totalCnt)}</b>건 <span>목표일이 지난 것부터</span></p></div>}
          <div className={table.wrap} tabIndex={0} role="region" aria-label="오지 않은 상품 심사 표">
            <table className={table.table} aria-label="오지 않은 상품 심사 목록">
              <thead><tr><th>심사 목표일</th><th>상품</th><th className={table.num}>오지 않은 수량</th><th>단계</th><th>반품 신청 / 주문번호</th><th>회수</th></tr></thead>
              <tbody>
                {!data && <LoadingRow cols={6} />}
                {data?.items.length === 0 && <tr><td colSpan={6} className={table.empty}>조건에 맞는 심사가 없습니다.</td></tr>}
                {data?.items.map((r) => (
                  <tr key={String(r.CLAIM_ITEM_ID)}>
                    <td className={table.nowrap}>{date(r.TARGET_DT)} {r.OVERDUE_YN === "Y" && <span className={table.badgeStrong}>지남</span>}</td>
                    <td><Link to={`/lost-claims/${r.CLAIM_ITEM_ID}`}>{String(r.ITEM_NM ?? "상품")}</Link></td>
                    <td className={table.num}>{num(r.MISSING_QTY)}</td>
                    <td className={table.nowrap}><span className={table.badge}>{label(LOST_CLAIM_STAGE, r.STAGE)}</span></td>
                    <td className={table.nowrap}>{String(r.CLAIM_NO)}<div className={styles.muted}>{String(r.ORDER_NO)}</div></td>
                    <td className={table.nowrap}><Link to={`/pickups/${r.PICKUP_REQUEST_ID}`}>#{String(r.PICKUP_REQUEST_ID)}</Link></td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(s) => go({ size: String(s), page: "" })} />}
        </section>
      )}
    </>
  );
}
