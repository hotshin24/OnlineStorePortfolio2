import { adminCall } from "./api";
import { useSafeAction } from "./useSafeAction";

// 해외 조달: 선적과 통관, 부대비 청구, 환율 (4차, 30번, IM-1594 A·IM-1595 A, 태그 트리 관리자화면_4차확장/02. 서버 AdminImportController, 메뉴 SCM_IMPORT_COST).
type Opt<T> = T | null;
export type Shipment = {
  cargoShipmentId: number; billOfLadingNo: string; stageCd: string; forwarderVendorId: number; forwarderNm: string; transportModeCd: string; loadingPortNm: string; dischargePortNm: string; departedAt: string; expectedArrivalAt?: Opt<string>; arrivedAt?: Opt<string>;
  containerCnt?: Opt<number>; boxCnt?: Opt<number>; importDeclarationNo?: Opt<string>; declaredDt?: Opt<string>; clearedDt?: Opt<string>; /** 1단위당 원화 */ customsExchangeRateVal?: Opt<number>; customsValueKrwAmt?: Opt<number>; customsDutyAmt?: Opt<number>; importVatAmt?: Opt<number>;
  importTaxInvoiceNo?: Opt<string>; customsBrokerVendorId?: Opt<number>; customsBrokerNm?: Opt<string>; /** 그대로 되돌려 보낸다. 한 번도 고치지 않았으면 없다 */ updatedAt?: Opt<string>; shippedQty: number;
};
export type ShipmentItem = {
  cargoShipmentItemId: number; inboundPlanId: number; purchaseOrderNo: string; supplierNm: string; currencyCd: string; incotermsCd: string; unitPriceAmt: number; styleNo: string; styleNm: string; colorNm: string; sizeCd: string; skuNo: string; shippedQty: number; plannedQty: number; planReceivedQty: number;
  hsCodeNo?: Opt<string>; customsDutyRt?: Opt<number>; dutyRateEvidenceCn?: Opt<string>; goodsCustomsAmt?: Opt<number>; freightCustomsAmt?: Opt<number>; insuranceCustomsAmt?: Opt<number>; providedMaterialCustomsAmt?: Opt<number>; otherCustomsAmt?: Opt<number>;
  customsValueKrwAmt?: Opt<number>; customsDutyAmt?: Opt<number>; importVatAmt?: Opt<number>; /** 세율로 계산한 관세 − 적은 관세 */ dutyDifferenceAmt?: Opt<number>;
};
export type Charge = {
  landedCostChargeId: number; billingVendorId: number; billingVendorNm: string; landedCostTypeCd: string; cargoShipmentId?: Opt<number>; billOfLadingNo?: Opt<string>; purchaseOrderNo?: Opt<string>; currencyCd: string; chargeForeignAmt: number; exchangeRateVal: number; chargeKrwAmt: number; vatAmt: number;
  evidenceNo: string; evidenceLineSn: number; billedDt: string; evidenceIssuedDt?: Opt<string>; allocatedAt?: Opt<string>; lateChargeYn: string; chargeStatusCd: string; cancelReasonCn?: Opt<string>; rowVer: number; createdAt: string;
};
export type ShipmentDetail = Shipment & { items: ShipmentItem[]; charges: Charge[] };
export type Shippable = { inboundPlanId: number; plannedDt: string; plannedQty: number; shippedQty: number; skuNo: string; sizeCd: string; colorNm: string; styleNo: string; styleNm: string; purchaseOrderNo: string; supplierNm: string; currencyCd: string; incotermsCd: string };
export type ImportVendor = { externalVendorId: number; vendorNm: string; vendorTypeCd: string };
export type Rate = {
  exchangeRateId: number; currencyCd: string; exchangeRateTypeCd: string; applyStartDt: string; applyEndDt: string; rateNoticeDt: string; exchangeRateVal: number; rateUnitQty: number; rateSourceCd: string; correctedExchangeRateId?: Opt<number>; correctionReasonCn?: Opt<string>;
  stateCd: string; createdAt: string; createdByNm?: Opt<string>; /** 내가 넣은 것이면 확인 단추를 끈다. 서버도 막는다 */ createdByAdminUserId?: Opt<number>; verifiedByNm?: Opt<string>; verifiedAt?: Opt<string>;
};
type Page<T> = { page: number; size: number; totalCnt: number; items: T[] };
export type Transport = { billOfLadingNo: string; forwarderVendorId: number; transportModeCd: string; loadingPortNm: string; dischargePortNm: string; departedAt: string; expectedArrivalAt: Opt<string>; containerCnt: Opt<number>; boxCnt: Opt<number> };
export type CustomsItem = { cargoShipmentItemId: number; hsCodeNo: string; customsDutyRt: number; dutyRateEvidenceCn: string; goodsCustomsAmt: number; freightCustomsAmt: number; insuranceCustomsAmt: number; providedMaterialCustomsAmt: number; otherCustomsAmt: number; customsDutyAmt: number; importVatAmt: number };
export type CustomsForm = { importDeclarationNo: string; declaredDt: string; customsBrokerVendorId: number; customsValueKrwAmt: number; customsDutyAmt: number; importVatAmt: number; items: CustomsItem[] };
export type ChargeForm = { billingVendorId: number; landedCostTypeCd: string; cargoShipmentId?: number; purchaseOrderNo?: string; currencyCd: string; chargeForeignAmt: number; vatAmt: number; evidenceNo: string; evidenceLineSn: number; billedDt: string; evidenceIssuedDt: Opt<string> };

const S = "/api/admin/cargo-shipments", C = "/api/admin/landed-cost-charges", R = "/api/admin/exchange-rates";
const send = <T>(path: string, body: unknown, method = "POST"): Promise<T> => adminCall(path, { method, body: JSON.stringify(body) });
export const SHIPMENT_KEYS = ["billOfLadingNo", "orderNo", "stage", "page", "size"] as const;
export const RATE_KEYS = ["currencyCd", "typeCd", "from", "to", "unverifiedOnly", "page", "size"] as const;

export const fetchCargoShipments = (q: URLSearchParams): Promise<Page<Shipment>> => adminCall(`${S}?${q}`);
export const fetchCargoShipment = (id: string): Promise<ShipmentDetail> => adminCall(`${S}/${id}`);
export const fetchImportOptions = (orderNo = ""): Promise<{ plans: Shippable[]; vendors: ImportVendor[] }> => adminCall(`${S}/options${orderNo ? `?${new URLSearchParams({ orderNo })}` : ""}`);
export const createShipment = (b: Transport & { items: { inboundPlanId: number; shippedQty: number }[] }) => send<ShipmentDetail>(S, b);
/** 선적의 처리는 모두 화면에서 본 updatedAt을 함께 보낸다 */
export const shipmentStep = (s: Shipment, step: "" | "/correct" | "/arrive" | "/customs" | "/clear", b: Record<string, unknown>) => send<ShipmentDetail>(`${S}/${s.cargoShipmentId}${step}`, { updatedAt: s.updatedAt ?? null, ...b }, step === "" || step === "/customs" ? "PUT" : "POST");

export const CHARGE_KEYS = ["vendorId", "typeCd", "statusCd", "lateOnly", "from", "to", "page", "size"] as const;
export const searchCharges = (q: URLSearchParams): Promise<Page<Charge>> => adminCall(`${C}/search?${q}`);
export const createCharge = (b: ChargeForm) => send<{ landedCostChargeId: number }>(C, b);
export const cancelCharge = (c: Charge, reason: string) => send<void>(`${C}/${c.landedCostChargeId}/cancel`, { rowVer: c.rowVer, reason });

export const fetchRates = (q: URLSearchParams): Promise<Page<Rate>> => adminCall(`${R}?${q}`);
export const createRate = (b: { currencyCd: string; exchangeRateTypeCd: string; applyStartDt: string; applyEndDt: string; rateNoticeDt: string; exchangeRateVal: number }) => send<unknown>(R, b);
export const correctRate = (id: number, b: { exchangeRateVal: number; rateNoticeDt: string; reason: string }) => send<unknown>(`${R}/${id}/correct`, b);
export const verifyRate = (id: number) => send<void>(`${R}/${id}/verify`, {});

/** 단가와 환율은 소수 4자리까지 있다 */
export const fine = (n?: Opt<number>) => (n == null ? "-" : n.toLocaleString("ko-KR", { maximumFractionDigits: 4 }));
export const useImportAction = <V, X = unknown>(fn: (v: V) => Promise<X>, onDone: (r: X) => void) => useSafeAction(["cargoShipments", "cargoShipment", "importOptions", "orderCharges", "exchangeRates"], fn, onDone);

// 운송 칸의 초안: 선적 등록 쪽과 고치기 창이 같이 씀
export type TransportDraft = { bl: string; fw: string; mode: string; from: string; to: string; dep: string; eta: string; cont: string; box: string };
export const draftOf = (s?: Shipment): TransportDraft => ({
  bl: s?.billOfLadingNo ?? "", fw: s ? String(s.forwarderVendorId) : "", mode: s?.transportModeCd ?? "", from: s?.loadingPortNm ?? "", to: s?.dischargePortNm ?? "", dep: s?.departedAt.slice(0, 16) ?? "", eta: s?.expectedArrivalAt?.slice(0, 16) ?? "", cont: s?.containerCnt == null ? "" : String(s.containerCnt), box: s?.boxCnt == null ? "" : String(s.boxCnt),
});
const cnt = (x: string) => x === "" || (/^\d{1,6}$/.test(x) && Number(x) <= 100_000);
/** 틀린 까닭. 다 맞으면 null, 아직 덜 채웠으면 "" */
export function transportProblem(v: TransportDraft, now: string): string | null {
  if (v.bl && !/^[A-Z0-9-]{4,30}$/.test(v.bl.trim())) return "B/L 번호는 영문, 숫자, 하이픈 4~30자입니다.";
  if (v.dep && v.dep > now) return "출항한 뒤에 등록합니다. 출항 일시는 지금까지여야 합니다.";
  if (v.dep && v.eta && v.eta < v.dep) return "도착 예정은 출항 뒤여야 합니다.";
  if (!cnt(v.cont) || !cnt(v.box)) return "컨테이너와 박스 수는 0~100,000입니다.";
  return v.bl && v.fw && v.mode && v.from.trim() && v.to.trim() && v.dep ? null : "";
}
export const toTransport = (v: TransportDraft): Transport => ({
  billOfLadingNo: v.bl.trim(), forwarderVendorId: Number(v.fw), transportModeCd: v.mode, loadingPortNm: v.from.trim(), dischargePortNm: v.to.trim(), departedAt: v.dep, expectedArrivalAt: v.eta || null, containerCnt: v.cont === "" ? null : Number(v.cont), boxCnt: v.box === "" ? null : Number(v.box),
});
