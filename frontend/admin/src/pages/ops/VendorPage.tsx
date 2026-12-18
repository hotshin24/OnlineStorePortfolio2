import { useState } from "react";
import { useSearchParams } from "react-router";
import { useMutation, useQuery } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { SectionCard, SplitView } from "../../components/ui/SectionCard";
import { can, useMe } from "../../lib/session";
import { errorText } from "../../lib/errors";
import {
  createVendor, fetchVendor, fetchVendors, updateVendor, useVendorOptions, useVendorRefresh, vendorAction, type Row, type VendorOptions,
} from "../../lib/opsSettings";
import { label, type CodeList } from "../../config/codes";
import table from "../../components/ui/Table.module.css";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";
import split from "../../components/ui/Split.module.css";
import { Loading, LoadingRow } from "../../components/ui/Loading";

// 관리자 13 외부 업체 (설계 시스템 화면 ③ 12·13, SY-20 A, 구현 IM-702 A·IM-703 A). 고른 업체는 ?id=
type Open = { k: "create" } | { k: "edit" } | { k: "stop" } | { k: "resume" } | null;
const USE: CodeList = [["Y", "사용 중"], ["N", "사용 중지"]];

const s = (v: unknown) => (v === null || v === undefined || v === "" ? "-" : String(v));

export function VendorPage() {
  const [sp, setSp] = useSearchParams();
  const typeCd = sp.get("type") ?? "";
  const useYn = sp.get("use") ?? "";
  const id = Number(sp.get("id") ?? 0);
  const { data: me } = useMe();
  const write = can(me, "SYS_EXTERNAL_VENDOR", "WRITE");
  const o = useVendorOptions().data;
  const types: CodeList = o?.types ?? [];
  const [open, setOpen] = useState<Open>(null);
  const [notice, setNotice] = useState("");
  const list = useQuery({ queryKey: ["vendors", typeCd, useYn], queryFn: () => fetchVendors(typeCd, useYn) });
  const one = useQuery({ queryKey: ["vendor", id], queryFn: () => fetchVendor(id), enabled: id > 0 });
  const v = one.data;
  const set = (k: string, val: string) => setSp((p) => { const x = new URLSearchParams(p); if (val) x.set(k, val); else x.delete(k); return x; });
  const done = (t: string, saved?: Row) => {
    setOpen(null);
    setNotice(t);
    if (saved?.externalVendorId) set("id", String(saved.externalVendorId));
  };
  const btn = (text: string, k: Open) => <button type="button" className={styles.toolSmall} onClick={() => setOpen(k)}>{text}</button>;

  return (
    <>
      <div className={styles.pageHead}>
        <h1 className={styles.title}>외부 업체</h1>
        {write && <div className={styles.buttons}>{btn("업체 등록", { k: "create" })}</div>}
      </div>
      <p className={form.small}>
        업체 코드는 등록 뒤 바꾸지 않고, 지운 업체의 코드도 다시 쓰지 않습니다 (SY-20 A). 사용 중지는 새 연동만 막고 이미 저장된 행은 그대로 가리킵니다.
        PG 연동 설정은 결제 PG 설정 행에 있습니다.
      </p>
      {notice && <p className={form.notice} role="status">{notice}</p>}
      <SplitView
        list={
          <>
            <div className={styles.filters}>
              <div className={styles.filterRow}>
                <SelectField label="유형" value={typeCd} onChange={(x) => set("type", x)} list={types} empty="전체" />
                <SelectField label="사용" value={useYn} onChange={(x) => set("use", x)} list={USE} empty="전체" />
              </div>
            </div>
            <div className={table.wrap}>
              <table className={table.table}>
                <thead><tr><th>업체 코드 · 이름</th><th>유형</th><th className={table.nowrap}>사용</th></tr></thead>
                <tbody>
                  {list.isPending && <LoadingRow cols={3} />}
                  {list.isError && <tr><td colSpan={3} className={table.empty}>{errorText(list.error)}</td></tr>}
                  {list.data?.length === 0 && <tr><td colSpan={3} className={table.empty}>조건에 맞는 업체가 없습니다.</td></tr>}
                  {(list.data ?? []).map((r) => (
                    <tr key={String(r.externalVendorId)} className={`${table.clickable} ${Number(r.externalVendorId) === id ? split.selected : ""}`}
                      aria-selected={Number(r.externalVendorId) === id} onClick={() => set("id", String(r.externalVendorId))}>
                      <td>{s(r.vendorCd)}<br /><span className={styles.muted}>{s(r.vendorNm)}</span></td>
                      <td className={table.nowrap}>{label(types, r.vendorTypeCd) || s(r.vendorTypeCd)}</td>
                      <td className={table.nowrap}>{r.useYn === "Y" ? "Y" : <span className={table.badge}>중지</span>}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </>
        }
        detail={
          !id ? <p className={styles.muted}>목록에서 업체를 고르세요.</p> : !v ? (one.isError ? <p className={styles.muted}>{errorText(one.error)}</p> : <Loading />) : (
            <>
              <div className={styles.head}>
                <h2 className={styles.title}>
                  {s(v.vendorCd)} {s(v.vendorNm)} {v.useYn !== "Y" && <span className={table.badgeStrong}>사용 중지</span>}
                </h2>
                <p className={styles.sub}>최종 수정 {s(v.updatedAt).replace("T", " ").slice(0, 16)}</p>
              </div>
              <SectionCard title="업체 정보" tools={write ? btn("편집", { k: "edit" }) : null}>
                <dl className={table.dl}>
                  <dt>업체 코드</dt><dd>{s(v.vendorCd)} <span className={styles.muted}>(수정 불가)</span></dd>
                  <dt>유형</dt><dd>{label(types, v.vendorTypeCd) || s(v.vendorTypeCd)}</dd>
                  <dt>이름</dt><dd>{s(v.vendorNm)}</dd>
                  <dt>사업자등록번호</dt><dd>{s(v.businessRegistrationNo)}</dd>
                  <dt>계약 기간</dt><dd>{s(v.contractStartDt)} ~ {v.contractEndDt ? String(v.contractEndDt) : "(종료일 없음)"}</dd>
                  <dt>담당 관리자</dt><dd>{v.responsibleAdminUserId ? `${s(v.responsibleAdminNm)} (${String(v.responsibleAdminUserId)})` : "-"}</dd>
                  <dt>고객센터 전화</dt><dd>{s(v.customerServicePhoneNo)}</dd>
                  <dt>메모</dt><dd>{s(v.memoCn)}</dd>
                </dl>
              </SectionCard>
              <SectionCard title="사용 상태" tools={write ? (v.useYn === "Y" ? btn("사용 중지", { k: "stop" }) : btn("다시 사용", { k: "resume" })) : null}>
                <dl className={table.dl}>
                  <dt>사용</dt><dd>{v.useYn === "Y" ? "사용 중" : "사용 중지"}</dd>
                  {v.useYn !== "Y" && <><dt>중지 사유</dt><dd>{s(v.useStopReasonDesc)}</dd></>}
                </dl>
              </SectionCard>
            </>
          )
        }
      />
      {open?.k === "create" && <VendorDialog o={o} onClose={() => setOpen(null)} onDone={done} />}
      {v && open?.k === "edit" && <VendorDialog o={o} v={v} onClose={() => setOpen(null)} onDone={done} />}
      {v && (open?.k === "stop" || open?.k === "resume") && <UseDialog v={v} stop={open.k === "stop"} onClose={() => setOpen(null)} onDone={done} />}
    </>
  );
}

const FORM = "vendor-dialog-form";
const FIELDS = ["vendorTypeCd", "vendorNm", "businessRegistrationNo", "contractStartDt", "contractEndDt", "responsibleAdminUserId", "customerServicePhoneNo", "memoCn"] as const;
type F = (typeof FIELDS)[number] | "vendorCd";

/** 등록(v 없음)·편집: 편집은 바뀐 칸만 PUT, 409 MASTER_CHANGED면 다시 읽음 */
function VendorDialog({ o, v, onClose, onDone }: { o?: VendorOptions; v?: Row; onClose: () => void; onDone: (t: string, saved?: Row) => void }) {
  const refresh = useVendorRefresh();
  const create = !v;
  const init = (k: F) => (v?.[k] === null || v?.[k] === undefined ? "" : String(v[k]));
  const [vals, setVals] = useState<Record<F, string>>(() => Object.fromEntries(["vendorCd", ...FIELDS].map((k) => [k, init(k as F)])) as Record<F, string>);
  const put = (k: F) => (x: string) => setVals((p) => ({ ...p, [k]: x }));
  const admins: CodeList = (o?.admins ?? []).map((a) => [String(a.adminUserId), `${a.adminNm} (${a.loginId})`] as const);
  const changed = FIELDS.filter((k) => vals[k].trim() !== init(k));
  const brnOk = vals.businessRegistrationNo.trim() === "" || /^\d{3}-\d{2}-\d{5}$/.test(vals.businessRegistrationNo.trim());
  const dateOk = !vals.contractStartDt || !vals.contractEndDt || vals.contractStartDt <= vals.contractEndDt;
  const ok = vals.vendorTypeCd !== "" && vals.vendorNm.trim() !== "" && brnOk && dateOk
    && (!create || /^[A-Z][A-Z0-9_]{1,29}$/.test(vals.vendorCd.trim())) && (create || changed.length > 0);
  const m = useMutation({
    mutationFn: () => {
      const body: Row = {};
      for (const k of create ? FIELDS : changed) {
        const t = vals[k].trim();
        body[k] = t === "" ? null : k === "responsibleAdminUserId" ? Number(t) : t;
      }
      return create ? createVendor({ ...body, vendorCd: vals.vendorCd.trim() }) : updateVendor(v, body);
    },
    onSettled: refresh,
    onSuccess: (saved) => onDone(create ? `업체 ${vals.vendorCd.trim()}을 등록했습니다.` : `${changed.length}칸을 저장했습니다.`, create ? saved : undefined),
  });
  const text = (k: F, l: string, max: number, extra: Record<string, string> = {}) => (
    <label className={form.field}>
      <span>{l}</span>
      <input className={form.control} value={vals[k]} maxLength={max} onChange={(e) => put(k)(k === "vendorCd" ? e.target.value.toUpperCase() : e.target.value)} {...extra} />
    </label>
  );
  return (
    <Dialog title={create ? "외부 업체 등록" : `업체 ${String(v.vendorCd)} 편집`} open onClose={onClose} wide
      actions={<DialogActions busy={m.isPending} ok={ok} okText={create ? "등록" : "저장"} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        {create
          ? text("vendorCd", "업체 코드 (영문 대문자로 시작, 2~30자, 등록 뒤 바꿀 수 없음)", 30)
          : <p className={form.small}>업체 코드 {String(v.vendorCd)}는 바꿀 수 없습니다 (SY-20 A).</p>}
        <SelectField label="유형" value={vals.vendorTypeCd} onChange={put("vendorTypeCd")} list={o?.types ?? []} empty="고르세요" />
        {text("vendorNm", "이름 (50자)", 50)}
        {text("businessRegistrationNo", "사업자등록번호 (000-00-00000)", 12)}
        {!brnOk && <p className={form.small}>형식은 000-00-00000입니다.</p>}
        {text("contractStartDt", "계약 시작일", 10, { type: "date" })}
        {text("contractEndDt", "계약 종료일 (비우면 종료일 없음)", 10, { type: "date" })}
        {!dateOk && <p className={form.small}>시작일이 종료일보다 늦습니다.</p>}
        <SelectField label="담당 관리자" value={vals.responsibleAdminUserId} onChange={put("responsibleAdminUserId")} list={admins} empty="(없음)" />
        {text("customerServicePhoneNo", "고객센터 전화 (20자)", 20)}
        <MemoField label="메모 (비밀값·키는 쓰지 않음)" value={vals.memoCn} onChange={put("memoCn")} maxLength={1000} />
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}

/** 사용 중지(사유 필수 200자)·다시 사용 */
function UseDialog({ v, stop, onClose, onDone }: { v: Row; stop: boolean; onClose: () => void; onDone: (t: string) => void }) {
  const refresh = useVendorRefresh();
  const [reason, setReason] = useState("");
  const m = useMutation({
    mutationFn: () => vendorAction(v, stop ? "stop" : "resume", stop ? { useStopReasonDesc: reason.trim() } : {}),
    onSettled: refresh,
    onSuccess: () => onDone(stop ? "사용 중지했습니다." : "다시 사용합니다."),
  });
  return (
    <Dialog title={`${String(v.vendorCd)} ${stop ? "사용 중지" : "다시 사용"}`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={!stop || reason.trim() !== ""} okText={stop ? "사용 중지" : "다시 사용"} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        {stop ? (
          <>
            <p className={form.small}>중지하면 이 업체로 새 연동(발송·발번 등)을 하지 않습니다. 앱이 설정값으로 쓰는 업체를 멈추면 그 기능이 503으로 멈추니 먼저 확인하세요.</p>
            <MemoField label="중지 사유 (필수)" value={reason} onChange={setReason} maxLength={200} />
          </>
        ) : <p className={form.small}>다시 사용하면 중지 사유가 비워집니다.</p>}
        {m.isError && <p className={form.alert} role="alert">{errorText(m.error)}</p>}
      </form>
    </Dialog>
  );
}
