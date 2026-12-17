import { useState } from "react";
import { MemoField, SelectField } from "../../components/ui/DialogParts";
import { PERMISSION_CHANGE_REASON } from "../../config/codes";
import type { Reason } from "../../lib/adminAccounts";

/** 처리 사유 칸 (IM-726 A): 그 처리에 맞는 사유를 처음 값으로, 기타·needDetail이면 상세 필수 */
export function useReason(first: string, needDetail = false) {
  const [cd, setCd] = useState(first);
  const [cn, setCn] = useState("");
  const ok = cd !== "" && ((cd !== "OTHER" && !needDetail) || cn.trim() !== "");
  const value: Reason = { reasonCd: cd, reasonCn: cn.trim() || null };
  const fields = (
    <>
      <SelectField label="처리 사유" value={cd} onChange={setCd} list={PERMISSION_CHANGE_REASON} empty="고르세요" />
      <MemoField label={`상세 사유${cd === "OTHER" || needDetail ? " (필수)" : ""} (334자)`} value={cn} onChange={setCn} maxLength={334} />
    </>
  );
  return { ok, value, fields };
}
