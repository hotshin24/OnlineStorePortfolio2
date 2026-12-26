import { adminCall } from "./api";
import { BANK, label } from "../config/codes";
import { useSafeAction } from "./useSafeAction";

// 협력사 지급 계좌 관리자 API (4차, 30번, WC-428 C, IM-1599 A. 서버 28번 AdminSupplierBankAccountController).
// 등록은 재무 담당, 확인은 생산 담당, 승인은 재무 승인자가 한다. 계좌번호 원문을 돌려주는 API는 없고, 확인 전에는 가린 값도 오지 않는다.

type Opt<T> = T | null;
export type SupplierAccount = {
  supplierBankAccountId: number; supplierVendorId: number; supplierNm: string; accountSn: number; accountVer: number; currencyCd: string; bankCd?: Opt<string>; bankIdentifierCd?: Opt<string>; accountHolderNm?: Opt<string>;
  accountHolderDifferenceReasonCn?: Opt<string>; maskedAccountNo?: Opt<string>; supplierBankAccountStatusCd: string; applyStartAt?: Opt<string>; applyEndAt?: Opt<string>; changeRequestedAt: string; changeReasonCn: string;
  verificationMethodCd?: Opt<string>; verificationContactSourceCd?: Opt<string>; verificationContactConfirmedAt?: Opt<string>; maskedVerificationContactNo?: Opt<string>; verifiedAt?: Opt<string>; verificationResultCn?: Opt<string>;
  approvedAt?: Opt<string>; statusChangeReasonCn?: Opt<string>; registeredByAdminUserId: number; registeredByAdminNm: string; verifiedByAdminUserId?: Opt<number>; verifiedByAdminNm?: Opt<string>; approvedByAdminNm?: Opt<string>;
  createdAt: string; rowVer: number; sharedYn: string;
  /** 승인할 때 남긴 확인 값과 지금 계좌가 다름 (WC-457 A). 어느 칸이 다른지는 서버도 화면도 알 수 없다 */ /* null = 서버에 비밀키가 없어 볼 수 없음 */ proofFailed?: boolean | null;
};
export type AccountForm = {
  supplierVendorId: number; accountSn: Opt<number>; currencyCd: string; bankCd: Opt<string>; bankIdentifierCd: Opt<string>; accountNumber: string; accountHolderNm: string; accountHolderDifferenceReasonCn: Opt<string>;
  changeRequestedAt: string; changeReasonCn: string;
};
export type VerifyForm = {
  heardAccountNumber: string; verificationMethodCd: string; verificationContactSourceCd: string; contactIndex: Opt<number>; contactNo: Opt<string>; contactConfirmedAt: Opt<string>; verificationResultCn: string;
};

const BASE = "/api/admin/supplier-bank-accounts";
const post = <T>(path: string, body: unknown): Promise<T> => adminCall(`${BASE}${path}`, { method: "POST", body: JSON.stringify(body) });

export const fetchAccounts = (supplierId: string, status: string): Promise<SupplierAccount[]> =>
  adminCall(`${BASE}?${new URLSearchParams({ ...(supplierId ? { supplierVendorId: supplierId } : {}), ...(status ? { statusCd: status } : {}) })}`);
export const fetchAccountsToVerify = (): Promise<SupplierAccount[]> => adminCall(`${BASE}/to-verify`);
export const registerAccount = (b: AccountForm) => post<{ supplierBankAccountId: number }>("", b);
export const verifyAccount = (id: number, rowVer: number, verification: VerifyForm) => post(`/${id}/verify`, { rowVer, verification });
export const approveAccount = (id: number, rowVer: number) => post(`/${id}/approve`, { rowVer });
export type AccountStop = "reject" | "suspend" | "end";
export const stopAccount = (id: number, how: AccountStop, rowVer: number, reason: string) => post(`/${id}/${how}`, { rowVer, reason });

export const bankName = (a: { bankCd?: Opt<string>; bankIdentifierCd?: Opt<string> }) => (a.bankCd ? label(BANK, a.bankCd) || a.bankCd : a.bankIdentifierCd ?? "-");

export const useAccountAction = <V, R = unknown>(fn: (v: V) => Promise<R>, onDone: (r: R) => void) => useSafeAction(["supplierAccounts", "accountsToVerify", "supplierPayment"], fn, onDone);
