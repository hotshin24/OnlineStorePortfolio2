import { useState } from "react";
import { Link, useNavigate } from "react-router";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { Pagination } from "../../components/ui/Pagination";
import { label, PRODUCTION_PLAN_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, num } from "../../lib/format";
import { fetchPlans, PLAN_KEYS } from "../../lib/production";
import { can, useMe } from "../../lib/session";
import { useSearchForm } from "../../lib/useSearchForm";
import { PlanFormDialog } from "./PlanDialogs";
import { useMasters } from "../../lib/productionOptions";
import { PlanTabs } from "./PlanParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 생산 계획 목록 (4차, 30번, 태그 트리 관리자화면_4차확장/02 4-2)
const COLS = 8;

export function PlanListPage() {
  const { data: me } = useMe();
  const navigate = useNavigate();
  const o = useMasters();
  const sf = useSearchForm(PLAN_KEYS, () => ({}));
  const { draft, query, set, go } = sf;
  const [open, setOpen] = useState(false);
  const { data, error, isFetching, isLoading, refetch } = useQuery({ queryKey: ["productionPlans", query.toString()], queryFn: () => fetchPlans(query), placeholderData: keepPreviousData });
  return (
    <>
      <h1 className={styles.title}>생산 계획</h1>
      <PlanTabs />
      <form className={styles.filters} aria-label="생산 계획 검색" onSubmit={sf.submit(refetch)}>
        <label className={form.field}><span>품번</span><input className={form.control} maxLength={20} value={draft.styleNo} onChange={(e) => set("styleNo", e.target.value.toUpperCase())} /></label>
        {!o.note && <SelectField label="시즌" value={draft.seasonId} onChange={(v) => set("seasonId", v)} empty="전체" list={o.seasons} />}
        <SelectField label="상태" value={draft.status} onChange={(v) => set("status", v)} empty="끝나지 않은 것" list={[["ALL", "전체"], ...PRODUCTION_PLAN_STATUS]} />
        {can(me, "SCM_PURCHASE_ORDER", "APPROVE") && <label className={form.check}><input type="checkbox" checked={draft.waitingForMe === "true"} onChange={(e) => set("waitingForMe", e.target.checked ? "true" : "")} />내가 승인할 것만</label>}
        <div className={styles.buttons}>
          <button type="submit" className={styles.search} disabled={isFetching}>{isFetching ? "검색 중…" : "검색"}</button>
          <button type="button" className={styles.reset} onClick={sf.reset}>초기화</button>
        </div>
      </form>
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      <div className={styles.buttons}>
        <p className={styles.count} role="status">{data && <>목록 <span>{num(data.totalCnt)}</span>건</>}</p>
        {can(me, "SCM_PURCHASE_ORDER", "WRITE") && <button type="button" className={styles.tool} onClick={() => setOpen(true)}>계획 작성</button>}
      </div>
      <div className={table.wrap} tabIndex={0} role="region" aria-label="생산 계획 목록">
        <table className={table.table}>
          <thead><tr><th scope="col">상품</th><th scope="col">차수</th><th scope="col">시즌</th><th scope="col" className={table.num}>계획 수량</th><th scope="col" className={table.num}>발주 / 입고</th><th scope="col">목표 입고일</th><th scope="col">상태</th><th scope="col">담당</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? <tr><td colSpan={COLS} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
              : data.items.length === 0 ? <tr><td colSpan={COLS} className={table.empty}>조건에 맞는 생산 계획이 없습니다.</td></tr> : data.items.map((p) => (
                <tr key={p.productionPlanId}>
                  <th scope="row"><Link to={`/production-plans/${p.productionPlanId}`}>{p.styleNm}</Link><br /><span className={styles.muted}>{p.styleNo}</span></th><td className={table.nowrap}>{p.productionRoundSn}차{p.reorderYn === "Y" && <> <span className={table.badge}>리오더</span></>}</td><td>{p.seasonCd}</td>
                  <td className={table.num}>{num(p.plannedQty)}{p.initialPlannedQty != null && p.initialPlannedQty !== p.plannedQty && <><br /><span className={styles.muted}>처음 {num(p.initialPlannedQty)}</span></>}</td><td className={table.num}>{num(p.orderedQty)} / {num(p.receivedQty)}</td>
                  <td className={table.nowrap}>{date(p.targetInboundDt)}{p.initialTargetInboundDt && date(p.initialTargetInboundDt) !== date(p.targetInboundDt) && <><br /><span className={styles.muted}>처음 {date(p.initialTargetInboundDt)}</span></>}</td><td className={table.nowrap}><span className={table.badge}>{label(PRODUCTION_PLAN_STATUS, p.productionPlanStatusCd)}</span></td><td className={table.nowrap}>{p.responsibleAdminNm}</td>
                </tr>
              ))}
          </tbody>
        </table>
      </div>
      {data && <Pagination page={data.page} size={data.size} total={data.totalCnt} onPage={(p) => go({ page: String(p) })} onSize={(n) => go({ size: String(n), page: "" })} />}
      {open && <PlanFormDialog onClose={() => setOpen(false)} onDone={(notice, id) => navigate(`/production-plans/${id}`, { state: { notice } })} />}
    </>
  );
}
