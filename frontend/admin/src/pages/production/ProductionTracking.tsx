import { useState } from "react";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Loading } from "../../components/ui/Loading";
import { SectionCard } from "../../components/ui/SectionCard";
import { CONFIRM_CHANNEL, FACTORY_INSPECTION_KIND, FACTORY_JUDGMENT, label, PRODUCTION_DELAY, PRODUCTION_STEP } from "../../config/codes";
import { errorText } from "../../lib/errors";
import { date, dateTime, daysAgo, num } from "../../lib/format";
import { asRecord, downloadConfirmation, downloadInspectionPhoto, fetchTracking } from "../../lib/production";
import { can, useMe } from "../../lib/session";
import { ConfirmDeliveryDialog, InspectionDialog, ScheduleDialog } from "./TrackingDialogs";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";
import table from "../../components/ui/Table.module.css";

// 발주 상세 안의 생산 진행: 공정 일정, 납기 확인, 공장 검품 (4차, 30번, IM-1593 A, 태그 트리 관리자화면_4차확장/02 4-9). 앞의 기록은 고치지 않고 다음 순번을 더한다
export function ProductionTracking({ orderNo }: { orderNo: string }) {
  const { data: me } = useMe();
  const [open, setOpen] = useState<"schedule" | "confirm" | "inspect" | null>(null);
  const [notice, setNotice] = useState("");
  const { data: t, error, isLoading, refetch } = useQuery({ queryKey: ["productionTracking", orderNo], queryFn: () => fetchTracking(orderNo) });
  const down = useMutation({ mutationFn: (f: () => Promise<unknown>) => f() });
  if (isLoading) return <SectionCard title="생산 진행"><Loading /></SectionCard>;
  if (!t) return <SectionCard title="생산 진행"><p className={form.alert} role="alert">{errorText(error)}</p><button type="button" className={styles.tool} onClick={() => void refetch()}>다시 시도</button></SectionCard>;
  const write = can(me, "SCM_PRODUCTION_QUALITY", "WRITE") && t.purchaseOrderStatusCd === "CONFIRMED";
  const plan = (id: number) => { const p = t.inboundPlans.find((x) => x.inboundPlanId === id); return p ? `${p.colorNm} / ${p.sizeCd}${p.inboundRoundSn > 1 ? ` ${p.inboundRoundSn}회` : ""}` : `#${id}`; };
  const show = (o: typeof open) => () => { setNotice(""); setOpen(o); };
  const close = { onClose: () => setOpen(null), onDone: (x: string) => { setOpen(null); setNotice(x); } };
  const today = daysAgo(0);
  return (
    <>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      {down.error && <p className={form.alert} role="alert">{errorText(down.error)}</p>}
      <SectionCard title="공정 일정" tools={write && <button type="button" className={styles.toolSmall} onClick={show("schedule")}>{t.schedule.length ? "진행 적기" : "일정 만들기"}</button>}>
        <div className={table.wrap} tabIndex={0} role="region" aria-label="공정 일정">
          <table className={table.table}>
            <thead><tr><th scope="col">단계</th><th scope="col">맡은 곳</th><th scope="col">예정일</th><th scope="col">실적일</th><th scope="col" className={table.num}>완료 수량</th><th scope="col">지연 까닭과 메모</th><th scope="col">마지막 확인</th></tr></thead>
            <tbody>{t.schedule.length === 0 ? <tr><td colSpan={7} className={table.empty}>공정 일정이 없습니다.</td></tr> : t.schedule.map((s) => (
              <tr key={s.productionScheduleId}>
                <th scope="row" className={table.nowrap}>{label(PRODUCTION_STEP, s.productionStepCd)}</th><td>{s.stepSupplierNm ?? "발주 협력사"}</td><td className={table.nowrap}>{date(s.plannedDt)}{!s.actualDt && date(s.plannedDt) < today && <> <span className={table.badgeStrong}>지남</span></>}{date(s.initialPlannedDt) !== date(s.plannedDt) && <><br /><span className={styles.muted}>처음 {date(s.initialPlannedDt)}</span></>}</td>
                <td className={table.nowrap}>{date(s.actualDt)}</td><td className={table.num}>{s.completedQty == null ? "-" : num(s.completedQty)}</td><td>{[s.delayReasonCd && label(PRODUCTION_DELAY, s.delayReasonCd), s.memoCn].filter(Boolean).join(", ") || "-"}</td><td className={table.nowrap}>{dateTime(s.lastCheckedAt)}<br /><span className={styles.muted}>{s.checkedByAdminNm}</span></td>
              </tr>
            ))}</tbody>
          </table>
        </div>
        <p className={form.small}>공정의 예정일을 바꿔도 발주의 납기와 입고 예정일은 바뀌지 않습니다.</p>
      </SectionCard>
      <SectionCard title="납기 확인" tools={write && <button type="button" className={styles.toolSmall} onClick={show("confirm")}>납기 확인 적기</button>}>
        <div className={table.wrap} tabIndex={0} role="region" aria-label="납기 확인">
          <table className={table.table}>
            <thead><tr><th scope="col">물건</th><th scope="col">확인</th><th scope="col">확답한 날</th><th scope="col" className={table.num}>수량</th><th scope="col">지연 까닭</th><th scope="col">다음 확인일</th><th scope="col">증빙</th></tr></thead>
            <tbody>{t.confirmations.length === 0 ? <tr><td colSpan={7} className={table.empty}>납기를 확인한 기록이 없습니다.</td></tr> : t.confirmations.map((c) => (
              <tr key={c.deliveryConfirmationId}>
                <th scope="row">{plan(c.inboundPlanId)} <span className={styles.muted}>{c.confirmationSn}번째</span></th><td>{dateTime(c.confirmedAt)}<br /><span className={styles.muted}>{label(CONFIRM_CHANNEL, c.confirmationChannelCd)}, {c.confirmedByAdminNm ?? "-"}</span></td>
                <td className={table.nowrap}>{date(c.previousDueDt)} → {date(c.confirmedDueDt)}<br /><span className={styles.muted}>{c.planAppliedAt ? "입고 예정일도 바꿈" : "기록만 남김"}</span></td><td className={table.num}>{c.confirmedQty == null ? "남은 전부" : num(c.confirmedQty)}</td><td>{[c.delayReasonCd && label(PRODUCTION_DELAY, c.delayReasonCd), c.delayReasonCn].filter(Boolean).join(", ") || "-"}</td><td className={table.nowrap}>{date(c.nextCheckDt)}</td>
                <td>{c.evidenceFileYn === "Y" ? <button type="button" className={styles.toolSmall} disabled={down.isPending} aria-label={`${plan(c.inboundPlanId)} ${c.confirmationSn}번째 증빙 받기`} onClick={() => down.mutate(() => downloadConfirmation(orderNo, c.deliveryConfirmationId))}>받기</button> : "-"}</td>
              </tr>
            ))}</tbody>
          </table>
        </div>
      </SectionCard>
      <SectionCard title="공장 검품" tools={write && <button type="button" className={styles.toolSmall} onClick={show("inspect")}>검품 적기</button>}>
        <div className={table.wrap} tabIndex={0} role="region" aria-label="공장 검품">
          <table className={table.table}>
            <thead><tr><th scope="col">순번</th><th scope="col">일시와 장소</th><th scope="col">검사한 사람</th><th scope="col" className={table.num}>불량 / 검사</th><th scope="col">판정</th><th scope="col">불량 유형과 메모</th><th scope="col">사진</th></tr></thead>
            <tbody>{t.inspections.length === 0 ? <tr><td colSpan={7} className={table.empty}>공장 검품 기록이 없습니다.</td></tr> : t.inspections.map((i) => (
              <tr key={i.factoryInspectionId}>
                <th scope="row" className={table.nowrap}>{i.inspectionSn}번 {label(FACTORY_INSPECTION_KIND, i.factoryInspectionKindCd)}</th><td>{dateTime(i.inspectedAt)}<br /><span className={styles.muted}>{i.inspectionPlaceCn ?? ""}</span></td><td>{i.inspectorNm ?? "-"}{i.inspectorTypeCd === "AGENCY" && " (검사 업체)"}</td><td className={table.num}>{num(i.defectQty)} / {num(i.sampleQty)}{i.aqlLevelVal && <><br /><span className={styles.muted}>AQL {i.aqlLevelVal}</span></>}</td>
                <td className={table.nowrap}><span className={i.factoryInspectionJudgmentCd === "FAILED" ? table.badgeStrong : table.badge}>{label(FACTORY_JUDGMENT, i.factoryInspectionJudgmentCd)}</span></td><td>{[...Object.entries(asRecord(i.defectTypeJson)).map(([k, n]) => `${k} ${String(n)}`), i.memoCn].filter(Boolean).join(", ") || "-"}</td>
                <td>{i.photoCnt === 0 ? "-" : Array.from({ length: i.photoCnt }, (_, sn) => <button key={sn} type="button" className={styles.toolSmall} disabled={down.isPending} aria-label={`${i.inspectionSn}번 검품 사진 ${sn + 1} 받기`} onClick={() => down.mutate(() => downloadInspectionPhoto(orderNo, i.factoryInspectionId, sn))}>{sn + 1}</button>)}</td>
              </tr>
            ))}</tbody>
          </table>
        </div>
      </SectionCard>
      {open === "schedule" ? <ScheduleDialog t={t} {...close} /> : open === "confirm" ? <ConfirmDeliveryDialog t={t} {...close} /> : open && <InspectionDialog t={t} {...close} />}
    </>
  );
}
