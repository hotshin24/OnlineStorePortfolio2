import { reasonHeaders, type AccessReason } from "./accessReason";
import { adminCall } from "./api";
import { toServerTime } from "./prices";
import { num, won } from "./format";
import { DISCOUNT_COST_BASIS, DISCOUNT_INCLUSION, DISCOUNT_TARGET_TYPE, label } from "../config/codes";
import { useSafeAction } from "./useSafeAction";

// 관리자 할인·쿠폰 API (22번, 서버 com.shop.admin.api.AdminDiscountPolicyController, 20번). 첫 범위는 쿠폰 3종 (IM-1407 A).
// 결재가 필요한지, 최대 비용, 상태, 할 수 있는 일은 모두 서버 값이다. 화면은 기준 금액을 모른다.

export type Policy = {
  discountPolicyNo: string; discountPolicyTypeCd: string; managementNm: string; customerDisplayNm: string; noticeDesc: string | null;
  benefitMethodCd: string; discountAmt: number | null; discountRt: number | null; maxDiscountAmt: number | null; minPurchaseAmt: number; policyStartAt: string; policyEndAt: string;
  gradeDiscountStackableYn: string; employeeDiscountStackableYn: string; approvalRequiredYn: string; approvalStatusCd: string | null; registeredByAdminUserId: number; registeredByAdminNm: string | null;
  useYn: string; stopReasonCd: string | null; stopDetailDesc: string | null; stoppedAt: string | null; issuedCouponRevokedYn: string; rowVer: number;
  newMemberJoinDayCnt: number | null; firstPurchaseOnlyYn: string; employeeExcludedYn: string; rejoinRestrictionAppliedYn: string;
  usagePeriodMethodCd: string; usageEndAt: string | null; usageDayCnt: number | null; defaultIssueMethodCd: string; publicCouponCd: string | null;
  maxIssueQty: number | null; issuedQty: number; perMemberIssueLimitQty: number | null; perMemberLimitPeriodCd: string | null; budgetAmt: number | null; budgetExhaustedAt: string | null; displayStatusCd: string;
};
export type PolicyTarget = {
  discountPolicyTargetId: number; targetTypeCd: string; inclusionTypeCd: string; styleId: number | null; styleColorId: number | null; categoryId: number | null; brandId: number | null; seasonId: number | null; gradeId: number | null;
  exclusionReasonCd: string | null; gradeCd: string | null; targetCode: string | null; targetNm: string | null;
};
export type Approval = {
  discountPolicyApprovalHistId: number; approvalRoundSn: number; approvalRequestTypeCd: string; approvalStatusCd: string; approvalTriggerCd: string;
  requestedByAdminUserId: number; requestedByAdminNm: string | null; requestedAt: string; requestReasonDesc: string; discountCostBasisCd: string; maxDiscountCostAmt: number | null;
  decidedByAdminUserId: number | null; decidedByAdminNm: string | null; decidedAt: string | null; rejectionReasonCd: string | null; decisionCommentDesc: string | null;
  /** 요청한 조건의 사본. 시작 뒤 변경은 승인할 때 이 조건으로 바뀐다 */
  policyEndAt?: string; budgetAmt?: number | null; targetJson?: string; ruleJson?: string;
};
export type PolicyAction = "update" | "change" | "revokeRequest" | "stop" | "stopAndRevoke" | "grant" | "approve" | "reject";
export type PolicyDetail = { policy: Policy; targets: PolicyTarget[]; approvals: Approval[]; availableCouponCnt: number; pendingTargets?: (TargetInput & { targetCode: string | null; targetNm: string | null; bundleGroupNm?: string | null })[]; actions: Partial<Record<PolicyAction, string | null>> };
export type PolicyPage = { page: number; size: number; totalCnt: number; items: Policy[] };
export type Checked = { approvalRequired: boolean; approvalTriggerCd: string | null; costBasisCd: string; maxDiscountCostAmt: number | null };
export type Granted = { memberNo: string; resultCd: string; memberCouponId: number | null };
export type TargetInput = { targetTypeCd: string; inclusionTypeCd: string; targetId: number; exclusionReasonCd: string | null };
export type PolicyInput = {
  typeCd: string; managementNm: string; customerDisplayNm: string; noticeDesc: string | null; benefitMethodCd: string; discountAmt: number | null; discountRt: number | null; maxDiscountAmt: number | null; minPurchaseAmt: number;
  startAt: string; endAt: string; gradeStackable: boolean; employeeStackable: boolean; newMemberJoinDayCnt: number | null; firstPurchaseOnly: boolean; employeeExcluded: boolean; rejoinRestrictionApplied: boolean;
  usagePeriodMethodCd: string; usageEndAt: string | null; usageDayCnt: number | null; issueMethodCd: string; publicCouponCd: string | null; maxIssueQty: number | null; perMemberLimitQty: number | null; perMemberLimitPeriodCd: string | null;
  budgetAmt: number | null; targets: TargetInput[]; requestReason: string | null;
};

const BASE = "/api/admin/discount-policies";
const at = (no: string, tail = "") => `${BASE}/${encodeURIComponent(no)}${tail}`;
const send = <T>(method: string, path: string, body: unknown): Promise<T> => adminCall(path, { method, body: JSON.stringify(body) });

export const fetchPolicies = (q: URLSearchParams): Promise<PolicyPage> => adminCall(`${BASE}?${q}`);
export const fetchPolicy = (no: string): Promise<PolicyDetail> => adminCall(at(no));
export const checkPolicy = (p: PolicyInput) => send<Checked>("POST", `${BASE}/check`, p);
export const createPolicy = (p: PolicyInput) => send<PolicyDetail>("POST", BASE, p);
export const updatePolicy = (no: string, rowVer: number, policy: PolicyInput) => send<PolicyDetail>("PUT", at(no), { rowVer, policy });
/** 시작한 할인 고치기. 바꾸지 않은 칸도 지금 값을 보내고, 대상을 건드리지 않았으면 null */
export type RunningInput = Pick<PolicyInput, "managementNm" | "customerDisplayNm" | "noticeDesc" | "endAt" | "maxIssueQty" | "budgetAmt"> & { targets: TargetInput[] | null; requestReason: string | null };
export const changePolicy = (no: string, rowVer: number, policy: RunningInput) => send<PolicyDetail>("POST", at(no, "/change"), { rowVer, policy });
export const approvePolicy = (no: string, rowVer: number, comment: string) => send<PolicyDetail>("POST", at(no, "/approve"), { rowVer, comment: comment.trim() || null });
export const rejectPolicy = (no: string, rowVer: number, reasonCd: string, comment: string) => send<PolicyDetail>("POST", at(no, "/reject"), { rowVer, reasonCd, comment: comment.trim() });
export const revokeRequest = (no: string, rowVer: number) => send<PolicyDetail>("POST", at(no, "/revoke-request"), { rowVer });
export const stopPolicy = (no: string, b: { rowVer: number; reasonCd: string; detail: string | null; revokeIssued: boolean }) => send<{ policyNo: string; revokedCnt: number }>("POST", at(no, "/stop"), b);
export const grantCoupon = (no: string, b: { requestKey: string; memberNos: string[]; reason: string }) => send<Granted[]>("POST", at(no, "/grants"), b);

const KEYS = ["discountPolicy", "discountPolicies", "memberCoupons", "couponHistory"];
export const useDiscountAction = <R,>(fn: () => Promise<R>, onDone: (r: R) => void) => useSafeAction<undefined, R>(KEYS, fn, onDone);

export const who = (id: number | null | undefined, nm: string | null) => nm ?? (id ? `관리자 ${id}번` : "-");
export const benefitText = (p: Pick<Policy, "benefitMethodCd" | "discountAmt" | "discountRt" | "maxDiscountAmt">) =>
  p.benefitMethodCd === "FREE_SHIPPING" ? "무료배송" : p.benefitMethodCd === "RATE" ? `${p.discountRt}%${p.maxDiscountAmt ? `, 최대 ${won(p.maxDiscountAmt)}` : ""}` : won(p.discountAmt);
/** 계산할 수 없는 비용은 0원이 아니라 까닭을 적는다 */
export const costText = (amt: number | null, basis: string) => (amt === null ? `계산할 수 없음 (${label(DISCOUNT_COST_BASIS, basis)})` : `${won(amt)} (${label(DISCOUNT_COST_BASIS, basis)})`);
export const usageText = (p: Policy) => (p.usagePeriodMethodCd === "DAYS_AFTER_ISSUE" ? `받은 날부터 ${p.usageDayCnt}일` : `${String(p.usageEndAt).replace("T", " ").slice(0, 16)}까지`);
export const targetId = (t: PolicyTarget) => (t.styleId ?? t.styleColorId ?? t.categoryId ?? t.brandId ?? t.seasonId ?? t.gradeId)!;

export const targetName = (t: PolicyTarget) => [t.targetCode, t.targetNm].filter(Boolean).join(" ") || `${label(DISCOUNT_TARGET_TYPE, t.targetTypeCd)} ${targetId(t)}번`;

// ---- 회원 쿠폰 (어느 회원이 무엇을 가졌는지라 열람 사유가 필요하고 접속 기록이 남는다)

export type MemberCoupon = {
  memberCouponId: number; memberNo: string; discountPolicyNo: string; discountPolicyTypeCd: string; customerDisplayNm: string; couponStatusCd: string; issueRouteCd: string;
  issuedAt: string; usageStartAt: string; expiresAt: string; orderNo: string | null; rowVer: number;
};
export type MemberCouponPage = { page: number; size: number; totalCnt: number; items: MemberCoupon[] };
export type CouponEvent = {
  afterMemberCouponRowVer: number; couponEventTypeCd: string; couponEventReasonCd: string | null; beforeStatusCd: string | null; afterStatusCd: string;
  eventDetailDesc: string | null; orderNo: string | null; processedByAdminNm: string | null; occurredAt: string;
};
const COUPONS = "/api/admin/member-coupons";
export const fetchMemberCoupons = (q: URLSearchParams, reason: AccessReason): Promise<MemberCouponPage> => adminCall(`${COUPONS}?${q}`, { headers: reasonHeaders(reason) });
export const fetchCouponHistory = (id: number, reason: AccessReason): Promise<CouponEvent[]> => adminCall(`${COUPONS}/${id}/history`, { headers: reasonHeaders(reason) });
export const revokeCoupon = (id: number, rowVer: number, reason: string) => send<void>("POST", `${COUPONS}/${id}/revoke`, { rowVer, reason: reason.trim() });

// ---- 등록·고치기 폼: 칸은 모두 글자로 두고 보낼 때 바꾼다

export type TargetDraft = TargetInput & { name: string };
export type PolicyForm = {
  typeCd: string; managementNm: string; customerDisplayNm: string; noticeDesc: string; benefitMethodCd: string; discountAmt: string; discountRt: string; maxDiscountAmt: string; minPurchaseAmt: string;
  startAt: string; endAt: string; gradeStackable: boolean; employeeStackable: boolean; newMemberJoinDayCnt: string; firstPurchaseOnly: boolean; rejoinRestrictionApplied: boolean;
  usagePeriodMethodCd: string; usageEndAt: string; usageDayCnt: string; issueMethodCd: string; publicCouponCd: string; maxIssueQty: string; perMemberLimitQty: string; perMemberLimitPeriodCd: string; budgetAmt: string; targets: TargetDraft[];
};
export const FORM_LABEL: Record<keyof PolicyForm, string> = {
  typeCd: "쿠폰 종류", managementNm: "관리 이름", customerDisplayNm: "고객 표시 이름", noticeDesc: "유의 사항", benefitMethodCd: "할인 방식", discountAmt: "할인 금액", discountRt: "할인율", maxDiscountAmt: "최대 할인 금액", minPurchaseAmt: "최소 구매 금액",
  startAt: "발급 시작", endAt: "발급 종료", gradeStackable: "등급 할인과 함께", employeeStackable: "임직원 할인과 함께", newMemberJoinDayCnt: "가입 일수", firstPurchaseOnly: "첫 구매 회원만", rejoinRestrictionApplied: "다시 가입한 회원 제외",
  usagePeriodMethodCd: "사용 기간 방식", usageEndAt: "사용 종료", usageDayCnt: "사용 일수", issueMethodCd: "발급 방법", publicCouponCd: "쿠폰 코드", maxIssueQty: "총 발급 수", perMemberLimitQty: "1인 발급 수", perMemberLimitPeriodCd: "1인 한도 기간", budgetAmt: "예산", targets: "대상",
};
export const EMPTY_FORM: PolicyForm = {
  typeCd: "PRODUCT_COUPON", managementNm: "", customerDisplayNm: "", noticeDesc: "", benefitMethodCd: "RATE", discountAmt: "", discountRt: "", maxDiscountAmt: "", minPurchaseAmt: "",
  startAt: "", endAt: "", gradeStackable: true, employeeStackable: true, newMemberJoinDayCnt: "", firstPurchaseOnly: false, rejoinRestrictionApplied: false,
  usagePeriodMethodCd: "DAYS_AFTER_ISSUE", usageEndAt: "", usageDayCnt: "", issueMethodCd: "CODE_ENTRY", publicCouponCd: "", maxIssueQty: "", perMemberLimitQty: "", perMemberLimitPeriodCd: "", budgetAmt: "", targets: [],
};
/** 초가 0이면 분까지만. 23:59:59처럼 초가 있는 값은 그대로 두어, 다른 칸만 고쳐도 시각이 짧아지지 않게 */
const time = (v: string) => (v.slice(17, 19) === "00" || v.length < 19 ? v.slice(0, 16) : v.slice(0, 19));
const str = (v: number | string | null) => (v === null ? "" : String(v));
export function formOf(d: PolicyDetail): PolicyForm {
  const p = d.policy;
  return {
    typeCd: p.discountPolicyTypeCd, managementNm: p.managementNm, customerDisplayNm: p.customerDisplayNm, noticeDesc: str(p.noticeDesc), benefitMethodCd: p.benefitMethodCd, discountAmt: str(p.discountAmt), discountRt: str(p.discountRt), maxDiscountAmt: str(p.maxDiscountAmt),
    minPurchaseAmt: p.minPurchaseAmt ? String(p.minPurchaseAmt) : "", startAt: time(p.policyStartAt), endAt: time(p.policyEndAt), gradeStackable: p.gradeDiscountStackableYn === "Y", employeeStackable: p.employeeDiscountStackableYn === "Y",
    newMemberJoinDayCnt: str(p.newMemberJoinDayCnt), firstPurchaseOnly: p.firstPurchaseOnlyYn === "Y", rejoinRestrictionApplied: p.rejoinRestrictionAppliedYn === "Y", usagePeriodMethodCd: p.usagePeriodMethodCd, usageEndAt: p.usageEndAt ? time(p.usageEndAt) : "", usageDayCnt: str(p.usageDayCnt),
    issueMethodCd: p.defaultIssueMethodCd, publicCouponCd: str(p.publicCouponCd), maxIssueQty: str(p.maxIssueQty), perMemberLimitQty: str(p.perMemberIssueLimitQty), perMemberLimitPeriodCd: str(p.perMemberLimitPeriodCd), budgetAmt: str(p.budgetAmt),
    targets: d.targets.map((t) => ({ targetTypeCd: t.targetTypeCd, inclusionTypeCd: t.inclusionTypeCd, targetId: targetId(t), exclusionReasonCd: t.exclusionReasonCd, name: targetName(t) })),
  };
}
const n = (v: string) => (v.trim() === "" ? null : Number(v.replaceAll(",", "")));
/** 보이지 않는 칸에 남은 값은 보내지 않는다 (방식을 바꾸기 전에 쓴 값) */
export function inputOf(f: PolicyForm, requestReason = ""): PolicyInput {
  const rate = f.benefitMethodCd === "RATE", days = f.usagePeriodMethodCd === "DAYS_AFTER_ISSUE";
  return {
    typeCd: f.typeCd, managementNm: f.managementNm.trim(), customerDisplayNm: f.customerDisplayNm.trim(), noticeDesc: f.noticeDesc.trim() || null, benefitMethodCd: f.benefitMethodCd,
    discountAmt: f.benefitMethodCd === "FIXED_AMOUNT" ? n(f.discountAmt) : null, discountRt: rate ? n(f.discountRt) : null, maxDiscountAmt: rate ? n(f.maxDiscountAmt) : null, minPurchaseAmt: n(f.minPurchaseAmt) ?? 0,
    startAt: toServerTime(f.startAt), endAt: toServerTime(f.endAt), gradeStackable: f.gradeStackable, employeeStackable: f.employeeStackable, newMemberJoinDayCnt: n(f.newMemberJoinDayCnt), firstPurchaseOnly: f.firstPurchaseOnly,
    employeeExcluded: false, rejoinRestrictionApplied: f.rejoinRestrictionApplied, usagePeriodMethodCd: f.usagePeriodMethodCd, usageEndAt: days ? null : toServerTime(f.usageEndAt), usageDayCnt: days ? n(f.usageDayCnt) : null,
    issueMethodCd: f.issueMethodCd, publicCouponCd: f.issueMethodCd === "CODE_ENTRY" ? f.publicCouponCd.trim() : null, maxIssueQty: n(f.maxIssueQty), perMemberLimitQty: n(f.perMemberLimitQty), perMemberLimitPeriodCd: f.perMemberLimitPeriodCd || null, budgetAmt: n(f.budgetAmt),
    targets: f.targets.map(({ targetTypeCd, inclusionTypeCd, targetId: id, exclusionReasonCd }) => ({ targetTypeCd, inclusionTypeCd, targetId: id, exclusionReasonCd })), requestReason: requestReason.trim() || null,
  };
}
export function runningInputOf(f: PolicyForm, withTargets: boolean, requestReason: string): RunningInput {
  const { managementNm, customerDisplayNm, noticeDesc, endAt, maxIssueQty, budgetAmt, targets } = inputOf(f);
  return { managementNm, customerDisplayNm, noticeDesc, endAt, maxIssueQty, budgetAmt, targets: withTargets ? targets : null, requestReason: requestReason.trim() || null };
}
/** 두 때의 값이 다른 칸의 이름 (남이 먼저 고쳤을 때 알림) */
export const changedLabels = (a: PolicyForm, b: PolicyForm) => (Object.keys(FORM_LABEL) as (keyof PolicyForm)[]).filter((k) => JSON.stringify(a[k]) !== JSON.stringify(b[k])).map((k) => FORM_LABEL[k]);
/** 시작한 할인의 변경 요청: 지금 값과 승인하면 바뀔 값. 정책은 승인할 때까지 그대로라, 요청한 조건은 결재 이력에서 읽는다 (PM-198 A) */
export function requestedChanges(d: PolicyDetail, a: Approval): [string, string, string][] {
  if (a.approvalRequestTypeCd !== "CHANGE_AFTER_START" || !a.ruleJson || !a.targetJson || !a.policyEndAt) return [];
  const p = d.policy, max = (JSON.parse(a.ruleJson) as { maxIssueQty?: string | null }).maxIssueQty, wanted = JSON.parse(a.targetJson) as TargetInput[];
  const day = (v: string) => v.replace("T", " ").slice(0, 16), key = (t: TargetInput) => `${t.targetTypeCd}:${t.inclusionTypeCd}:${t.targetId}`;
  const now = new Map(d.targets.map((t) => [key({ ...t, targetId: targetId(t) }), targetName(t)])), next = new Set(wanted.map(key));
  const out: [string, string, string][] = [];
  const add = (name: string, a0: string, b0: string) => { if (a0 !== b0) out.push([name, a0, b0]); };
  add("발급 종료", day(p.policyEndAt), day(a.policyEndAt));
  add("예산", p.budgetAmt === null ? "정하지 않음" : won(p.budgetAmt), a.budgetAmt == null ? "정하지 않음" : won(a.budgetAmt));
  add("총 발급 수", p.maxIssueQty === null ? "한도 없음" : `${num(p.maxIssueQty)}장`, max == null || max === "null" ? "한도 없음" : `${num(Number(max))}장`);
  const inc = (t: TargetInput) => label(DISCOUNT_INCLUSION, t.inclusionTypeCd);
  const named = (t: TargetInput) => { const x = d.pendingTargets?.find((o) => o.targetTypeCd === t.targetTypeCd && o.targetId === t.targetId); return [x?.targetCode, x?.targetNm ?? x?.bundleGroupNm].filter(Boolean).join(" ") || `${label(DISCOUNT_TARGET_TYPE, t.targetTypeCd)} ${t.targetId}번`; };
  for (const t of wanted) if (!now.has(key(t))) out.push([`대상 더함`, "-", `${inc(t)} ${named(t)}`]);
  for (const [k, name] of now) if (!next.has(k)) out.push(["대상 뺌", name, "-"]);
  return out;
}
const INT = /^[\d,]+$/;
/** 확인을 부르기 전에 빈 칸과 숫자 모양만 본다. 규칙은 서버가 본다 */
export function blanks(f: PolicyForm): string[] {
  const need = (ok: boolean, k: keyof PolicyForm) => (ok ? null : FORM_LABEL[k]);
  const whole = (k: "maxDiscountAmt" | "minPurchaseAmt" | "newMemberJoinDayCnt" | "maxIssueQty" | "perMemberLimitQty" | "budgetAmt") => need(f[k].trim() === "" || INT.test(f[k].trim()), k);
  return [
    need(f.managementNm.trim() !== "", "managementNm"), need(f.customerDisplayNm.trim() !== "", "customerDisplayNm"),
    f.benefitMethodCd === "FIXED_AMOUNT" ? need(INT.test(f.discountAmt.trim()), "discountAmt") : null, f.benefitMethodCd === "RATE" ? need(/^\d+(\.\d)?$/.test(f.discountRt.trim()), "discountRt") : null,
    f.benefitMethodCd === "RATE" ? whole("maxDiscountAmt") : null, whole("minPurchaseAmt"), need(f.startAt !== "", "startAt"), need(f.endAt !== "", "endAt"),
    f.usagePeriodMethodCd === "DAYS_AFTER_ISSUE" ? need(INT.test(f.usageDayCnt.trim()), "usageDayCnt") : need(f.usageEndAt !== "", "usageEndAt"), f.issueMethodCd === "CODE_ENTRY" ? need(f.publicCouponCd.trim() !== "", "publicCouponCd") : null,
    whole("maxIssueQty"), whole("perMemberLimitQty"), need(!f.perMemberLimitQty.trim() || f.perMemberLimitPeriodCd !== "", "perMemberLimitPeriodCd"), whole("newMemberJoinDayCnt"), whole("budgetAmt"),
  ].filter((x): x is string => x !== null);
}
export const issuedText = (p: Policy) => `${num(p.issuedQty)} / ${p.maxIssueQty === null ? "한도 없음" : num(p.maxIssueQty)}`;

// ---- 캠페인: 여러 할인을 묶어 계획과 비용을 견준다 (PM-170 A, 서버 AdminCampaignController 20번). 예산을 넘어도 저장을 막지 않는다

export type Campaign = {
  campaignId: number; campaignNo: string; campaignNm: string; campaignTypeCd: string; campaignStatusCd: string; statusChangedAt: string; campaignStartAt: string; campaignEndAt: string; discountBudgetAmt: number | null; advertisingBudgetAmt: number | null; targetSalesAmt: number | null; targetNewMemberCnt: number | null;
  campaignGoalDesc: string | null; targetCustomerDesc: string | null; utmCampaignVal: string | null; responsibleAdminUserId: number | null; responsibleAdminNm: string | null; resultSummaryDesc: string | null; cancelReasonDesc: string | null; rowVer: number;
};
export type CampaignPolicy = { discountPolicyId: number; discountPolicyNo: string; managementNm: string; discountPolicyTypeCd: string; displayStatusCd: string; costBasisCd: string; costAmt: number | null; rowVer: number };
export type CampaignDetail = { campaign: Campaign; policies: CampaignPolicy[]; compared: { budgetSumAmt: number; computedSumAmt: number; stoppedUsedSumAmt: number; totalAmt: number; uncappedCnt: number; uncappedNms: string[]; verdictCd: string } };
export type CampaignForm = Record<"name" | "typeCd" | "startAt" | "endAt" | "discountBudgetAmt" | "advertisingBudgetAmt" | "targetSalesAmt" | "targetNewMemberCnt" | "goal" | "targetCustomer" | "utmCampaign" | "responsible" | "resultSummary", string>;
export const EMPTY_CAMPAIGN: CampaignForm = { name: "", typeCd: "", startAt: "", endAt: "", discountBudgetAmt: "", advertisingBudgetAmt: "", targetSalesAmt: "", targetNewMemberCnt: "", goal: "", targetCustomer: "", utmCampaign: "", responsible: "", resultSummary: "" };
export const campaignForm = (c: Campaign): CampaignForm => ({
  name: c.campaignNm, typeCd: c.campaignTypeCd, startAt: time(c.campaignStartAt), endAt: time(c.campaignEndAt), discountBudgetAmt: str(c.discountBudgetAmt), advertisingBudgetAmt: str(c.advertisingBudgetAmt), targetSalesAmt: str(c.targetSalesAmt), targetNewMemberCnt: str(c.targetNewMemberCnt),
  goal: str(c.campaignGoalDesc), targetCustomer: str(c.targetCustomerDesc), utmCampaign: str(c.utmCampaignVal), responsible: str(c.responsibleAdminUserId), resultSummary: str(c.resultSummaryDesc),
});
const campaignInput = (f: CampaignForm) => ({
  name: f.name.trim(), typeCd: f.typeCd, startAt: toServerTime(f.startAt), endAt: toServerTime(f.endAt), discountBudgetAmt: n(f.discountBudgetAmt), advertisingBudgetAmt: n(f.advertisingBudgetAmt), targetSalesAmt: n(f.targetSalesAmt), targetNewMemberCnt: n(f.targetNewMemberCnt),
  goal: f.goal.trim() || null, targetCustomer: f.targetCustomer.trim() || null, utmCampaign: f.utmCampaign.trim() || null, responsibleAdminUserId: f.responsible ? Number(f.responsible) : null, resultSummary: f.resultSummary.trim() || null,
});
export const campaignReady = (f: CampaignForm) => f.name.trim() !== "" && f.typeCd !== "" && f.startAt !== "" && f.endAt !== "" && [f.discountBudgetAmt, f.advertisingBudgetAmt, f.targetSalesAmt, f.targetNewMemberCnt].every((v) => v.trim() === "" || INT.test(v.trim()));
const CAMPAIGNS = "/api/admin/campaigns";
export const fetchCampaignList = (q: URLSearchParams): Promise<Campaign[]> => adminCall(`${CAMPAIGNS}?${q}`);
export const fetchCampaign = (no: string): Promise<CampaignDetail> => adminCall(`${CAMPAIGNS}/${encodeURIComponent(no)}`);
export const fetchCampaignAdmins = async () => (await adminCall<{ admins: { adminUserId: number; adminNm: string }[] }>(`${CAMPAIGNS}/options`)).admins;
export const saveCampaign = (c: Campaign | null, rowVer: number, f: CampaignForm) =>
  c ? send<CampaignDetail>("PUT", `${CAMPAIGNS}/${c.campaignNo}`, { rowVer, campaign: campaignInput(f) }) : send<CampaignDetail>("POST", CAMPAIGNS, campaignInput(f));
export const setCampaignStatus = (no: string, rowVer: number, statusCd: string, reason: string) => send<CampaignDetail>("POST", `${CAMPAIGNS}/${no}/status`, { rowVer, statusCd, reason: reason.trim() || null });
export const assignCampaign = (policyNo: string, rowVer: number, campaignNo: string | null) => send<void>("POST", `${CAMPAIGNS}/assign`, { policyNo, rowVer, campaignNo });
export const useCampaignAction = <R,>(fn: () => Promise<R>, onDone: (r: R) => void) => useSafeAction<undefined, R>(["campaigns", "campaign", ...KEYS], fn, onDone);

// ---- 쿠폰팩: 등급 월 쿠폰, 가입, 첫 구매 때 저절로 주는 쿠폰의 묶음 (서버 AdminCouponPackController 20번)

export type CouponPack = { couponPackNo: string; couponPackTypeCd: string; managementNm: string; customerDisplayNm: string; couponPackDesc: string | null; issueNotificationYn: string; responsibleAdminUserId: number | null; responsibleAdminNm: string | null; useYn: string | null; stopReasonCd: string | null; stopDetailDesc: string | null; stoppedAt: string | null; gradeCds: string | null; rowVer: number };
export type PackItem = {
  couponPackItemId: number; discountPolicyNo: string; policyDisplayNm: string; applyStartDt: string; applyEndDt: string | null; issueQty: number; issueDelayDayCnt: number; sortSn: number; registeredByAdminUserId: number; registeredByAdminNm: string | null;
  verifiedByAdminNm: string | null; verifiedAt: string | null; firstIssuedAt: string | null; stopReasonCd: string | null; stoppedAt: string | null; rowVer: number;
};
export type PackDetail = { pack: CouponPack; items: PackItem[] };
export type PackInput = { typeCd: string; managementNm: string; customerDisplayNm: string; desc: string | null; issueNotification: boolean; responsibleAdminUserId: number | null };
export type PackItemInput = { policyNo: string; applyStartDt: string; applyEndDt: string | null; issueQty: number; issueDelayDayCnt: number; sortSn: number };
const PACKS = "/api/admin/coupon-packs";
export const fetchPacks = (q: URLSearchParams): Promise<CouponPack[]> => adminCall(`${PACKS}?${q}`);
export const fetchPack = (no: string): Promise<PackDetail> => adminCall(`${PACKS}/${encodeURIComponent(no)}`);
export const savePack = (p: CouponPack | null, rowVer: number, b: PackInput) => (p ? send<PackDetail>("PUT", `${PACKS}/${p.couponPackNo}`, { rowVer, pack: b }) : send<PackDetail>("POST", PACKS, b));
/** 팩과 구성의 나머지 처리: start, stop, delete, items, items/{id}/verify·shorten·stop */
export const packCall = (no: string, path: string, body: object, method: "POST" | "PUT" = "POST") => send<PackDetail>(method, `${PACKS}/${no}/${path}`, body);
export const usePackAction = <R,>(fn: () => Promise<R>, onDone: (r: R) => void) => useSafeAction<undefined, R>(["couponPacks", "couponPack"], fn, onDone);
