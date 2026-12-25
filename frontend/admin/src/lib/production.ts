import { adminCall, adminDownload } from "./api";
import type { Actions } from "./purchaseOrders";
import { useSafeAction } from "./useSafeAction";

// 생산 계획, 시즌 계획, 목표 원가와 생산 진행 (4차, 30번, IM-1593 A, 태그 트리 관리자화면_4차확장/02. 서버 28번 AdminProductionPlanController·AdminProductionQualityController).
type Opt<T> = T | null;
export type PlanRow = {
  productionPlanId: number; styleNo: string; styleNm: string; productionRoundSn: number; seasonCd: string; productionPlanStatusCd: string; plannedQty: number; targetInboundDt: string; /** 처음 승인한 값. 승인 전이면 없다 */ initialPlannedQty?: Opt<number>; initialTargetInboundDt?: Opt<string>;
  reorderYn: string; reorderDeadlinePassedYn: string; planReasonCn?: Opt<string>; responsibleAdminUserId: number; responsibleAdminNm: string; approvedByAdminNm?: Opt<string>; approvedAt?: Opt<string>; rowVer: number; orderedQty: number; receivedQty: number;
};
export type PlanDetail = PlanRow & {
  orders: { purchaseOrderNo: string; purchaseOrderStatusCd: string; supplierNm: string; orderQty: number; receivedQty: number }[];
  changes: { loggedAt: string; beforeValueJson: unknown; afterValueJson: unknown; changeReasonCn?: Opt<string>; adminNm?: Opt<string> }[]; actions: Actions;
};
export type PlanForm = { plannedQty: number; targetInboundDt: string; reorder: Opt<boolean>; planReasonCn: Opt<string> };
export type SeasonPlan = {
  seasonPlanId: number; seasonId: number; seasonCd: string; brandId: number; brandNm: string; purchaseBudgetAmt: number; plannedStyleCnt?: Opt<number>; plannedProductionQty?: Opt<number>; designFreezeTargetDt?: Opt<string>; firstInboundTargetDt?: Opt<string>; reorderRequestDeadlineDt?: Opt<string>;
  responsibleAdminUserId: number; responsibleAdminNm: string; approvedByAdminNm?: Opt<string>; approvedAt?: Opt<string>; rowVer: number; orderedKrwAmt: number; overBudget: boolean;
};
export type SeasonForm = { purchaseBudgetAmt: number; plannedStyleCnt: Opt<number>; plannedProductionQty: Opt<number>; designFreezeTargetDt: Opt<string>; firstInboundTargetDt: Opt<string>; reorderRequestDeadlineDt: Opt<string> };
export type TargetCost = {
  styleTargetCostId: number; costVer: number; productionMethodCd: string; versionReasonCn: string; targetSalePriceAmt: number; fabricCostAmt: number; trimCostAmt: number; laborCostAmt: number; expectedLandedCostAmt: number; otherCostAmt: number; targetCostAmt: number; memoCn?: Opt<string>;
  requestedByAdminUserId: number; requestedByAdminNm: string; approvedByAdminNm?: Opt<string>; approvedAt?: Opt<string>; createdAt: string;
};
export type CostForm = Pick<TargetCost, "productionMethodCd" | "versionReasonCn" | "targetSalePriceAmt" | "fabricCostAmt" | "trimCostAmt" | "laborCostAmt" | "expectedLandedCostAmt" | "otherCostAmt"> & { memoCn: Opt<string> };

const A = "/api/admin", enc = encodeURIComponent;
const send = <T>(path: string, body: unknown, method = "POST"): Promise<T> => adminCall(`${A}${path}`, { method, body: JSON.stringify(body) });
export const PLAN_KEYS = ["styleNo", "seasonId", "status", "waitingForMe", "page", "size"] as const;
export const fetchPlans = (q: URLSearchParams): Promise<{ page: number; size: number; totalCnt: number; items: PlanRow[] }> => adminCall(`${A}/production-plans?${q}`);
export const fetchPlan = (id: string): Promise<PlanDetail> => adminCall(`${A}/production-plans/${id}`);
export const createPlan = (styleNo: string, plan: PlanForm) => send<PlanDetail>("/production-plans", { styleNo, plan });
export const editPlan = (p: PlanDetail, plan: PlanForm, reason: Opt<string>) => send<PlanDetail>(`/production-plans/${p.productionPlanId}`, { rowVer: p.rowVer, plan, reason }, "PUT");
export const planStep = (p: PlanDetail, step: "approve" | "close" | "cancel", reason?: string) => send<PlanDetail>(`/production-plans/${p.productionPlanId}/${step}`, { rowVer: p.rowVer, ...(reason === undefined ? {} : { reason }) });
export const fetchSeasonPlans = (seasonId: string): Promise<SeasonPlan[]> => adminCall(`${A}/season-plans${seasonId ? `?seasonId=${seasonId}` : ""}`);
export const createSeasonPlan = (seasonId: number, brandId: number, plan: SeasonForm) => send<unknown>("/season-plans", { seasonId, brandId, plan });
export const editSeasonPlan = (p: SeasonPlan, plan: SeasonForm, reason: Opt<string>) => send<void>(`/season-plans/${p.seasonPlanId}`, { rowVer: p.rowVer, plan, reason }, "PUT");
export const approveSeasonPlan = (p: SeasonPlan) => send<void>(`/season-plans/${p.seasonPlanId}/approve`, { rowVer: p.rowVer });
export const fetchTargetCosts = (styleNo: string): Promise<TargetCost[]> => adminCall(`${A}/styles/${enc(styleNo)}/target-costs`);
export const createTargetCost = (styleNo: string, b: CostForm) => send<unknown>(`/styles/${enc(styleNo)}/target-costs`, b);
export const approveTargetCost = (id: number) => send<void>(`/target-costs/${id}/approve`, {});

// 생산 진행: 납기 확인, 공정 일정, 공장 검품 (메뉴 SCM_PRODUCTION_QUALITY)
export type Overdue = { purchaseOrderNo: string; supplierNm: string; styleNm?: Opt<string>; dueDt: string; lateStepPlannedDt?: Opt<string>; missedCheckDt?: Opt<string> };
export type TrackPlan = { inboundPlanId: number; inboundRoundSn: number; inboundPlanStatusCd: string; skuNo: string; sizeCd: string; colorNm: string; plannedQty: number; receivedQty: number; initialPlannedDt: string; plannedDt: string; nextCheckDt?: Opt<string> };
export type Confirmation = {
  deliveryConfirmationId: number; inboundPlanId: number; confirmationSn: number; confirmedAt: string; confirmedDueDt: string; previousDueDt: string; /** 비어 있으면 남은 전부 */ confirmedQty?: Opt<number>; delayReasonCd?: Opt<string>; delayReasonCn?: Opt<string>; nextCheckDt?: Opt<string>;
  confirmationChannelCd: string; evidenceFileYn: string; /** 입고 예정일까지 바꾼 때 */ planAppliedAt?: Opt<string>; confirmedByAdminNm?: Opt<string>;
};
export type Step = { productionScheduleId: number; productionStepCd: string; stepSupplierVendorId?: Opt<number>; stepSupplierNm?: Opt<string>; plannedDt: string; initialPlannedDt: string; actualDt?: Opt<string>; completedQty?: Opt<number>; delayReasonCd?: Opt<string>; lastCheckedAt?: Opt<string>; checkedByAdminNm?: Opt<string>; memoCn?: Opt<string> };
export type Inspection = { factoryInspectionId: number; inspectionSn: number; factoryInspectionKindCd: string; inspectedAt: string; inspectionPlaceCn?: Opt<string>; inspectorTypeCd: string; inspectorNm?: Opt<string>; aqlLevelVal?: Opt<string>; sampleQty: number; defectQty: number; factoryInspectionJudgmentCd: string; defectTypeJson?: unknown; photoCnt: number; memoCn?: Opt<string> };
export type Tracking = { purchaseOrderNo: string; purchaseOrderStatusCd: string; inboundPlans: TrackPlan[]; confirmations: Confirmation[]; schedule: Step[]; scheduleVer: Opt<number>; defaultSteps: string[]; inspections: Inspection[] };
export type ConfirmForm = { inboundPlanId: number; confirmedAt: string; confirmedDueDt: string; confirmedQty: Opt<number>; delayReasonCd: Opt<string>; delayReasonCn: Opt<string>; nextCheckDt: Opt<string>; confirmationChannelCd: string };
export type StepForm = { productionStepCd: string; stepSupplierVendorId: Opt<number>; plannedDt: string; actualDt: Opt<string>; completedQty: Opt<number>; delayReasonCd: Opt<string>; memoCn: Opt<string> };
export type InspectForm = { kindCd: string; inspectedAt: string; placeCn: Opt<string>; inspectionAgencyVendorId: Opt<number>; aqlLevelVal: Opt<string>; sampleQty: number; defectQty: number; judgmentCd: string; defectTypes: Record<string, number>; memoCn: Opt<string> };
const T = `${A}/production-tracking`;
const part = (name: string, body: unknown) => { const f = new FormData(); f.append(name, new Blob([JSON.stringify(body)], { type: "application/json" })); return f; };
export const fetchOverdue = (): Promise<Overdue[]> => adminCall(`${T}/overdue`);
export const fetchTracking = (no: string): Promise<Tracking> => adminCall(`${T}/${enc(no)}`);
export const confirmDelivery = (no: string, b: ConfirmForm, file: File | null) => { const f = part("confirmation", b); if (file) f.append("evidence", file); return adminCall<Tracking>(`${T}/${enc(no)}/delivery-confirmations`, { method: "POST", body: f }); };
export const downloadConfirmation = (no: string, id: number) => adminDownload(`${T}/${enc(no)}/delivery-confirmations/${id}/evidence`);
export const saveSchedule = (no: string, scheduleVer: Opt<number>, steps: StepForm[]) => adminCall<Tracking>(`${T}/${enc(no)}/schedule`, { method: "PUT", body: JSON.stringify({ scheduleVer, steps }) });
export const addInspection = (no: string, b: InspectForm, photos: File[]) => { const f = part("inspection", b); photos.forEach((p) => f.append("photos", p)); return adminCall<Tracking>(`${T}/${enc(no)}/factory-inspections`, { method: "POST", body: f }); };
export const downloadInspectionPhoto = (no: string, id: number, sn: number) => adminDownload(`${T}/${enc(no)}/factory-inspections/${id}/photos/${sn}`);

// 기준 견본
export type Swatch = {
  colorSwatchId: number; swatchNo: string; colorId: number; colorCd: string; colorNm: string; colorStandardVer: number; currentStandardVer: number; madeDt?: Opt<string>; lastVerifiedDt?: Opt<string>; nextVerificationDueDt?: Opt<string>; swatchStatusCd: string; storageLocationDesc?: Opt<string>;
  lentVendorId?: Opt<number>; lentVendorNm?: Opt<string>; lentAt?: Opt<string>; returnDueDt?: Opt<string>; disposedAt?: Opt<string>; disposalReasonCn?: Opt<string>;
};
export const fetchSwatches = (q: URLSearchParams): Promise<Swatch[]> => adminCall(`${A}/color-swatches?${q}`);
export const createSwatch = (b: { swatchNo: string; colorId: number; madeDt: Opt<string>; lastVerifiedDt: Opt<string>; nextVerificationDueDt: Opt<string>; storageLocationDesc: string }) => send<unknown>("/color-swatches", b);
export const swatchStep = (w: Swatch, step: "lend" | "return" | "dispose" | "verification", b: Record<string, unknown>) => send<void>(`/color-swatches/${w.colorSwatchId}/${step}`, step === "verification" ? b : { seenStatusCd: w.swatchStatusCd, ...b });

/** JSON 칸은 글자로도 객체로도 올 수 있다 */
export const asRecord = (v: unknown): Record<string, unknown> => { try { const x: unknown = typeof v === "string" ? JSON.parse(v) : v; return x && typeof x === "object" ? (x as Record<string, unknown>) : {}; } catch { return {}; } };
export const useProductionAction = <V, R = unknown>(fn: (v: V) => Promise<R>, onDone: (r: R) => void) => useSafeAction(["productionPlans", "productionPlan", "seasonPlans", "targetCosts", "productionOverdue", "productionTracking", "colorSwatches", "purchaseOrder"], fn, onDone);
