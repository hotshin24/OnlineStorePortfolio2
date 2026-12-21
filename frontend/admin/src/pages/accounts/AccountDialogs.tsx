import { useState, type ChangeEvent } from "react";
import { useMutation } from "@tanstack/react-query";
import { Dialog } from "../../components/ui/Dialog";
import { DialogActions, MemoField, SelectField } from "../../components/ui/DialogParts";
import { errorText } from "../../lib/errors";
import {
  accountAction, at, nowLocal, changeContact, changePeriod, createUser, grantRole, grantScope, revoke, useAccountOptions, useAccountRefresh, type AdminUser, type Row,
} from "../../lib/adminAccounts";
import { REVOKE_REASON, SCOPE_TYPE, type CodeList } from "../../config/codes";
import { useReason } from "./useReason";
import styles from "../../components/ui/Page.module.css";
import form from "../../components/ui/Form.module.css";

// 관리자 15 계정 처리 창 (설계 ② 10·11·13·14·15, 구현 IM-201~IM-211·IM-443, 화면 IM-722~IM-727).
// 모든 처리는 사유 코드 + 상세(기타면 필수, 334자)를 받는다 (IM-726 A). 본인 계정은 서버가 409
const FORM = "account-dialog-form";


function Err({ e }: { e: unknown }) {
  return e ? <p className={form.alert} role="alert">{errorText(e)}</p> : null;
}

type Done = (text: string, savedId?: number) => void;

/** 유효 기간 칸 2개 (시작 비우면 지금, 종료 비우면 기한 없음) */
function PeriodFields({ from, to, setFrom, setTo, fromLabel = "유효 시작 (비우면 지금)" }: {
  from: string; to: string; setFrom: (v: string) => void; setTo: (v: string) => void; fromLabel?: string;
}) {
  return (
    <div className={styles.pair}>
      <label className={form.field}><span>{fromLabel}</span><input type="datetime-local" className={form.control} value={from} onChange={(e) => setFrom(e.target.value)} /></label>
      <label className={form.field}><span>유효 종료 (비우면 기한 없음)</span><input type="datetime-local" className={form.control} value={to} onChange={(e) => setTo(e.target.value)} /></label>
    </div>
  );
}

type RoleLine = { adminRoleId: string; from: string; to: string };
type ScopeLine = { scopeTypeCd: string; all: boolean; targetId: string; from: string; to: string };

/** 범위 대상 고를 값: 창고·브랜드 이름 (IM-724 A) */
function useTargets() {
  const o = useAccountOptions().data;
  const roles: CodeList = (o?.roles ?? []).map((r) => [String(r.adminRoleId), r.roleNm] as const);
  const warehouses: CodeList = (o?.warehouses ?? []).map((w) => [String(w.warehouseId), `${w.warehouseCd} ${w.warehouseNm}`] as const);
  const brands: CodeList = (o?.brands ?? []).map((b) => [String(b.brandId), `${b.brandNm}${b.brandTypeCd === "LINE" ? " (라인)" : ""}`] as const);
  return { roles, warehouses, brands };
}

function ScopeFields({ s, set }: { s: ScopeLine; set: (p: Partial<ScopeLine>) => void }) {
  const t = useTargets();
  return (
    <div className={styles.pair}>
      <SelectField label="범위 유형" value={s.scopeTypeCd} onChange={(v) => set({ scopeTypeCd: v, targetId: "" })} list={SCOPE_TYPE} empty="고르세요" />
      <label className={form.check}><input type="checkbox" checked={s.all} onChange={(e) => set({ all: e.target.checked, targetId: "" })} />전체</label>
      {!s.all && s.scopeTypeCd && (
        <SelectField label="대상" value={s.targetId} onChange={(v) => set({ targetId: v })} list={s.scopeTypeCd === "WAREHOUSE" ? t.warehouses : t.brands} empty="고르세요" />
      )}
    </div>
  );
}

const scopeOk = (s: ScopeLine) => s.scopeTypeCd !== "" && (s.all || s.targetId !== "");
const scopeBody = (s: ScopeLine) => ({
  scopeTypeCd: s.scopeTypeCd, allTargetYn: s.all ? "Y" : "N",
  warehouseId: !s.all && s.scopeTypeCd === "WAREHOUSE" ? Number(s.targetId) : null, brandId: !s.all && s.scopeTypeCd === "BRAND" ? Number(s.targetId) : null,
});

/** 계정 발급 (설계 ② 15): 역할·범위를 함께, 임시 비밀번호는 문자로만 (IM-205 A·IM-206 A) */
export function IssueDialog({ onClose, onDone }: { onClose: () => void; onDone: Done }) {
  const refresh = useAccountRefresh();
  const t = useTargets();
  const [v, setV] = useState({ loginId: "", employeeNo: "", adminNm: "", mobilePhone: "", email: "" });
  const [roles, setRoles] = useState<RoleLine[]>([{ adminRoleId: "", from: "", to: "" }]);
  const [scopes, setScopes] = useState<ScopeLine[]>([]);
  const reason = useReason("HIRED");
  const put = (k: keyof typeof v) => (e: ChangeEvent<HTMLInputElement>) => setV((p) => ({ ...p, [k]: e.target.value }));
  const ok = v.loginId.trim() && v.employeeNo.trim() && v.adminNm.trim() && v.mobilePhone.trim() && roles.every((r) => r.adminRoleId) && scopes.every(scopeOk) && reason.ok;
  const m = useMutation({
    mutationFn: () => createUser({
      loginId: v.loginId.trim(), employeeNo: v.employeeNo.trim(), adminNm: v.adminNm.trim(), mobilePhone: v.mobilePhone.trim(), email: v.email.trim() || null,
      roles: roles.map((r) => ({ adminRoleId: Number(r.adminRoleId), validFromAt: at(r.from), validToAt: at(r.to) })),
      scopes: scopes.map((s) => ({ ...scopeBody(s), validFromAt: at(s.from), validToAt: at(s.to) })), ...reason.value,
    }),
    onSettled: refresh,
    onSuccess: (c) => onDone(`${c.loginId} 계정을 발급했습니다 (대기). 임시 비밀번호는 등록한 휴대폰으로 문자 발송했습니다.`, c.adminUserId),
  });
  const text = (k: keyof typeof v, l: string, extra: Record<string, string> = {}) => (
    <label className={form.field}><span>{l}</span><input className={form.control} value={v[k]} onChange={put(k)} {...extra} /></label>
  );
  return (
    <Dialog title="관리자 계정 발급" open onClose={onClose} wide actions={<DialogActions busy={m.isPending} ok={!!ok} okText="발급" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <div className={styles.pair}>{text("loginId", "로그인 ID (필수)")}{text("employeeNo", "사번 (필수)")}</div>
        <div className={styles.pair}>{text("adminNm", "이름 (필수)")}{text("mobilePhone", "휴대폰 (필수, 2차 인증·임시 비밀번호)", { inputMode: "tel" })}</div>
        {text("email", "회사 이메일")}
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>역할 (하나 이상)</legend>
          {roles.map((r, i) => (
            <div key={i} className={styles.checkList}>
              <div className={styles.pair}>
                <SelectField label={`역할 ${i + 1}`} value={r.adminRoleId} onChange={(x) => setRoles((a) => a.map((y, j) => (j === i ? { ...y, adminRoleId: x } : y)))} list={t.roles} empty="고르세요" />
                {roles.length > 1 && <button type="button" className={styles.toolSmall} onClick={() => setRoles((a) => a.filter((_, j) => j !== i))}>빼기</button>}
              </div>
              <PeriodFields from={r.from} to={r.to} setFrom={(x) => setRoles((a) => a.map((y, j) => (j === i ? { ...y, from: x } : y)))}
                setTo={(x) => setRoles((a) => a.map((y, j) => (j === i ? { ...y, to: x } : y)))} />
            </div>
          ))}
          <button type="button" className={form.textLink} onClick={() => setRoles((a) => [...a, { adminRoleId: "", from: "", to: "" }])}>+ 역할 더하기</button>
        </fieldset>
        <fieldset className={form.fieldset}>
          <legend className={form.legend}>담당 범위 (창고·브랜드 메뉴를 쓰는 역할이면 필요)</legend>
          {scopes.map((s, i) => (
            <div key={i} className={styles.checkList}>
              <ScopeFields s={s} set={(p) => setScopes((a) => a.map((y, j) => (j === i ? { ...y, ...p } : y)))} />
              <button type="button" className={form.textLink} onClick={() => setScopes((a) => a.filter((_, j) => j !== i))}>이 범위 빼기</button>
            </div>
          ))}
          <button type="button" className={form.textLink} onClick={() => setScopes((a) => [...a, { scopeTypeCd: "", all: false, targetId: "", from: "", to: "" }])}>+ 범위 더하기</button>
        </fieldset>
        {reason.fields}
        <p className={form.small}>발급하면 상태는 대기이고, 첫 로그인 때 비밀번호를 바꿉니다. 임시 비밀번호는 화면에 보이지 않고 문자로만 갑니다.</p>
        <Err e={m.error} />
      </form>
    </Dialog>
  );
}

/** 역할 부여 (설계 ② 10) */
export function GrantRoleDialog({ u, onClose, onDone }: { u: AdminUser; onClose: () => void; onDone: Done }) {
  const refresh = useAccountRefresh();
  const t = useTargets();
  const [adminRoleId, setRoleId] = useState("");
  const [from, setFrom] = useState("");
  const [to, setTo] = useState("");
  const reason = useReason("DUTY_CHANGED");
  const m = useMutation({ mutationFn: () => grantRole(u.adminUserId, Number(adminRoleId), { validFromAt: at(from), validToAt: at(to) }, reason.value), onSettled: refresh, onSuccess: () => onDone("역할을 부여했습니다.") });
  return (
    <Dialog title={`${u.adminNm} 역할 부여`} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={adminRoleId !== "" && reason.ok} okText="부여" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <SelectField label="역할 (사용 중인 역할만)" value={adminRoleId} onChange={setRoleId} list={t.roles} empty="고르세요" />
        <PeriodFields from={from} to={to} setFrom={setFrom} setTo={setTo} />
        {reason.fields}
        <Err e={m.error} />
      </form>
    </Dialog>
  );
}

/** 범위 부여 (설계 ② 11) */
export function GrantScopeDialog({ u, onClose, onDone }: { u: AdminUser; onClose: () => void; onDone: Done }) {
  const refresh = useAccountRefresh();
  const [s, setS] = useState<ScopeLine>({ scopeTypeCd: "", all: false, targetId: "", from: "", to: "" });
  const reason = useReason("DUTY_CHANGED");
  const m = useMutation({ mutationFn: () => grantScope(u.adminUserId, scopeBody(s), { validFromAt: at(s.from), validToAt: at(s.to) }, reason.value), onSettled: refresh, onSuccess: () => onDone("담당 범위를 부여했습니다.") });
  return (
    <Dialog title={`${u.adminNm} 담당 범위 부여`} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={scopeOk(s) && reason.ok} okText="부여" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <ScopeFields s={s} set={(p) => setS((x) => ({ ...x, ...p }))} />
        <PeriodFields from={s.from} to={s.to} setFrom={(x) => setS((y) => ({ ...y, from: x }))} setTo={(x) => setS((y) => ({ ...y, to: x }))} />
        <p className={form.small}>브랜드는 상위 브랜드를 주면 그 아래 라인도 포함됩니다.</p>
        {reason.fields}
        <Err e={m.error} />
      </form>
    </Dialog>
  );
}

const local = (v: unknown) => (v ? String(v).slice(0, 16) : "");

/** 역할·범위 기간 변경: 시작은 아직 시작 전인 행만, 종료는 지금 이후 (IM-207 A) */
export function PeriodDialog({ u, kind, row, onClose, onDone }: { u: AdminUser; kind: "roles" | "scopes"; row: Row; onClose: () => void; onDone: Done }) {
  const refresh = useAccountRefresh();
  const id = Number(kind === "roles" ? row.adminUserRoleId : row.adminUserScopeId);
  const started = String(row.validFromAt ?? "").slice(0, 19) <= nowLocal();
  const [from, setFrom] = useState(local(row.validFromAt));
  const [to, setTo] = useState(local(row.validToAt));
  const reason = useReason("DUTY_CHANGED");
  const m = useMutation({
    mutationFn: () => changePeriod(u.adminUserId, kind, id, { validFromAt: started ? null : at(from), validToAt: at(to) }, reason.value),
    onSettled: refresh, onSuccess: () => onDone("유효 기간을 바꿨습니다."),
  });
  return (
    <Dialog title={`${kind === "roles" ? "역할" : "범위"} 유효 기간 바꾸기`} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={reason.ok} okText="저장" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        {started ? (
          <>
            <p className={form.small}>이미 시작된 행이라 시작은 바꿀 수 없습니다. 종료만 지금 이후로 바꿉니다.</p>
            <label className={form.field}><span>유효 종료 (비우면 기한 없음)</span><input type="datetime-local" className={form.control} value={to} onChange={(e) => setTo(e.target.value)} /></label>
          </>
        ) : <PeriodFields from={from} to={to} setFrom={setFrom} setTo={setTo} fromLabel="유효 시작" />}
        {reason.fields}
        <Err e={m.error} />
      </form>
    </Dialog>
  );
}

/** 역할·범위 회수: 회수 사유 + 처리 사유. 역할을 회수하면 그 관리자 세션이 끊김 */
export function RevokeDialog({ u, kind, row, onClose, onDone }: { u: AdminUser; kind: "roles" | "scopes"; row: Row; onClose: () => void; onDone: Done }) {
  const refresh = useAccountRefresh();
  const id = Number(kind === "roles" ? row.adminUserRoleId : row.adminUserScopeId);
  const [rr, setRr] = useState("DUTY_CHANGED");
  const reason = useReason("DUTY_CHANGED");
  const m = useMutation({ mutationFn: () => revoke(u.adminUserId, kind, id, rr, reason.value), onSettled: refresh, onSuccess: () => onDone(`${kind === "roles" ? "역할" : "범위"}을 회수했습니다.`) });
  return (
    <Dialog title={`${u.adminNm} ${kind === "roles" ? `역할 "${String(row.roleNm)}"` : "담당 범위"} 회수`} open onClose={onClose}
      actions={<DialogActions busy={m.isPending} ok={rr !== "" && reason.ok} okText="회수" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <SelectField label="회수 사유" value={rr} onChange={setRr} list={REVOKE_REASON} />
        {reason.fields}
        {kind === "roles" && <p className={form.small}>역할을 회수하면 이 관리자의 로그인 세션이 끊깁니다.</p>}
        <Err e={m.error} />
      </form>
    </Dialog>
  );
}

const ACTIONS = {
  suspend: { title: "정지", ok: "정지", done: "계정을 정지했습니다.", first: "SECURITY_ACTION", note: "정지하면 잠금(관리자 정지)이 되고 세션이 끊깁니다. 해제는 최고 관리자만 합니다." },
  unlock: { title: "잠금 해제", ok: "해제", done: "잠금을 해제했습니다.", first: "SECURITY_ACTION", note: "관리자 정지는 최고 관리자만, 장기 미사용은 부서장 확인 내용을 상세 사유에 적어야 합니다. 인증 실패 초과 잠금은 비밀번호 재설정으로만 풉니다 (AD-47 A)." },
  "password-reset": { title: "비밀번호 재설정", ok: "재설정", done: "비밀번호를 재설정하고 임시 비밀번호를 문자로 보냈습니다.", first: "SECURITY_ACTION", note: "임시 비밀번호(12자)를 등록 휴대폰으로 문자 발송하고 상태를 대기로 바꿉니다. 실패 수·잠금 사유를 비우고 세션을 끊습니다." },
  retire: { title: "퇴사 처리", ok: "퇴사", done: "퇴사 처리했습니다.", first: "", note: "역할·범위를 모두 회수하고 세션을 끊습니다. 연락처는 다음 날 배치가 지우고, 되돌릴 수 없습니다." },
} as const;

/** 계정 처리 (설계 ② 13) */
export function ActionDialog({ u, action, onClose, onDone }: { u: AdminUser; action: keyof typeof ACTIONS; onClose: () => void; onDone: Done }) {
  const refresh = useAccountRefresh();
  const a = ACTIONS[action];
  const retire = action === "retire";
  const needDetail = action === "unlock" && u.lockReasonCd === "LONG_INACTIVE";
  const reason = useReason(a.first, needDetail);
  const [memo, setMemo] = useState("");
  const [confirm, setConfirm] = useState("");
  const ok = retire ? confirm === u.loginId : reason.ok;
  const m = useMutation({
    mutationFn: () => accountAction(u.adminUserId, action, retire ? { reasonCd: "RETIRED", reasonCn: memo.trim() || null } : reason.value),
    onSettled: refresh, onSuccess: () => onDone(a.done),
  });
  return (
    <Dialog title={`${u.adminNm} (${u.loginId}) ${a.title}`} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={ok} okText={a.ok} onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>{a.note}</p>
        {retire ? (
          <>
            <MemoField label="상세 사유 (334자)" value={memo} onChange={setMemo} maxLength={334} />
            <label className={form.field}><span>확인: 로그인 ID {u.loginId}를 그대로 적으세요</span>
              <input className={form.control} value={confirm} onChange={(e) => setConfirm(e.target.value)} /></label>
          </>
        ) : reason.fields}
        <Err e={m.error} />
      </form>
    </Dialog>
  );
}

/** 연락처 변경 (AD-49 A, IM-443 A): 바꾼 칸만, 저장하면 그 관리자 세션 종료 */
export function ContactDialog({ u, onClose, onDone }: { u: AdminUser; onClose: () => void; onDone: Done }) {
  const refresh = useAccountRefresh();
  const [phone, setPhone] = useState("");
  const [email, setEmail] = useState("");
  const m = useMutation({ mutationFn: () => changeContact(u.adminUserId, phone.trim() || null, email.trim() || null), onSettled: refresh, onSuccess: () => onDone("연락처를 바꿨습니다. 이 관리자의 로그인이 끊겼습니다.") });
  return (
    <Dialog title={`${u.adminNm} 연락처 바꾸기`} open onClose={onClose} actions={<DialogActions busy={m.isPending} ok={!!(phone.trim() || email.trim())} okText="저장" onCancel={onClose} formId={FORM} />}>
      <form id={FORM} className={styles.dialogForm} onSubmit={(e) => { e.preventDefault(); m.mutate(); }}>
        <p className={form.small}>지금 값은 가려져 있습니다(휴대폰 {u.mobilePhoneMasked ?? "-"}, 이메일 {u.emailMasked ?? "-"}). 바꿀 칸만 새 값을 넣으세요. 다른 계정과 같은 휴대폰은 거절됩니다.</p>
        <label className={form.field}><span>새 휴대폰</span><input className={form.control} inputMode="tel" value={phone} onChange={(e) => setPhone(e.target.value)} /></label>
        <label className={form.field}><span>새 이메일</span><input className={form.control} value={email} onChange={(e) => setEmail(e.target.value)} /></label>
        <Err e={m.error} />
      </form>
    </Dialog>
  );
}
