import { memberCall } from "@/lib/order";
import { orLockText } from "@/lib/lockRetry";

// 내 배송지 주소록 API (고객 17, 회원 배송지 1차 C-311 A, 구현 IM-955 A). 백엔드 MeAddressController.

export type AddressItem = {
  deliveryAddressId: number;
  aliasNm: string | null;
  defaultYn: boolean;
  recipientNm: string;
  maskedPhone: string;
  postalCode: string;
  roadAddr: string;
  detailAddress: string | null;
  deliveryPlaceCd: string;
  entranceAccessMethodCd: string | null;
  lastUsedAt: string | null;
};

export type AddressBook = { maxCount: number; defaultAddressId: number | null; items: AddressItem[] };

export type AddressDetail = {
  deliveryAddressId: number;
  aliasNm: string | null;
  defaultYn: boolean;
  recipientNm: string;
  recipientPhone: string;
  postalCode: string;
  roadAddr: string;
  lotNumberAddr: string | null;
  detailAddress: string | null;
  legalDongCd: string;
  deliveryPlaceCd: string;
  entranceAccessMethodCd: string | null;
  entranceAccess: string | null;
  deliveryRequest: string | null;
};

export type AddressInput = {
  aliasNm?: string;
  recipientNm: string;
  recipientPhone: string;
  postalCode: string;
  roadAddr: string;
  lotNumberAddr?: string;
  detailAddress: string;
  legalDongCd: string;
  deliveryPlaceCd: string;
  entranceAccessMethodCd?: string;
  entranceAccess?: string;
  deliveryRequest?: string;
  makeDefault: boolean;
};

const BASE = "/api/members/me/addresses";

export const listAddresses = () => memberCall<AddressBook>(BASE);
export const getAddress = (id: number) => memberCall<AddressDetail>(`${BASE}/${id}`);
export const createAddress = (body: AddressInput) => memberCall<{ deliveryAddressId: number }>(BASE, { method: "POST", body: JSON.stringify(body) });
export const updateAddress = (id: number, body: AddressInput) => memberCall<void>(`${BASE}/${id}`, { method: "PUT", body: JSON.stringify(body) });
export const deleteAddress = (id: number) => memberCall<void>(`${BASE}/${id}`, { method: "DELETE" });
export const makeDefaultAddress = (id: number) => memberCall<void>(`${BASE}/${id}/default`, { method: "PUT" });

/** 오류 코드 → 화면 문구 */
export function addressErrorText(e: unknown): string {
  const code = (e as { code?: string })?.code;
  if (code === "DELIVERY_ADDRESS_LIMIT_EXCEEDED") return "You can save up to 20 addresses. Delete one to add another.";
  if (code === "DELIVERY_ADDRESS_NOT_FOUND") return "This address no longer exists. Please refresh.";
  if (code === "INVALID_REQUEST") return "Please check the address details.";
  return orLockText(code, "Something went wrong. Please try again.");
}
