import { reasonHeaders, type AccessReason } from "./accessReason";
import { adminCall } from "./api";
import { useSafeAction } from "./useSafeAction";

// 협력사 관리자 API (4차, 30번. 계약 docs/db/2-4차구현/4차핵심_API계약_19번.md, 서버 19번 AdminSourcingController).
// 응답은 camelCase이고, 값이 없는 칸은 null이 아니라 아예 빠질 수 있다(MyBatis Map). 그래서 받는 칸은 Opt로 둔다.
// 상태의 길, 거래 종료를 막는 까닭, 규모 재확인은 서버 값만 쓴다.

type Opt<T> = T | null;
export type SupplierRoles = { sewingRoleYn: string; fabricRoleYn: string; trimRoleYn: string; fullPackageRoleYn: string };
export type SupplierRow = SupplierRoles & {
  externalVendorId: number; vendorCd: string; vendorNm: string; companySizeCd: string; defaultProductionMethodCd: string; paymentTermCd: string; paymentDayCnt: number;
  agreedLeadDayCnt?: Opt<number>; evaluationGradeCd?: Opt<string>; tradeStatusCd: string; openOrderCnt: number;
};
export type SupplierOrder = { purchaseOrderNo: string; styleNo?: Opt<string>; styleNm?: Opt<string>; dueDt: string; plannedTotalAmt: number; purchaseOrderStatusCd: string; /** 없으면 원화 */ currencyCd?: Opt<string> };
export type Contact = { name: string; role?: Opt<string>; phone?: Opt<string>; email?: Opt<string> };
export type StatusHist = { beforeStatusCd?: Opt<string>; afterStatusCd: string; reasonCn?: Opt<string>; changedAt: string; changedByNm?: Opt<string> };
export type SupplierDetail = SupplierRow & {
  businessRegistrationNo?: Opt<string>; contractStartDt?: Opt<string>; contractEndDt?: Opt<string>; responsibleAdminNm?: Opt<string>; productionCountryCd: string; representativeNm?: Opt<string>;
  taxInvoiceAgreedDayNo?: Opt<number>; companySizeConfirmedDt?: Opt<string>; priorYearRevenueAmt?: Opt<number>; defaultMoqPerColorQty?: Opt<number>; defaultMoqPerOrderQty?: Opt<number>;
  tradeStatusChangedAt: string; tradeEndDt?: Opt<string>; evaluatedDt?: Opt<string>; rowVer: number; companySizeRecheck: boolean; tradeCurrencyCd?: Opt<string>; incotermsCd?: Opt<string>;
  /** 가린 값. 원문은 unmaskContacts로만 */
  contacts: Contact[]; nextTradeStatuses: string[]; orders: SupplierOrder[]; statusHistory: StatusHist[];
};
export type SupplierPage = { page: number; size: number; totalCnt: number; items: SupplierRow[] };
export type VendorCandidate = { externalVendorId: number; vendorCd: string; vendorNm: string };

/** 보내는 거래 조건. 선급은 보내지 않는다. 통화와 인도 조건은 외화일 때만 보내고, 비우면 서버가 원화와 국내 납품으로 둔다: 외화 협력사를 고칠 때 빠뜨리면 통화가 지워진다 */
export type SupplierTerms = {
  sewing: boolean; fabric: boolean; trim: boolean; fullPackage: boolean; productionCountryCd: string; paymentTermCd: string; paymentDayCnt: number | null; defaultProductionMethodCd: string;
  representativeNm: string | null; taxInvoiceAgreedDayNo: number | null; companySizeCd: string; companySizeConfirmedDt: string | null; priorYearRevenueAmt: number | null;
  agreedLeadDayCnt: number | null; defaultMoqPerColorQty: number | null; defaultMoqPerOrderQty: number | null; tradeCurrencyCd?: string; incotermsCd?: string;
};
export type NewVendor = { vendorCd: string; vendorNm: string; businessRegistrationNo: string | null; contractStartDt: string | null; contractEndDt: string | null };
export type SupplierCreate = { externalVendorId: number | null; vendor: NewVendor | null; terms: SupplierTerms; contacts: Contact[] };
/** contacts가 null이면 서버가 연락처를 그대로 둔다 */
export type SupplierEdit = { rowVer: number; terms: SupplierTerms; evaluationGradeCd: string | null; evaluatedDt: string | null; contacts: Contact[] | null };

export const SUPPLIER_KEYS = ["q", "tradeStatus", "grade", "page", "size"] as const;

const BASE = "/api/admin/suppliers";
const send = <T>(path: string, body: unknown, method = "POST"): Promise<T> => adminCall(path, { method, body: JSON.stringify(body) });

export const fetchSuppliers = (q: URLSearchParams): Promise<SupplierPage> => adminCall(`${BASE}?${q}`);
export const fetchSupplier = (id: string): Promise<SupplierDetail> => adminCall(`${BASE}/${encodeURIComponent(id)}`);
export const fetchVendorCandidates = (): Promise<VendorCandidate[]> => adminCall(`${BASE}/vendor-candidates`);
export const createSupplier = (b: SupplierCreate) => send<SupplierDetail>(BASE, b);
export const editSupplier = (id: number, b: SupplierEdit) => send<SupplierDetail>(`${BASE}/${id}`, b, "PUT");
export const changeTradeStatus = (id: number, b: { rowVer: number; tradeStatusCd: string; reason: string; tradeEndDt: string | null }) => send(`${BASE}/${id}/trade-status`, b);
export const unmaskContacts = (id: number, reason: AccessReason): Promise<Contact[]> => adminCall(`${BASE}/${id}/contacts/unmask`, { method: "POST", headers: reasonHeaders(reason) });

export const useSupplierAction = <V, R = unknown>(fn: (v: V) => Promise<R>, onDone: (r: R) => void) => useSafeAction(["supplier", "suppliers"], fn, onDone);

export const foreignTerms = (cur?: Opt<string>, inc?: Opt<string>) => (cur && cur !== "KRW" ? { tradeCurrencyCd: cur, incotermsCd: inc ?? "DOMESTIC" } : {});
/** 지금 저장된 조건. 연락처나 평가만 고칠 때 그대로 돌려보낸다 */
export const termsOf = (s: SupplierDetail): SupplierTerms => ({
  sewing: s.sewingRoleYn === "Y", fabric: s.fabricRoleYn === "Y", trim: s.trimRoleYn === "Y", fullPackage: s.fullPackageRoleYn === "Y",
  productionCountryCd: s.productionCountryCd, paymentTermCd: s.paymentTermCd, paymentDayCnt: s.paymentDayCnt, defaultProductionMethodCd: s.defaultProductionMethodCd, representativeNm: s.representativeNm ?? null,
  taxInvoiceAgreedDayNo: s.taxInvoiceAgreedDayNo ?? null, companySizeCd: s.companySizeCd, companySizeConfirmedDt: s.companySizeConfirmedDt ?? null, priorYearRevenueAmt: s.priorYearRevenueAmt ?? null,
  agreedLeadDayCnt: s.agreedLeadDayCnt ?? null, defaultMoqPerColorQty: s.defaultMoqPerColorQty ?? null, defaultMoqPerOrderQty: s.defaultMoqPerOrderQty ?? null, ...foreignTerms(s.tradeCurrencyCd, s.incotermsCd),
});

export const roleText = (s: SupplierRoles) =>
  [s.sewingRoleYn === "Y" && "봉제", s.fabricRoleYn === "Y" && "원단 공급", s.trimRoleYn === "Y" && "부자재 공급", s.fullPackageRoleYn === "Y" && "완사입"].filter(Boolean).join(", ") || "-";

export const invoiceDayText = (d?: number | null) => (!d ? "약정 없음" : d === 99 ? "매월 말일" : `매월 ${d}일`);
