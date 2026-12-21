import { useState } from "react";
import { useMutation } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { PostcodeDialog } from "../../components/ui/PostcodeDialog";
import { errorText } from "../../lib/errors";
import { isApiError } from "../../lib/api";
import { addLocation, changeUsage, resumeLocation, stopLocation, updateWarehouse, useSetupRefresh, warehouseAct, type R } from "../../lib/stockSetup";
import type { CodeList } from "../../config/codes";
import form from "../../components/ui/Form.module.css";
import styles from "../../components/ui/Page.module.css";

// 관리자 11 창고·로케이션 처리 창 (설계 운영 ① 2~5, WC-2·WC-3·WC-5·WC-6·WC-7·WC-10 A, IM-624 A). 최종 판단은 서버.
const FORM = "warehouse-dialog-form";
type Close = { onClose: () => void; onDone: (t: string) => void };

function Text({ label, value, set, maxLength, placeholder, required }: { label: string; value: string; set: (v: string) => void; maxLength?: number; placeholder?: string; required?: boolean }) {
  return (
    <label className={form.field}>
      <span>{label}</span>
      <input className={form.control} value={value} maxLength={maxLength} placeholder={placeholder} required={required} onChange={(e) => set(e.target.value)} />
    </label>
  );
}

function Problem({ e }: { e: unknown }) {
  if (!e) return null;
  const blockers = isApiError(e) ? (e.body?.blockers as unknown) : undefined;
  return (
    <p className={form.alert} role="alert">
      {errorText(e)}
      {Array.isArray(blockers) && blockers.length > 0 && ` (${blockers.map(String).join(", ")})`}
    </p>
  );
}

const s = (v: unknown) => (v === null || v === undefined ? "" : String(v));

/** 송장·택배·담당 (②): 바꾼 칸만이 아니라 서버 입력 형식대로 모든 칸을 보냄 (WarehouseInput) */
export function WarehouseEditDialog({ w, admins, onClose, onDone }: { w: R; admins: CodeList } & Close) {
  const refresh = useSetupRefresh();
  const [v, setV] = useState({
    warehouseNm: s(w.warehouseNm), waybillDisplayNm: s(w.waybillDisplayNm), postalCodeVal: s(w.postalCodeVal), roadAddr: s(w.roadAddr), detailAddr: s(w.detailAddr),
    representativePhoneNo: s(w.representativePhoneNo), courierCustomerCd: s(w.courierCustomerCd), courierPickupBranchCd: s(w.courierPickupBranchCd),
    responsibleAdminUserId: s(w.responsibleAdminUserId),
  });
  const [zip, setZip] = useState(false);
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: x }));
  const needCarrier = w.customerShipmentYn === "Y" && !v.courierCustomerCd.trim();
  const m = useMutation({
    mutationFn: () => updateWarehouse(String(w.warehouseId), {
      ...Object.fromEntries(Object.entries(v).map(([k, x]) => [k, x.trim() === "" ? null : x.trim()])),
      responsibleAdminUserId: v.responsibleAdminUserId ? Number(v.responsibleAdminUserId) : null,
      expectUpdatedAt: w.updatedAt ?? null,
    }),
    onSettled: () => refresh("warehouse", "warehouses"),
    onSuccess: () => onDone("창고 정보를 저장했습니다."),
  });
  return (
    <Dialog title={`${s(w.warehouseCd)} 송장·택배·담당 편집`} open onClose={onClose} wide
      actions={<DialogActions busy={m.isPending} ok={!needCarrier} okText="저장" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <Text label="창고 이름" value={v.warehouseNm} set={set("warehouseNm")} maxLength={33} required />
        <Text label="송장 보내는 곳 이름" value={v.waybillDisplayNm} set={set("waybillDisplayNm")} maxLength={33} />
        <div className={styles.zip}>
          <Text label="우편번호 (숫자 5자리)" value={v.postalCodeVal} set={set("postalCodeVal")} maxLength={5} />
          <button type="button" className={styles.cancel} onClick={() => setZip(true)}>우편번호 찾기</button>
        </div>
        <Text label="도로명 주소" value={v.roadAddr} set={set("roadAddr")} maxLength={100} />
        <Text label="상세 주소" value={v.detailAddr} set={set("detailAddr")} maxLength={100} />
        <Text label="대표 전화 (숫자·하이픈)" value={v.representativePhoneNo} set={set("representativePhoneNo")} maxLength={20} />
        <Text label={w.customerShipmentYn === "Y" ? "택배사 고객 코드 (고객 출고 창고라 필수, WC-5 A)" : "택배사 고객 코드"} value={v.courierCustomerCd} set={set("courierCustomerCd")} maxLength={30} />
        <Text label="집화 영업소 코드" value={v.courierPickupBranchCd} set={set("courierPickupBranchCd")} maxLength={30} />
        <SelectField label="담당 관리자" value={v.responsibleAdminUserId} onChange={set("responsibleAdminUserId")} list={admins} empty="(없음)" />
        <Problem e={m.error} />
      </form>
      <PostcodeDialog open={zip} onClose={() => setZip(false)} onPick={(r) => { setV((o) => ({ ...o, postalCodeVal: r.postalCode, roadAddr: r.roadAddr })); setZip(false); }} />
    </Dialog>
  );
}

/** 창고 사용 중지·다시 사용 (WC-6 A): 중지는 재고·진행 건이 모두 0일 때만 */
export function WarehouseUseDialog({ w, onClose, onDone }: { w: R } & Close) {
  const refresh = useSetupRefresh();
  const stop = w.useYn === "Y";
  const m = useMutation({
    mutationFn: () => warehouseAct(String(w.warehouseId), stop ? "stop" : "resume", w.updatedAt),
    onSettled: () => refresh("warehouse", "warehouses"),
    onSuccess: () => onDone(stop ? "창고 사용을 중지했습니다." : "창고를 다시 씁니다."),
  });
  return (
    <Dialog title={`${s(w.warehouseCd)} ${stop ? "사용 중지" : "다시 사용"}`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok okText={stop ? "사용 중지" : "다시 사용"} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>{stop ? "그 창고의 재고와 진행 중인 출고·이동이 모두 0일 때만 중지할 수 있습니다 (WC-6 A)." : "다시 사용하면 새 출고·이동에 이 창고를 쓸 수 있습니다."}</p>
        <Problem e={m.error} />
      </form>
    </Dialog>
  );
}

/** 로케이션 등록 (③): 구역·열·단 필수, 칸 선택 → 코드 미리보기. 등록 뒤 칸은 못 바꿈 (IM-624 A) */
export function LocationAddDialog({ warehouseId, usages, onClose, onDone }: { warehouseId: string; usages: CodeList } & Close) {
  const refresh = useSetupRefresh();
  const [v, setV] = useState({ zoneCd: "", aisleCd: "", levelCd: "", binCd: "", locationUsageCd: "STORAGE_PICKING" });
  const set = (k: keyof typeof v) => (x: string) => setV((o) => ({ ...o, [k]: k === "locationUsageCd" ? x : x.toUpperCase().replace(/[^A-Z0-9]/g, "") }));
  const code = [v.zoneCd, v.aisleCd, v.levelCd, v.binCd].filter(Boolean).join("-");
  const ok = !!v.zoneCd && !!v.aisleCd && !!v.levelCd;
  const m = useMutation({
    mutationFn: () => addLocation(warehouseId, { ...v, binCd: v.binCd || null }),
    onSettled: () => refresh("locations", "warehouse", "warehouses"),
    onSuccess: (r) => onDone(`로케이션 ${s(r.locationCd)}을(를) 등록했습니다.`),
  });
  return (
    <Dialog title="로케이션 등록" open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={ok} okText="등록" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>영문 대문자·숫자 1~5자. 구역·열·단·칸은 등록 뒤 바꿀 수 없고, 용도만 바꿉니다 (IM-624 A).</p>
        <Text label="구역 (필수)" value={v.zoneCd} set={set("zoneCd")} maxLength={5} placeholder="A" />
        <Text label="열 (필수)" value={v.aisleCd} set={set("aisleCd")} maxLength={5} placeholder="01" />
        <Text label="단 (필수)" value={v.levelCd} set={set("levelCd")} maxLength={5} placeholder="05" />
        <Text label="칸 (선택)" value={v.binCd} set={set("binCd")} maxLength={5} />
        <SelectField label="용도" value={v.locationUsageCd} onChange={set("locationUsageCd")} list={usages} />
        <p className={form.notice}>코드 미리보기: {code || "-"}</p>
        <Problem e={m.error} />
      </form>
    </Dialog>
  );
}

/** 로케이션 용도 변경·사용 중지·다시 사용 (⑤, WC-10 A): 중지는 대표 로케이션으로 쓰는 현재고가 있으면 막힘 */
export function LocationActDialog({ loc, mode, usages, reasons, onClose, onDone }: { loc: R; mode: "usage" | "stop" | "resume"; usages: CodeList; reasons: CodeList } & Close) {
  const refresh = useSetupRefresh();
  const [usage, setUsage] = useState(s(loc.locationUsageCd));
  const [reason, setReason] = useState("");
  const [cn, setCn] = useState("");
  const ok = mode === "usage" ? usage !== loc.locationUsageCd : mode === "stop" ? !!reason && (reason !== "OTHER" || cn.trim() !== "") : true;
  const m = useMutation({
    mutationFn: () => mode === "usage" ? changeUsage(loc.warehouseLocationId, usage, loc.updatedAt) : mode === "stop" ? stopLocation(loc.warehouseLocationId, reason, cn.trim(), loc.updatedAt) : resumeLocation(loc.warehouseLocationId, loc.updatedAt),
    onSettled: () => refresh("locations", "warehouse", "warehouses"),
    onSuccess: () => onDone({ usage: "용도를 바꿨습니다.", stop: "로케이션 사용을 중지했습니다.", resume: "로케이션을 다시 씁니다." }[mode]),
  });
  const title = { usage: "용도 변경", stop: "사용 중지", resume: "다시 사용" }[mode];
  return (
    <Dialog title={`${s(loc.locationCd)} ${title}`} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={ok} okText={title} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        {mode === "usage" && <SelectField label="용도" value={usage} onChange={setUsage} list={usages} />}
        {mode === "stop" && (
          <>
            <p className={form.small}>대표 로케이션으로 쓰는 현재고가 있으면 중지할 수 없습니다 (IC-357 C). 지금 {s(loc.stockCnt) || 0}행이 씁니다.</p>
            <SelectField label="중지 사유" value={reason} onChange={setReason} list={reasons} empty="고르세요" />
            <MemoField label={reason === "OTHER" ? "상세 사유 (필수)" : "상세 사유"} value={cn} onChange={setCn} maxLength={334} />
          </>
        )}
        {mode === "resume" && <p className={form.small}>다시 쓰면 중지 사유가 지워집니다.</p>}
        <Problem e={m.error} />
      </form>
    </Dialog>
  );
}
