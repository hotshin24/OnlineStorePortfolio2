import { useState } from "react";
import { Link, useLocation, useParams } from "react-router";
import { useQuery } from "@tanstack/react-query";
import { InfoList } from "../../components/ui/InfoList";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { label, PRODUCTION_PLAN_STATUS, PURCHASE_ORDER_STATUS } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, dateTime, num } from "../../lib/format";
import { asRecord, fetchPlan } from "../../lib/production";
import { ActionButtons } from "../purchase-orders/PurchaseOrderDetailPage";
import { PlanFormDialog, PlanStepDialog } from "./PlanDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 생산 계획 하나 (4차, 30번, 태그 트리 관리자화면_4차확장/02 4-3). 할 수 있는 일과 막힌 까닭은 서버 actions
const COLUMN: Record<string, string> = { PLANNED_QTY: "계획 수량", TARGET_INBOUND_DT: "목표 입고일" };

export function PlanDetailPage() {
  const id = useParams().planId!;
  const [open, setOpen] = useState<"edit" | "approve" | "close" | "cancel" | null>(null);
  const [notice, setNotice] = useState((useLocation().state as { notice?: string } | null)?.notice ?? "");
  const { data: p, error, isLoading, refetch } = useQuery({ queryKey: ["productionPlan", id], queryFn: () => fetchPlan(id) });
  const back = <Link className={styles.back} to="/production-plans">생산 계획 목록</Link>;
  if (isLoading) return <Loading />;
  if (!p) return <>{back}<p className={form.alert} role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></>;
  const show = (o: typeof open) => () => { setNotice(""); setOpen(o); };
  const close = { onClose: () => setOpen(null), onDone: (t: string) => { setOpen(null); setNotice(t); } };
  return (
    <>
      {back}
      <h1 className={styles.title}>{p.styleNm} {p.productionRoundSn}차 <span className={table.badge}>{label(PRODUCTION_PLAN_STATUS, p.productionPlanStatusCd)}</span></h1>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {error && <p className={form.alert} role="alert">{errorText(error)} 아래는 앞서 읽은 내용입니다.</p>}
      {p.productionPlanStatusCd === "DRAFT" && p.initialPlannedQty != null && <p className={form.alert}>승인한 뒤 바뀌어 다시 승인을 받아야 합니다.</p>}
      <ActionButtons actions={p.actions} list={[["approve", "승인", show("approve")], ["edit", "고치기", show("edit")], ["close", "끝내기", show("close")], ["cancel", "계획 취소", show("cancel")]]} />
      <SectionCard title="계획">
        <InfoList rows={[
          ["품번", <>{p.styleNo} <Link className={form.textLink} to={`/target-costs?styleNo=${encodeURIComponent(p.styleNo)}`}>목표 원가 보기</Link></>], ["시즌", p.seasonCd], ["계획 수량", `${num(p.plannedQty)}장`], ["목표 입고일", date(p.targetInboundDt)],
          ["처음 승인한 값", p.initialPlannedQty == null ? "아직 승인 전" : `${num(p.initialPlannedQty)}장, ${date(p.initialTargetInboundDt)}`], ["리오더", p.reorderYn === "Y" ? (p.reorderDeadlinePassedYn === "Y" ? "리오더 (요청 마감일이 지난 뒤 작성)" : "리오더") : "아님"],
          ["사유", p.planReasonCn ?? "-"], ["담당", p.responsibleAdminNm], ["승인", p.approvedByAdminNm ? `${p.approvedByAdminNm}, ${dateTime(p.approvedAt)}` : "-"],
        ]} />
      </SectionCard>
      <SectionCard title="발주와 입고">
        <p>계획 {num(p.plannedQty)}장, 확정한 발주 {num(p.orderedQty)}장, 입고 {num(p.receivedQty)}장 {p.orderedQty > p.plannedQty && <span className={table.badgeStrong}>계획보다 많이 발주함</span>}</p>
        <div className={table.wrap} tabIndex={0} role="region" aria-label="이 계획의 발주">
          <table className={table.table}>
            <thead><tr><th scope="col">발주 번호</th><th scope="col">협력사</th><th scope="col">상태</th><th scope="col" className={table.num}>수량</th><th scope="col" className={table.num}>입고</th></tr></thead>
            <tbody>{p.orders.length === 0 ? <tr><td colSpan={5} className={table.empty}>이 계획의 발주가 없습니다.</td></tr> : p.orders.map((o) => <tr key={o.purchaseOrderNo}><th scope="row" className={table.nowrap}><Link to={`/purchase-orders/${o.purchaseOrderNo}`}>{o.purchaseOrderNo}</Link></th><td>{o.supplierNm}</td><td className={table.nowrap}>{label(PURCHASE_ORDER_STATUS, o.purchaseOrderStatusCd)}</td><td className={table.num}>{num(o.orderQty)}</td><td className={table.num}>{num(o.receivedQty)}</td></tr>)}</tbody>
          </table>
        </div>
      </SectionCard>
      <SectionCard title="바뀐 기록">
        <div className={table.wrap} tabIndex={0} role="region" aria-label="바뀐 기록">
          <table className={table.table}>
            <thead><tr><th scope="col">일시</th><th scope="col">바뀐 값</th><th scope="col">까닭</th><th scope="col">고친 사람</th></tr></thead>
            <tbody>{p.changes.length === 0 ? <tr><td colSpan={4} className={table.empty}>수량과 날짜를 고친 적이 없습니다.</td></tr> : p.changes.map((c, i) => {
              const a = asRecord(c.beforeValueJson), b = asRecord(c.afterValueJson);
              return <tr key={i}><td className={table.nowrap}>{dateTime(c.loggedAt)}</td><td>{Object.keys(b).map((k) => <div key={k}>{COLUMN[k] ?? k} {String(a[k] ?? "-")} → {String(b[k] ?? "-")}</div>)}</td><td>{c.changeReasonCn ?? "-"}</td><td className={table.nowrap}>{c.adminNm ?? "-"}</td></tr>;
            })}</tbody>
          </table>
        </div>
      </SectionCard>
      {open === "edit" ? <PlanFormDialog p={p} {...close} /> : open && <PlanStepDialog p={p} step={open} {...close} />}
    </>
  );
}
