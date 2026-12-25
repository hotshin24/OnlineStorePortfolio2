import { useState } from "react";
import { useSearchParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { SelectField } from "../../components/ui/DialogParts";
import { LoadingRow } from "../../components/ui/Loading";
import { errorText } from "../../lib/errors";
import { date, num, won } from "../../lib/format";
import { fetchSeasonPlans, type SeasonPlan } from "../../lib/production";
import { can, useMe } from "../../lib/session";
import { SeasonApproveDialog, SeasonFormDialog } from "./PlanDialogs";
import { useMasters } from "../../lib/productionOptions";
import { PlanTabs } from "./PlanParts";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 시즌 계획 (4차, 30번, 태그 트리 관리자화면_4차확장/02 4-4). 예산을 넘어도 발주는 막히지 않는다
const COLS = 8;

export function SeasonPlanPage() {
  const { data: me } = useMe();
  const o = useMasters();
  const [q, setQ] = useSearchParams();
  const season = q.get("seasonId") ?? "";
  const [open, setOpen] = useState<{ k: "new" } | { k: "edit" | "approve"; p: SeasonPlan } | null>(null);
  const [notice, setNotice] = useState("");
  const { data, error, isLoading, refetch } = useQuery({ queryKey: ["seasonPlans", season], queryFn: () => fetchSeasonPlans(season) });
  const write = can(me, "SCM_PURCHASE_ORDER", "WRITE"), approve = can(me, "SCM_PURCHASE_ORDER", "APPROVE");
  const show = (x: typeof open) => () => { setNotice(""); setOpen(x); };
  const close = { onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  return (
    <>
      <h1 className={styles.title}>시즌 계획</h1>
      <PlanTabs />
      {!o.note && <div className={styles.filters}><SelectField label="시즌" value={season} onChange={(v) => setQ(v ? { seasonId: v } : {}, { replace: true })} empty="전체" list={o.seasons} /></div>}
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && data && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 목록입니다.</p>}
      {write && <div className={styles.buttons}><button type="button" className={styles.tool} onClick={show({ k: "new" })}>시즌 계획 작성</button></div>}
      <div className={table.wrap} tabIndex={0} role="region" aria-label="브랜드별 시즌 계획">
        <table className={table.table}>
          <thead><tr><th scope="col">시즌과 브랜드</th><th scope="col" className={table.num}>매입 예산</th><th scope="col" className={table.num}>확정한 원화 발주</th><th scope="col">계획</th><th scope="col">목표일</th><th scope="col">담당</th><th scope="col">승인</th><th scope="col">처리</th></tr></thead>
          <tbody>
            {isLoading ? <LoadingRow cols={COLS} /> : !data ? <tr><td colSpan={COLS} className={table.empty}><p role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></td></tr>
              : data.length === 0 ? <tr><td colSpan={COLS} className={table.empty}>시즌 계획이 없습니다.</td></tr> : data.map((p) => {
                const name = `${p.seasonCd} ${p.brandNm}`, mine = p.responsibleAdminUserId === me?.adminUserId;
                return (
                  <tr key={p.seasonPlanId}>
                    <th scope="row">{name}</th><td className={table.num}>{won(p.purchaseBudgetAmt)}</td><td className={table.num}>{won(p.orderedKrwAmt)}{p.overBudget && <><br /><span className={table.badgeStrong}>예산 초과</span></>}</td><td className={table.nowrap}>스타일 {p.plannedStyleCnt == null ? "-" : num(p.plannedStyleCnt)}<br />수량 {p.plannedProductionQty == null ? "-" : num(p.plannedProductionQty)}</td>
                    <td className={table.nowrap}>디자인 확정 {date(p.designFreezeTargetDt)}<br />첫 입고 {date(p.firstInboundTargetDt)}<br />리오더 마감 {date(p.reorderRequestDeadlineDt)}</td><td className={table.nowrap}>{p.responsibleAdminNm}</td><td className={table.nowrap}>{p.approvedAt ? <>{p.approvedByAdminNm}<br /><span className={styles.muted}>{date(p.approvedAt)}</span></> : <span className={table.badge}>승인 전</span>}</td>
                    <td>
                      {write && <button type="button" className={styles.toolSmall} aria-label={`${name} 고치기`} onClick={show({ k: "edit", p })}>고치기</button>}
                      {approve && !p.approvedAt && <button type="button" className={styles.toolSmall} disabled={mine} aria-label={`${name} 승인`} onClick={show({ k: "approve", p })}>승인</button>}
                      {approve && !p.approvedAt && mine && <p className={form.small}>마지막으로 고친 사람은 승인할 수 없습니다.</p>}
                      {!write && !approve && "-"}
                    </td>
                  </tr>
                );
              })}
          </tbody>
        </table>
      </div>
      <p className={form.small}>예산을 넘어도 발주는 막히지 않습니다. 승인하지 않은 예산은 견주지 않고, 외화 발주는 이 합계에 들어 있지 않습니다.</p>
      {open?.k === "new" ? <SeasonFormDialog {...close} /> : open?.k === "edit" ? <SeasonFormDialog p={open.p} {...close} /> : open?.k === "approve" && <SeasonApproveDialog p={open.p} {...close} />}
    </>
  );
}
