"use client";

import { useState } from "react";
import type { AddressDetail } from "@/lib/addresses";
import { DELIVERY_PLACES as PLACE } from "@/lib/orderStatus";
import { Field } from "@/components/ui/Field";
import { ListboxSelect } from "@/components/ui/ListboxSelect";
import { PostcodeDialog } from "./PostcodeDialog";
import styles from "./Address.module.css";

// 공용 배송지 칸 (체크아웃 1/2 배송지와 주소록 추가·수정 창, 구현 IM-955 A). 칸·규칙은 체크아웃 그대로(IM-490 A)이고
// 시안의 First/Last name·City·State·Country는 두지 않는다(수령인 한 칸, 우편번호 찾기로 도로명 주소·법정동 코드, 회원결정 21·22).

export const ENTRANCE = [
  { value: "PASSWORD", label: "Door code" },
  { value: "CALL_SECURITY", label: "Call security" },
  { value: "FREE_ACCESS", label: "No code needed" },
  { value: "OTHER", label: "Other" },
];

export type AddressDraft = {
  recipientNm: string;
  recipientPhone: string;
  postalCode: string;
  roadAddr: string;
  lotNumberAddr: string;
  legalDongCd: string;
  detailAddress: string;
  deliveryPlaceCd: string;
  entranceAccessMethodCd: string;
  entranceAccess: string;
  deliveryRequest: string;
};

export const EMPTY_ADDRESS: AddressDraft = {
  recipientNm: "",
  recipientPhone: "",
  postalCode: "",
  roadAddr: "",
  lotNumberAddr: "",
  legalDongCd: "",
  detailAddress: "",
  deliveryPlaceCd: "DOOR",
  entranceAccessMethodCd: "FREE_ACCESS",
  entranceAccess: "",
  deliveryRequest: "",
};

export const needsCode = (d: AddressDraft) => d.entranceAccessMethodCd === "PASSWORD" || d.entranceAccessMethodCd === "OTHER";

/** 칸마다 오류 문구 (없으면 null) */
export function addressProblems(d: AddressDraft) {
  return {
    recipientNm: !d.recipientNm.trim() ? "Enter the recipient's name." : null,
    recipientPhone: !/^[0-9-]{9,20}$/.test(d.recipientPhone.trim()) ? "Enter a phone number (digits and hyphens)." : null,
    postalCode: !/^[0-9]{5}$/.test(d.postalCode) ? "Find your address to fill in the zip code." : null,
    detailAddress: !d.detailAddress.trim() ? "Enter the apartment, suite or floor." : null,
    entranceAccess: needsCode(d) && !d.entranceAccess.trim() ? "Enter the entrance details." : null,
    deliveryRequest: d.deliveryPlaceCd === "OTHER" && !d.deliveryRequest.trim() ? "Tell us where to leave the parcel." : null,
  };
}

export function addressOk(d: AddressDraft) {
  return Object.values(addressProblems(d)).every((p) => !p) && !!d.roadAddr;
}

/** 저장된 배송지 원문 → 칸 */
export function draftFrom(a: AddressDetail): AddressDraft {
  return {
    recipientNm: a.recipientNm,
    recipientPhone: a.recipientPhone,
    postalCode: a.postalCode,
    roadAddr: a.roadAddr,
    lotNumberAddr: a.lotNumberAddr ?? "",
    legalDongCd: a.legalDongCd,
    detailAddress: a.detailAddress ?? "",
    deliveryPlaceCd: a.deliveryPlaceCd,
    entranceAccessMethodCd: a.entranceAccessMethodCd ?? "FREE_ACCESS",
    entranceAccess: a.entranceAccess ?? "",
    deliveryRequest: a.deliveryRequest ?? "",
  };
}

type Props = {
  d: AddressDraft;
  onChange: (next: AddressDraft) => void;
  touched: boolean;
  /** 창처럼 좁은 곳은 한 칸 (체크아웃은 768px부터 두 칸) */
  single?: boolean;
  /** 택배 회수지: 공동현관 칸을 빼고 말을 바꾼다 (배송 회수, 21번) */
  pickup?: boolean;
};

export function AddressFields({ d, onChange, touched, single, pickup }: Props) {
  const [postcodeOpen, setPostcodeOpen] = useState(false);
  const p = addressProblems(d);
  const err = (k: keyof typeof p) => (touched ? (p[k] ?? undefined) : undefined);
  const set = (k: keyof AddressDraft) => (v: string) => onChange({ ...d, [k]: v });
  return (
    <>
      <div className={single ? undefined : styles.grid2}>
        <Field label={pickup ? "Name*" : "Recipient*"} autoComplete="name" maxLength={50} value={d.recipientNm} onChange={(e) => set("recipientNm")(e.target.value)} error={err("recipientNm")} />
        <Field
          label="Phone number*"
          type="tel"
          autoComplete="tel"
          inputMode="numeric"
          value={d.recipientPhone}
          onChange={(e) => set("recipientPhone")(e.target.value)}
          error={err("recipientPhone")}
        />
        <div className={styles.zipRow}>
          <Field label="Zip code*" value={d.postalCode} readOnly onClick={() => setPostcodeOpen(true)} error={err("postalCode")} />
          <button type="button" className={styles.btnLine} onClick={() => setPostcodeOpen(true)}>
            Find address
          </button>
        </div>
        <Field label="Street address*" value={d.roadAddr} readOnly onClick={() => setPostcodeOpen(true)} />
        <Field
          label="Apt, suite or floor*"
          autoComplete="address-line2"
          maxLength={200}
          value={d.detailAddress}
          onChange={(e) => set("detailAddress")(e.target.value)}
          error={err("detailAddress")}
        />
        <div className={styles.select}>
          <ListboxSelect size="form" label={pickup ? "Where should we collect it?" : "Delivery place"} options={PLACE} value={d.deliveryPlaceCd} onChange={set("deliveryPlaceCd")} />
        </div>
        {!pickup && (
          <div className={styles.select}>
            <ListboxSelect size="form" label="Building entrance" options={ENTRANCE} value={d.entranceAccessMethodCd} onChange={set("entranceAccessMethodCd")} />
          </div>
        )}
        {needsCode(d) && (
          <Field
            label="Door code or entrance details*"
            maxLength={100}
            value={d.entranceAccess}
            onChange={(e) => set("entranceAccess")(e.target.value)}
            error={err("entranceAccess")}
          />
        )}
      </div>
      <Field
        label={`${pickup ? "Pickup notes" : "Delivery request"}${d.deliveryPlaceCd === "OTHER" ? "*" : " (optional)"}`}
        maxLength={300}
        value={d.deliveryRequest}
        onChange={(e) => set("deliveryRequest")(e.target.value)}
        error={err("deliveryRequest")}
      />
      <PostcodeDialog
        open={postcodeOpen}
        onClose={() => setPostcodeOpen(false)}
        onPick={(r) => {
          onChange({ ...d, postalCode: r.postalCode, roadAddr: r.roadAddr, lotNumberAddr: r.lotNumberAddr, legalDongCd: r.legalDongCd });
          setPostcodeOpen(false);
        }}
      />
    </>
  );
}
